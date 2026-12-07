from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import caja, get_store
from app.pey import FakePey
from app.schemas.models import EstadoCobro as C
from app.schemas.models import EstadoPago as E
from app.schemas.models import Pago
from app.schemas.pey import idc_from_qr_string

URL = "/api/caja/c1/cobros"


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    caja.reset()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    caja.set_pey_factory(lambda comercio: fake)
    with TestClient(create_app()) as c:
        yield c, store, fake
    caja.set_pey_factory(None)


def crear(c, monto=120.5, concepto="Tacos"):
    r = c.post(URL, json={"monto": monto, "concepto": concepto})
    assert r.status_code == 200, r.text
    return r.json()


def estado(c, sale):
    r = c.get(f"{URL}/{sale}")
    assert r.status_code == 200
    return r.json()


def test_crear_cobro_manda_qr_a_pey(env):
    c, store, fake = env
    d = crear(c)
    assert set(d) == {"saleId", "idc", "qrString", "expira"}
    req = fake.calls[0][1]
    assert fake.calls[0][0] == "create_qr" and req.expiration == 360 and req.amount == 120.5
    assert req.metadata == {"saleId": d["saleId"]} and req.numRef.isdigit()
    assert idc_from_qr_string(d["qrString"]) == d["idc"]
    assert caja.find_by_idc(d["idc"]).sale_id == d["saleId"]
    assert estado(c, d["saleId"]) == {"saleId": d["saleId"], "estado": "ABIERTO", "monto": 120.5, "respaldo": None}


def test_monto_invalido_422(env):
    c, _, _ = env
    assert c.post(URL, json={"monto": 0}).status_code == 422


def test_venta_ajena_404(env):
    c, _, _ = env
    d = crear(c)
    assert c.get(f"/api/caja/otro/cobros/{d['saleId']}").status_code == 404
    assert c.get(f"{URL}/nope").status_code == 404


def test_pago_directo_del_qr_marca_pagado(env):
    c, store, fake = env
    d = crear(c)
    wh = fake.pay_qr(d["idc"])
    r = c.post("/webhooks/pey/c1", content=wh.body, headers=wh.headers)
    assert r.status_code == 200
    assert estado(c, d["saleId"])["estado"] == "PAGADO"


def test_delegado_oculta_qr_y_luego_pagado(env):
    c, store, fake = env
    d = crear(c)
    pago = store.add(Pago(id="p1", quienPide="laura", quienPaga="mama", cobro=d["saleId"], monto=120.5))
    assert caja.marcar_delegada(d["saleId"], "Laura", "p1")
    e = estado(c, d["saleId"])
    assert e["estado"] == "DELEGADO" and e["respaldo"] == "Laura"
    pago.estado = E.PAGADO
    e = estado(c, d["saleId"])
    assert e["estado"] == "PAGADO" and e["respaldo"] == "Laura"


def test_marcar_delegada_venta_inexistente(env):
    assert caja.marcar_delegada("nada", "x", "p") is False


def test_vencido_por_tiempo_y_delegado_vencido(env):
    c, store, _ = env
    d = crear(c)
    tarde = datetime.now(timezone.utc) + timedelta(seconds=400)
    assert caja.estado(d["saleId"], now=tarde).estado == C.VENCIDO
    store.add(Pago(id="p2", quienPide="x", quienPaga="y", cobro=d["saleId"], monto=1, estado=E.VENCIDO))
    caja.marcar_delegada(d["saleId"], "Laura", "p2")
    assert estado(c, d["saleId"])["estado"] == "VENCIDO"


def test_pagina_estatica(env):
    c, _, _ = env
    html = c.get("/static/caja/").text
    assert "qrMatrix" in html and "Esperando al respaldo de" in html and "¡Pagado!" in html
    assert "innerHTML" not in html
    assert "qrMatrix" in c.get("/static/caja/qr.js").text
