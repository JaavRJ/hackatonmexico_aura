from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import charge, get_store
from app.pey import FakePey

A = {"nombre": "Juan", "celular": "5512345678"}


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    charge.set_pey_factory(lambda usuario: fake)
    with TestClient(create_app()) as c:
        yield c, store, fake
    charge.set_pey_factory(None)


def pay(c, wh):
    return c.post("/webhooks/pey/c1", content=wh.body, headers=wh.headers)


def test_push_pagado_por_webhook(env):
    c, store, fake = env
    r = c.post("/api/charge", json={"usuario": "doÃ±a", "tipo": "push", "monto": 150, "a": A})
    assert r.status_code == 200
    d = r.json()
    assert d["tipo"] == "push" and d["estado"] == "ABIERTO" and d["pagoId"] == d["cobroId"]
    _, req = fake.calls[0]
    assert req.amount == 150 and req.phoneNumber == "5512345678"
    assert c.get(f"/api/charge/{d['cobroId']}").json()["estado"] == "ABIERTO"
    assert pay(c, fake.pay_push(store.get(d["pagoId"]).transaction_id)).status_code == 200
    assert c.get(f"/api/charge/{d['cobroId']}").json()["estado"] == "PAGADO"


def test_push_sin_contacto_422(env):
    c, *_ = env
    assert c.post("/api/charge", json={"usuario": "u", "tipo": "push", "monto": 5}).status_code == 422


def test_qr_pagado_por_webhook(env):
    c, store, fake = env
    d = c.post("/api/charge", json={"usuario": "tienda", "tipo": "qr", "monto": 45}).json()
    assert '"IDC"' in d["qrString"] and d["url"] is None
    idc = store.get(d["cobroId"]).codi_id
    pay(c, fake.pay_qr(idc))
    assert c.get(f"/api/charge/{d['cobroId']}").json()["estado"] == "PAGADO"


def test_link_pagado_por_webhook(env):
    c, store, fake = env
    d = c.post("/api/charge", json={"usuario": "tienda", "tipo": "link", "monto": 1500}).json()
    assert d["url"].startswith("https://") and d["qrString"] is None
    assert fake.calls[0][0] == "create_payment_link"
    link_id = next(iter(store.link_ids))
    pay(c, fake.pay_link(link_id))
    assert c.get(f"/api/charge/{d['cobroId']}").json()["estado"] == "PAGADO"


def test_monto_distinto_por_conciliar(env):
    c, store, fake = env
    d = c.post("/api/charge", json={"usuario": "t", "tipo": "qr", "monto": 45}).json()
    pay(c, fake.pay_qr(store.get(d["cobroId"]).codi_id, amount=10))
    assert c.get(f"/api/charge/{d['cobroId']}").json()["estado"] == "POR_CONCILIAR"


def test_vencido_y_desconocido(env):
    c, store, _ = env
    d = c.post("/api/charge", json={"usuario": "t", "tipo": "qr", "monto": 45}).json()
    assert charge.estado(d["cobroId"], now=datetime.now(timezone.utc) + timedelta(hours=1)).estado.value == "VENCIDO"
    assert c.get("/api/charge/nope").status_code == 404


def test_qr_png(env):
    c, *_ = env
    d = c.post("/api/charge", json={"usuario": "t", "tipo": "qr", "monto": 45}).json()
    r = c.get(f"/api/charge/{d['cobroId']}/qr.png")
    assert r.status_code == 200 and r.content[:4] == b"\x89PNG"
    link = c.post("/api/charge", json={"usuario": "t", "tipo": "link", "monto": 5}).json()
    assert c.get(f"/api/charge/{link['cobroId']}/qr.png").status_code == 404
