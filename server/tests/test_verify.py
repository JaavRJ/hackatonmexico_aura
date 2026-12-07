from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import circle, get_store, verify
from app.pey import FakePey


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    circle.reset()
    verify.reset()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    circle.set_pey(fake)
    with TestClient(create_app()) as c:
        yield c, store, fake
    circle.set_pey(None)


def pay(c, wh):
    return c.post("/webhooks/pey/c1", content=wh.body, headers=wh.headers)


def alta(c, store, fake, nombre, cel, pagar=True):
    d = c.post("/api/circle/invite", json={"usuario": "abuela", "respaldo": {"nombre": nombre, "celular": cel}}).json()
    if pagar:
        pay(c, fake.pay_push(store.get(d["pagoId"]).transaction_id))
    return d


def test_contacto_fuera_del_circulo_no_envia_push(env):
    c, store, fake = env
    alta(c, store, fake, "Ana", "5512345678")
    n = len(fake.calls)
    r = c.post("/api/verify", json={"usuario": "abuela", "contacto": "Juan"})
    assert r.status_code == 403 and len(fake.calls) == n


def test_respaldo_pendiente_no_recibe_verificacion(env):
    c, store, fake = env
    alta(c, store, fake, "Ana", "5512345678", pagar=False)
    n = len(fake.calls)
    assert c.post("/api/verify", json={"usuario": "abuela", "contacto": "Ana"}).status_code == 403
    assert len(fake.calls) == n


def test_otro_usuario_no_puede_verificar_a_mi_respaldo(env):
    c, store, fake = env
    alta(c, store, fake, "Ana", "5512345678")
    assert c.post("/api/verify", json={"usuario": "otro", "contacto": "Ana"}).status_code == 403


def test_pagado_dice_si_era(env):
    c, store, fake = env
    alta(c, store, fake, "Juan", "5598765432")
    r = c.post("/api/verify", json={"usuario": "abuela", "contacto": "juan"})
    assert r.status_code == 200
    d = r.json()
    _, req = fake.calls[-1]
    assert req.amount == 0.01 and req.phoneNumber == "5598765432"
    assert c.get(f"/api/verify/{d['verificacionId']}").json()["estado"] == "PENDIENTE"
    pay(c, fake.pay_push(store.get(d["verificacionId"]).transaction_id))
    g = c.get(f"/api/verify/{d['verificacionId']}").json()
    assert g["estado"] == "CONFIRMADO" and g["mensaje"] == "Sí era Juan"


def test_vencido_avisa_a_otros_respaldos(env):
    c, store, fake = env
    alta(c, store, fake, "Juan", "5598765432")
    alta(c, store, fake, "Laura", "5511111111")
    d = c.post("/api/verify", json={"usuario": "abuela", "contacto": "5598765432"}).json()
    store.get(d["verificacionId"]).expira = datetime.now(timezone.utc) - timedelta(hours=1)
    g = c.get(f"/api/verify/{d['verificacionId']}").json()
    assert g["estado"] == "VENCIDO" and g["mensaje"] == "No deposites nada" and g["avisados"] == ["Laura"]
    assert len(verify.alertas()) == 1
    c.get(f"/api/verify/{d['verificacionId']}")
    assert len(verify.alertas()) == 1


def test_verificacion_inexistente_404(env):
    assert env[0].get("/api/verify/nope").status_code == 404
