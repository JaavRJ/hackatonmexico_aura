"""Servidor MCP (Streamable HTTP) montado en FastAPI bajo `/mcp`. Spike PAY-039.

El session manager del SDK solo puede correr una vez por instancia, y el lifespan
de FastAPI corre una vez por cada `TestClient`/arranque. Por eso cada lifespan
reconstruye el `FastMCP` y la montura delega a la instancia actual.

Seguridad (PAY-041): solo se aceptan los `Host` de `_transport_security`. Con `MCP_TOKEN` definido, todos
necesitan `Authorization: Bearer <MCP_TOKEN>`. Sin él, `/mcp` solo abre a esta misma máquina, sin proxy.
"""

import hmac
import os
from contextlib import asynccontextmanager

from mcp.server.fastmcp import FastMCP
from mcp.server.transport_security import TransportSecuritySettings
from starlette.responses import PlainTextResponse

from app.mcp import negocios

MCP_MOUNT_PATH = "/mcp"

# Nombres de esta máquina ("testserver" es el del TestClient).
_LOCAL_HOSTS = ("localhost", "127.0.0.1", "testserver")
_LOCAL_CLIENTS = ("127.0.0.1", "::1", "testclient")


def _transport_security() -> TransportSecuritySettings:
    """Allowlist de `Host`/`Origin`: local, el dominio de Render y lo que diga `MCP_ALLOWED_HOSTS`."""
    extra = [os.environ.get("RENDER_EXTERNAL_HOSTNAME", ""), *os.environ.get("MCP_ALLOWED_HOSTS", "").split(",")]
    publicos = [h.strip() for h in extra if h.strip()]
    hosts = [*_LOCAL_HOSTS, *(f"{h}:*" for h in _LOCAL_HOSTS), *publicos]
    origenes = [f"http://{h}" for h in _LOCAL_HOSTS] + [f"http://{h}:*" for h in _LOCAL_HOSTS]
    origenes += [f"https://{h}" for h in publicos]
    return TransportSecuritySettings(
        enable_dns_rebinding_protection=True, allowed_hosts=hosts, allowed_origins=origenes
    )


def _autorizado(scope) -> bool:
    headers = dict(scope.get("headers") or [])
    token = os.environ.get("MCP_TOKEN", "")
    if token:
        return hmac.compare_digest(headers.get(b"authorization", b""), f"Bearer {token}".encode())
    # Sin token: solo desde esta máquina, con nombre local y sin proxy de por medio. Con
    # --forwarded-allow-ips='*' (Dockerfile) la IP del cliente sale de X-Forwarded-For, que cualquiera escribe.
    if b"x-forwarded-for" in headers or b"forwarded" in headers:
        return False
    cliente = (scope.get("client") or ("",))[0]
    host = headers.get(b"host", b"").decode("latin-1").split(":")[0]
    return cliente in _LOCAL_CLIENTS and host in _LOCAL_HOSTS


class AuraMCP:
    def __init__(self) -> None:
        self._started = False
        self._build()

    def _build(self) -> None:
        self.server = FastMCP(
            "AURA",
            instructions="AURA Negocios: busca productos y crea pedidos. No hay herramienta para pagar.",
            stateless_http=True,
            json_response=True,
            streamable_http_path="/",
            transport_security=_transport_security(),
        )
        self._register_tools()
        # Crea el session manager y la app Starlette interna.
        self._asgi_app = self.server.streamable_http_app()

    def _register_tools(self) -> None:
        @self.server.tool()
        def ping() -> str:
            """Responde 'pong'. Sirve para confirmar que el servidor MCP responde."""
            return "pong"

        negocios.registrar(self.server)

    async def asgi(self, scope, receive, send) -> None:
        """ASGI para `app.mount(MCP_MOUNT_PATH, ...)`: delega a la app de la instancia actual."""
        if scope["type"] == "http" and not _autorizado(scope):
            await PlainTextResponse("No autorizado", status_code=401)(scope, receive, send)
            return
        await self._asgi_app(scope, receive, send)

    @asynccontextmanager
    async def lifespan(self):
        """Arranca el session manager. FastAPI no ejecuta el lifespan de las apps montadas."""
        if self._started:
            self._build()
        self._started = True
        async with self.server.session_manager.run():
            yield
