import asyncio
import json

import pytest
from mcp.shared.memory import create_connected_server_and_client_session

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
