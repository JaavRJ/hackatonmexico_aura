"""Asistente de pedidos (PAY-042): "pide X a Y" deja un pedido listo para confirmar. Nunca paga.

Usa las mismas herramientas MCP de AURA Negocios (cliente en memoria). Por defecto entiende la frase con reglas
fijas; con `GROQ_API_KEY` o `GEMINI_API_KEY` un LLM elige las herramientas y, si falla, se vuelve a las reglas.
El pedido y su total solo salen del resultado de `crear_pedido` (es decir, de `pedidos.crear`).
"""
from typing import Any

import httpx
from mcp.server.fastmcp import FastMCP
from mcp.shared.memory import create_connected_server_and_client_session

from app.asistente import llm, reglas
from app.asistente.herramientas import Herramientas
from app.mcp import negocios


async def pedir(texto: str, http: httpx.AsyncClient | None = None) -> dict[str, Any]:
    """Devuelve {"respuesta": str, "pedido": {saleId, qrString, negocio, items, total} | None}."""
    server = FastMCP("AURA asistente")
    negocios.registrar(server)
    async with create_connected_server_and_client_session(server._mcp_server) as cliente:
        await cliente.initialize()
        h = Herramientas(cliente)
        for proveedor in llm.proveedores():
            await llm.pedir(texto, h, proveedor, http)
            if h.pedido is not None:
                break
        respuesta = None
        if h.pedido is None:
            respuesta = await reglas.pedir(texto, h)
    if h.pedido is not None:
        respuesta = reglas.confirmar(h.pedido)
    return {"respuesta": respuesta, "pedido": h.pedido}
