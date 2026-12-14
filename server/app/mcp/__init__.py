"""Servidor MCP (Streamable HTTP) montado en FastAPI bajo `/mcp`. Spike PAY-039.

El session manager del SDK solo puede correr una vez por instancia, y el lifespan
de FastAPI corre una vez por cada `TestClient`/arranque. Por eso cada lifespan
reconstruye el `FastMCP` y la montura delega a la instancia actual.
"""

from contextlib import asynccontextmanager

from mcp.server.fastmcp import FastMCP
from mcp.server.transport_security import TransportSecuritySettings

from app.mcp import negocios

MCP_MOUNT_PATH = "/mcp"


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
            # Spike: sin validación de Host (Render y el test client usan hosts
            # distintos de localhost). Antes de producción, fijar allowed_hosts.
            transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False),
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
        await self._asgi_app(scope, receive, send)

    @asynccontextmanager
    async def lifespan(self):
        """Arranca el session manager. FastAPI no ejecuta el lifespan de las apps montadas."""
        if self._started:
            self._build()
        self._started = True
        async with self.server.session_manager.run():
            yield
