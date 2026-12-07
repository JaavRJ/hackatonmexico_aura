import json

import pytest
import respx
from fastapi.testclient import TestClient
from httpx import Response

from app.main import create_app
from app.payments import get_store
from app.pey import FakePey
from app.pey.client import HttpPey
from app.pey.base import PeyError
from app.schemas.models import EstadoPago as E
from app.schemas.models import Pago
from app.schemas.pey import PushCreateRequest, QrCreateRequest

URL = "/webhooks/pey/c1"


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    with TestClient(create_app()) as c:
        yield c, store, fake


def post(c, wh, headers=None):
    return c.post(URL, content=wh.body, headers=headers or wh.headers)


def pago_push(store, fake, monto=50.0, **kw):
    r = fake.create_push(PushCreateRequest(amount=monto, phoneNumber="5512345678"))
    p = store.add(Pago(id="p1", quienPide="a", quienPaga="b", monto=monto, transactionId=r.transactionId, **kw))
    return p, r.transactionId


def test_firma_valida_mueve_a_pagado(env):
    c, store, fake = env
    p, tx = pago_push(store, fake)
    r = post(c, fake.pay_push(tx))
    assert r.status_code == 200 and r.json() == {"ok": True, "duplicado": False}
    assert p.estado == E.PAGADO


def test_firma_invalida_401(env):
    c, store, fake = env
    p, tx = pago_push(store, fake)
    wh = fake.pay_push(tx)
    bad = FakePey(webhook_secret=FakePey().webhook_secret[:-4] + "AAAA").sign(wh.payload, "msg_x")
    assert post(c, bad).status_code == 401
    assert c.post(URL, content=wh.body, headers={}).status_code == 401
    assert c.post(URL, content=wh.body + " ", headers=wh.headers).status_code == 401
    assert p.estado == E.SOLICITADO


def test_comercio_sin_secreto_401(env):
    c, store, fake = env
    assert c.post("/webhooks/pey/otro", content="{}", headers={}).status_code == 401


def test_duplicado_por_webhook_id(env):
    c, store, fake = env
    p, tx = pago_push(store, fake)
    wh = fake.pay_push(tx)
    assert post(c, wh).json()["duplicado"] is False
    assert post(c, wh).json() == {"ok": True, "duplicado": True}


def test_duplicado_por_transaction_id_con_otro_webhook_id(env):
    c, store, fake = env
    p, tx = pago_push(store, fake)
    wh = fake.pay_push(tx)
    assert post(c, wh).json()["duplicado"] is False
    otro = fake.sign(wh.payload, "msg_otro")
    assert post(c, otro).json()["duplicado"] is True


def test_monto_distinto_por_conciliar(env):
    c, store, fake = env
    p, tx = pago_push(store, fake, 50)
    post(c, fake.pay_push(tx, amount=10))
    assert p.estado == E.POR_CONCILIAR and p.motivo == "monto distinto"


def test_pago_tardio_por_conciliar(env):
    c, store, fake = env
    p, tx = pago_push(store, fake, estado=E.VENCIDO)
    post(c, fake.pay_push(tx))
    assert p.estado == E.POR_CONCILIAR and p.motivo == "pago tardío"


def test_qr_concilia_por_codi_id(env):
    c, store, fake = env
    q = fake.create_qr(QrCreateRequest(amount=80, numRef="1"))
    p = store.add(Pago(id="q1", quienPide="a", quienPaga="b", monto=80, codiId=q.id))
    post(c, fake.pay_qr(q.id))
    assert p.estado == E.PAGADO and p.transaction_id


def test_reenvio_sobre_pagado_no_cambia(env):
    c, store, fake = env
    p, tx = pago_push(store, fake)
    post(c, fake.pay_push(tx))
    r = post(c, fake.sign(fake.pay_push(tx).payload, "msg_nuevo2"))
    assert r.status_code == 200 and p.estado == E.PAGADO


def test_evento_sin_pago_ok(env):
    c, store, fake = env
    fake.transactions["zz"] = None
    wh = fake.sign({"type": "codi.pn.payment_received", "amount": 1, "apiKeyId": "k", "datePaid": 1,
                    "transactionId": "ghost"})
    assert post(c, wh).status_code == 200


# --- HttpPey (sin red: respx) ---

@respx.mock
def test_httppey_headers_numref_expiration():
    route = respx.post("https://api.pey.mx/codi/pn").mock(
        return_value=Response(200, json={"transactionId": "T1", "codiId": "C1"}))
    h = HttpPey(api_key="k_test")
    r = h.create_push(PushCreateRequest(amount=1, phoneNumber="5512345678"))
    assert r.transactionId == "T1"
    req = route.calls[0].request
    body = json.loads(req.content)
    assert req.headers["authorization"] == "Bearer k_test"
    assert body["numRef"] == "0" and body["expiration"] >= 360


@respx.mock
def test_httppey_qr_y_transaction_y_error():
    respx.post("https://api.pey.mx/codi/qr").mock(
        return_value=Response(201, json={"id": "IDC1", "qrString": "{}"}))
    respx.get("https://api.pey.mx/transaction/T1").mock(
        return_value=Response(200, json={"transactionId": "T1", "status": "PAID", "amount": 5}))
    respx.get("https://api.pey.mx/transaction/NO").mock(
        return_value=Response(404, json={"error": {"message": "x", "type": "not_found", "requestId": "r1"}}))
    h = HttpPey(api_key="k")
    assert h.create_qr(QrCreateRequest(amount=5)).id == "IDC1"
    assert h.get_transaction("T1").status == "PAID"
    with pytest.raises(PeyError) as e:
        h.get_transaction("NO")
    assert e.value.status == 404 and e.value.request_id == "r1"
