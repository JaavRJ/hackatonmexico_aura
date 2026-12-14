"""Herramientas MCP de AURA Negocios (PAY-041): buscar y pedir en las tiendas. Nunca pagar.

Todo precio y total sale del catálogo del servidor (`app.payments.pedidos`). El QR que devuelve `crear_pedido`
lo paga la app, después del "sí" de la persona.
"""
from typing import Annotated, Any

import anyio
from fastapi import HTTPException
from mcp.server.fastmcp import FastMCP
from mcp.server.fastmcp.exceptions import ToolError
from pydantic import BaseModel, ConfigDict, Field

__all__ = ["registrar", "ItemPedido"]


class ItemPedido(BaseModel):
    """Un producto del pedido. No admite precios: los pone el catálogo."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(description="Id del producto, como lo devuelve buscar_productos")
    cantidad: int = Field(ge=1, le=20, description="Cuántas piezas o kilos")


def registrar(server: FastMCP) -> None:
    """Registra las herramientas de negocios en `server`."""
    # Imports aquí: `app.payments` carga la base de datos y el cliente de pey, que este paquete no necesita antes.
    from app.payments import caja, pedidos

    def _error(e: HTTPException) -> ToolError:
        return ToolError(str(e.detail))

    @server.tool()
    def listar_negocios() -> dict[str, Any]:
        """Lista las tiendas donde se puede pedir, con su id y su nombre."""
        return {"negocios": [{"id": nid, "nombre": n["nombre"]} for nid, n in pedidos.NEGOCIOS.items()]}

    @server.tool()
    def buscar_productos(texto: str, negocio: str | None = None) -> dict[str, Any]:
        """Busca productos por nombre, con su precio en pesos. Sin `negocio`, busca en todas las tiendas."""
        try:
            return {"productos": pedidos.buscar(texto, negocio)}
        except HTTPException as e:
            raise _error(e)

    @server.tool()
    async def crear_pedido(
        negocio: str, items: Annotated[list[ItemPedido], Field(min_length=1, max_length=20)]
    ) -> dict[str, Any]:
        """Crea un pedido y devuelve su total y el QR de cobro CoDi. No paga: pagar lo decide la persona en su app."""
        lineas = [i.model_dump() for i in items]
        try:
            # pedidos.crear llama a pey por red: fuera del event loop.
            d = await anyio.to_thread.run_sync(pedidos.crear, negocio, lineas)
        except HTTPException as e:
            raise _error(e)
        return {**d, "expira": d["expira"].isoformat() if d["expira"] else None}

    @server.tool()
    def estado_pedido(saleId: str) -> dict[str, Any]:
        """Dice si un pedido sigue ABIERTO, está en camino, ya se pagó o venció."""
        e = caja.estado(saleId)
        if e is None:
            raise ToolError("no existe ese pedido")
        return {"saleId": saleId, "estado": e.estado.value, "monto": e.monto}

    for nombre in ("listar_negocios", "buscar_productos", "crear_pedido", "estado_pedido"):
        _sin_campos_extra(server, nombre)


def _sin_campos_extra(server: FastMCP, nombre: str) -> None:
    """FastMCP ignora en silencio los argumentos que sobran (p. ej. `total`). Aquí se rechazan.

    Usa internos del SDK: `mcp` está fijado en requirements.txt y `test_esquemas_estrictos` avisa si cambian.
    """
    tool = server._tool_manager.get_tool(nombre)
    modelo = tool.fn_metadata.arg_model
    modelo.model_config["extra"] = "forbid"
    modelo.model_rebuild(force=True)
    tool.parameters = modelo.model_json_schema(by_alias=True)
