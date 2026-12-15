"""Llamadas a las herramientas MCP. Guarda el pedido: a lo más uno por frase."""
import json
from typing import Any

from mcp import ClientSession


class Herramientas:
    def __init__(self, cliente: ClientSession) -> None:
        self.cliente = cliente
        self.pedido: dict[str, Any] | None = None

    async def lista(self) -> list:
        return (await self.cliente.list_tools()).tools

    async def llamar(self, nombre: str, args: dict) -> tuple[bool, Any]:
        """(salió bien, datos o mensaje de error)."""
        if nombre == "crear_pedido" and self.pedido is not None:
            return False, "ya hay un pedido creado"
        r = await self.cliente.call_tool(nombre, args)
        texto = r.content[0].text if r.content else ""
        if r.isError:
            return False, texto
        datos = json.loads(texto)
        if nombre == "crear_pedido":
            self.pedido = {
                "saleId": datos["saleId"], "qrString": datos["qrString"], "negocio": args["negocio"],
                "items": datos["items"], "total": datos["total"],
            }
        return True, datos
