from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import circle, get_store, rules
from app.pey import FakePey

BODY = {"usuario": "abuela", "respaldo": {"nombre": "Ana", "celular": "5512345678"}}


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    circle.reset()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    circle.set_pey(fake)
    with TestClient(create_app()) as c:
        yield c, store, fake
    circle.set_pey(None)


def pay(c, wh):
    return c.post("/webhooks/pey/c1", content=wh.body, headers=wh.headers)


def test_invite_pendiente_con_push_de_un_centavo(env):
    c, store, fake = env
    r = c.post("/api/circle/invite", json=BODY)
    assert r.status_code == 200
    d = r.json()
    assert d["estado"] == "PENDIENTE" and d["vinculoId"] and d["pagoId"] and d["expira"]
    _, req = fake.calls[0]
    assert req.amount == 0.01 and req.concept == "Alta AURA abuela" and req.phoneNumber == "5512345678"
    assert store.get(d["pagoId"]).transaction_id in fake.pushes


def test_webhook_verifica_y_aparece_en_panel(env):
    c, store, fake = env
    d = c.post("/api/circle/invite", json=BODY).json()
    pay(c, fake.pay_push(store.get(d["pagoId"]).transaction_id))
    lst = c.get("/api/circle/abuela").json()
    assert lst["respaldos"] == [{"vinculoId": d["vinculoId"], "nombre": "Ana", "celular": "5512345678", "estado": "VERIFICADO"}]
    assert d["vinculoId"] in rules.panel_vinculos(d["vinculoId"])


def test_pendiente_no_duplica_push(env):
    c, _, fake = env
    a = c.post("/api/circle/invite", json=BODY).json()
    b = c.post("/api/circle/invite", json=BODY).json()
    assert a["vinculoId"] == b["vinculoId"] and a["pagoId"] == b["pagoId"] and len(fake.calls) == 1


def test_vence_y_se_reintenta(env):
    c, store, fake = env
    d = c.post("/api/circle/invite", json=BODY).json()
    store.get(d["pagoId"]).expira = datetime.now(timezone.utc) - timedelta(hours=1)
    assert c.get("/api/circle/abuela").json()["respaldos"][0]["estado"] == "VENCIDO"
    r = c.post("/api/circle/invite", json=BODY).json()
    assert r["vinculoId"] == d["vinculoId"] and r["estado"] == "PENDIENTE" and r["pagoId"] != d["pagoId"]
    pay(c, fake.pay_push(store.get(r["pagoId"]).transaction_id))
    assert c.get("/api/circle/abuela").json()["respaldos"][0]["estado"] == "VERIFICADO"


def test_listar_vacio_y_celular_invalido(env):
    c, _, _ = env
    assert c.get("/api/circle/nadie").json() == {"usuario": "nadie", "respaldos": []}
    bad = {"usuario": "x", "respaldo": {"nombre": "A", "celular": "123"}}
    assert c.post("/api/circle/invite", json=bad).status_code == 422
