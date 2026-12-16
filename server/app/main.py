import importlib
import pkgutil
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import APIRouter, FastAPI
from fastapi.responses import RedirectResponse
from fastapi.staticfiles import StaticFiles

from app import routers
from app.db import init_db
from app.mcp import MCP_MOUNT_PATH, AuraMCP

STATIC_DIR = Path(__file__).resolve().parent / "static"


def include_routers(app: FastAPI) -> list[str]:
    """Monta el `router` de cada módulo en app/routers/ (orden alfabético)."""
    mounted = []
    for info in sorted(pkgutil.iter_modules(routers.__path__), key=lambda m: m.name):
        module = importlib.import_module(f"{routers.__name__}.{info.name}")
        router = getattr(module, "router", None)
        if isinstance(router, APIRouter):
            app.include_router(router)
            mounted.append(info.name)
    return mounted


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    async with app.state.mcp.lifespan():
        yield


def create_app(static_dir: Path = STATIC_DIR) -> FastAPI:
    app = FastAPI(title="AURA Respaldo", lifespan=lifespan)
    include_routers(app)
    app.add_api_route("/", lambda: RedirectResponse("/static/landing/"), include_in_schema=False)
    mcp = AuraMCP()
    app.state.mcp = mcp
    app.mount(MCP_MOUNT_PATH, mcp.asgi)
    static_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/static", StaticFiles(directory=static_dir, html=True), name="static")
    return app


app = create_app()
