import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import caja, get_store
from app.pey import FakePey
from app.schemas.pey import idc_from_qr_string


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    caja.reset()
    fake = FakePey()
    store.set_secret("don-pepe", fake.webhook_secret)
    caja.set_pey_factory(lambda comercio: fake)
    with TestClient(create_app()) as c:
        yield c, fake
    caja.set_pey_factory(None)


def test_catalogo_seis_productos(env):
    c, _ = env
    d = c.get("/api/tienda/productos").json()
    assert d["comercio"] == "don-pepe" and len(d["productos"]) == 6
    assert any(p["id"] == "tortillas" for p in d["productos"])


def test_checkout_crea_cobro_con_idc_y_precio_del_servidor(env):
    c, _ = env
    r = c.post("/api/tienda/checkout", json={"items": [{"id": "tortillas", "cantidad": 2}, {"id": "leche", "cantidad": 1}]})
    assert r.status_code == 200, r.text
    d = r.json()
    assert d["monto"] == 27.02
    assert idc_from_qr_string(d["qrString"]) == d["idc"]
    cobro = caja.find_by_idc(d["idc"])
    assert cobro is not None and cobro.comercio == "don-pepe" and cobro.sale_id == d["saleId"]
    e = c.get(f"/api/caja/don-pepe/cobros/{d['saleId']}").json()
    assert e["estado"] == "ABIERTO" and e["monto"] == 27.02


@pytest.mark.parametrize("body", [
    {"items": []},
    {"items": [{"id": "nada", "cantidad": 1}]},
    {"items": [{"id": "pan", "cantidad": 0}]},
    {"items": [{"id": "pan", "cantidad": 1}], "precio": 1},
])
def test_checkout_rechaza_entrada_invalida(env, body):
    c, _ = env
    assert c.post("/api/tienda/checkout", json=body).status_code == 422


def test_pagina_estatica_sin_cdn_ni_innerhtml(env):
    c, _ = env
    r = c.get("/static/tienda/")
    assert r.status_code == 200 and "Tiendita de Don Pepe" in r.text
    assert "http://" not in r.text and "https://" not in r.text and "innerHTML" not in r.text
    assert c.get("/static/caja/qr.js").status_code == 200
