import asyncio
import json

import pytest
from fastapi.testclient import TestClient
from mcp.shared.memory import create_connected_server_and_client_session

from app.main import create_app
from app.mcp import AuraMCP
from app.payments import caja, get_store
from app.pey import FakePey

HERRAMIENTAS = {"listar_negocios", "buscar_productos", "crear_pedido", "estado_pedido"}


@pytest.fixture
def fake():
    store = get_store()
    store.__init__()
    caja.reset()
    f = FakePey()
    store.set_secret("don-pepe", f.webhook_secret)
    caja.set_pey_factory(lambda comercio: f)
    yield f
    caja.set_pey_factory(None)


def _en_cliente(fn):
    async def run():
        async with create_connected_server_and_client_session(AuraMCP().server._mcp_server) as client:
            await client.initialize()
            return await fn(client)

    return asyncio.run(run())


def _datos(result):
    assert not result.isError, result.content[0].text
    return json.loads(result.content[0].text)


def test_herramientas_en_espanol_y_ninguna_paga():
    async def fn(client):
        return (await client.list_tools()).tools

    tools = {t.name: t for t in _en_cliente(fn)}
    assert HERRAMIENTAS <= set(tools)
    assert set(tools) == HERRAMIENTAS | {"ping"}
    assert all(tools[n].description for n in HERRAMIENTAS)
    assert set(tools["crear_pedido"].inputSchema["properties"]) == {"negocio", "items"}
    item = tools["crear_pedido"].inputSchema["$defs"]["ItemPedido"]
    assert item["additionalProperties"] is False
    assert set(item["properties"]) == {"id", "cantidad"}


def test_buscar_crear_y_consultar_estado(fake):
    async def fn(client):
        negocios = _datos(await client.call_tool("listar_negocios", {}))
        hits = _datos(await client.call_tool("buscar_productos", {"texto": "tort", "negocio": "don-pepe"}))
        pedido = _datos(await client.call_tool(
            "crear_pedido", {"negocio": "don-pepe", "items": [{"id": "tortillas", "cantidad": 2}]}))
        estado = _datos(await client.call_tool("estado_pedido", {"saleId": pedido["saleId"]}))
        return negocios, hits, pedido, estado

    negocios, hits, pedido, estado = _en_cliente(fn)
    assert negocios["negocios"] == [{"id": "don-pepe", "nombre": "Tiendita de Don Pepe"}]
    assert [p["id"] for p in hits["productos"]] == ["tortillas"]
    assert pedido["total"] == 48.0 and pedido["qrString"]
    assert estado == {"saleId": pedido["saleId"], "estado": "ABIERTO", "monto": 48.0}


@pytest.mark.parametrize("args", [
    {"negocio": "don-pepe", "items": [{"id": "tortillas", "cantidad": 1, "precio": 1}]},
    {"negocio": "don-pepe", "items": [{"id": "tortillas", "cantidad": 0}]},
    {"negocio": "don-pepe", "items": [{"id": "tortillas", "cantidad": 100}]},
    {"negocio": "don-pepe", "items": []},
    {"negocio": "don-pepe", "items": [{"id": "caviar", "cantidad": 1}]},
    {"negocio": "nadie", "items": [{"id": "tortillas", "cantidad": 1}]},
])
def test_pedidos_invalidos_no_crean_cobro(fake, args):
    async def fn(client):
        return await client.call_tool("crear_pedido", args)

    assert _en_cliente(fn).isError
    assert not caja._cobros


def test_estado_de_pedido_inexistente(fake):
    async def fn(client):
        return await client.call_tool("estado_pedido", {"saleId": "no-existe"})

    assert _en_cliente(fn).isError


@pytest.mark.parametrize("args", [
    {"negocio": "don-pepe", "items": [{"id": "huevo", "cantidad": 21}]},
    {"negocio": "don-pepe", "items": [{"id": "huevo", "cantidad": 1}], "total": 1},
])
def test_tope_de_la_tienda_y_sin_campos_extra(fake, args):
    async def fn(client):
        return await client.call_tool("crear_pedido", args)

    assert _en_cliente(fn).isError
    assert not caja._cobros


def test_esquemas_estrictos():
    async def fn(client):
        return (await client.list_tools()).tools

    for t in _en_cliente(fn):
        if t.name in HERRAMIENTAS:
            assert t.inputSchema["additionalProperties"] is False, t.name


_PING = {"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "ping", "arguments": {}}}
_ACCEPT = {"Accept": "application/json, text/event-stream"}


def _post(ip="127.0.0.1", **headers):
    with TestClient(create_app(), base_url="http://localhost", client=(ip, 5000)) as c:
        return c.post("/mcp/", json=_PING, headers={**_ACCEPT, **headers}).status_code


def test_http_host_no_permitido(monkeypatch):
    monkeypatch.delenv("MCP_TOKEN", raising=False)
    assert _post(Host="evil.example") != 200


def test_http_remoto_sin_token_configurado_se_cierra(monkeypatch):
    monkeypatch.delenv("MCP_TOKEN", raising=False)
    assert _post() == 200
    assert _post(ip="203.0.113.5") == 401


def test_http_con_token(monkeypatch):
    monkeypatch.setenv("MCP_TOKEN", "token-de-prueba")
    monkeypatch.setenv("RENDER_EXTERNAL_HOSTNAME", "aura.example.com")
    remoto = {"ip": "203.0.113.5", "Host": "aura.example.com"}
    assert _post(**remoto) == 401
    assert _post(**remoto, Authorization="Bearer otro") == 401
    assert _post(**remoto, Authorization="Bearer token-de-prueba") == 200


@pytest.mark.parametrize("cabecera", [{"X-Forwarded-For": "127.0.0.1"}, {"Forwarded": "for=127.0.0.1"}])
def test_http_detras_de_proxy_no_hay_exencion_local(monkeypatch, cabecera):
    monkeypatch.delenv("MCP_TOKEN", raising=False)
    assert _post(**cabecera) == 401


def test_http_con_token_definido_se_exige_tambien_en_local(monkeypatch):
    monkeypatch.setenv("MCP_TOKEN", "token-de-prueba")
    assert _post() == 401
    assert _post(Authorization="Bearer token-de-prueba") == 200
