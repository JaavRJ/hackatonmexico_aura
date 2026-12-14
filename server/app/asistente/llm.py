"""Camino con LLM: el modelo elige herramientas (API compatible con OpenAI de Groq o Gemini), máximo 4 pasos."""
import json
import logging
import os

import httpx

from app.asistente.herramientas import Herramientas

MAX_PASOS = 4
_PROVEEDORES = {
    "groq": ("GROQ_API_KEY", "GROQ_MODELS", "openai/gpt-oss-120b",
             "https://api.groq.com/openai/v1/chat/completions"),
    "gemini": ("GEMINI_API_KEY", "GEMINI_MODELS", "gemini-3.5-flash-lite",
               "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"),
}
_SISTEMA = (
    "Eres el asistente de pedidos de AURA. Usa las herramientas para buscar productos y crear UN pedido con lo "
    "que pide la persona, ni más ni menos. No puedes pagar. Si algo no existe o no está claro, no crees pedido."
)
log = logging.getLogger(__name__)


def proveedores() -> list[str]:
    """Proveedores con clave, el preferido (`LLM_PRIMARY_PROVIDER`) primero."""
    primero = os.environ.get("LLM_PRIMARY_PROVIDER", "groq")
    return sorted((p for p, c in _PROVEEDORES.items() if os.environ.get(c[0])), key=lambda p: p != primero)


async def pedir(texto: str, h: Herramientas, proveedor: str, http: httpx.AsyncClient | None) -> None:
    """Intenta crear el pedido; deja el resultado en `h.pedido`. Nunca lanza."""
    clave, modelos, por_defecto, url = _PROVEEDORES[proveedor]
    modelo = (os.environ.get(modelos) or por_defecto).split(",")[0].strip()
    cliente = http or httpx.AsyncClient(timeout=10)
    try:
        tools = [{"type": "function", "function": {
            "name": t.name, "description": t.description, "parameters": t.inputSchema}} for t in await h.lista()]
        mensajes = [{"role": "system", "content": _SISTEMA}, {"role": "user", "content": texto}]
        for _ in range(MAX_PASOS):
            r = await cliente.post(url, headers={"Authorization": f"Bearer {os.environ[clave]}"},
                                   json={"model": modelo, "messages": mensajes, "tools": tools})
            r.raise_for_status()
            mensaje = r.json()["choices"][0]["message"]
            llamadas = mensaje.get("tool_calls")
            if not llamadas:
                return
            mensajes.append(mensaje)
            for c in llamadas:
                _, datos = await h.llamar(c["function"]["name"], json.loads(c["function"]["arguments"] or "{}"))
                if h.pedido is not None:
                    return
                mensajes.append({"role": "tool", "tool_call_id": c["id"],
                                 "content": json.dumps(datos, ensure_ascii=False)})
    except Exception as e:  # cualquier fallo del proveedor cae al camino determinista
        log.warning("asistente: %s falló (%s)", proveedor, type(e).__name__)
    finally:
        if http is None:
            await cliente.aclose()
