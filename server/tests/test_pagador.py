"""Contrato pagador (PAY-037): quién paga un escaneo, `yo` (celular propio) o `respaldo` (por defecto)."""
import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app.main import create_app
from app.payments import caja, circle, delegate, get_store, rules
from app.pey import FakePey
from app.schemas import Regla, ScanRequest

CEL = "5512345678"  # celular del respaldo
MIO = "5599998888"  # celular propio del usuario


@pytest.fixture
def env():
    store = get_store()
    store.__init__()
    for m in (caja, circle, delegate, rules):
        m.reset()
    fake = FakePey()
    store.set_secret("c1", fake.webhook_secret)
    circle.set_pey(fake)
    caja.set_pey_factory(lambda comercio: fake)
    with TestClient(create_app()) as c:
        yield c, store, fake
    circle.set_pey(None)
    caja.set_pey_factory(None)


def wh(c, w):
    r = c.post("/webhooks/pey/c1", content=w.body, headers=w.headers)
    assert r.status_code == 200
    return r


def verificado(c, fake, usuario="sofi"):
    d = c.post("/api/circle/invite", json={"usuario": usuario, "respaldo": {"nombre": "Laura", "celular": CEL}}).json()
    wh(c, fake.pay_push(get_store().get(d["pagoId"]).transaction_id))
    return d["vinculoId"]


def cobro(c, monto=80.0):
    return c.post("/api/caja/c1/cobros", json={"monto": monto, "concepto": "Tortillas"}).json()


def scan_yo(c, qr, usuario="sofi", celular=MIO, **kw):
    return c.post("/api/pay/scan", json={"usuario": usuario, "qrString": qr, "pagador": "yo", "celular": celular, **kw})


def pushes(fake):
    return [req for name, req in fake.calls if name == "create_push"]


def test_pagador_por_defecto_es_respaldo():
    req = ScanRequest(usuario="sofi", qrString="x")
    assert req.pagador == "respaldo" and req.celular is None


def test_yo_sin_celular_es_error_de_validacion():
    with pytest.raises(ValidationError):
        ScanRequest(usuario="sofi", qrString="x", pagador="yo")


def test_puede_pagar_solo_es_false_por_defecto():
    assert rules.puede_pagar_solo("vn_cualquiera") is False


def test_respaldo_sin_cambios(env):
    c, _, fake = env
    verificado(c, fake)
    d = cobro(c)
    r = c.post("/api/pay/scan", json={"usuario": "sofi", "qrString": d["qrString"]}).json()
    assert r["resultado"] == "enviado" and r["respaldo"] == "Laura"
    assert pushes(fake)[-1].phoneNumber == CEL


def test_yo_sin_respaldo_empuja_a_su_celular(env):
    c, store, fake = env
    d = cobro(c)
    r = scan_yo(c, d["qrString"]).json()
    assert r["resultado"] == "enviado" and r["pagoId"]
    assert pushes(fake)[-1].phoneNumber == MIO
    assert store.get(r["pagoId"]).quien_paga == MIO


def test_yo_con_respaldo_sin_puede_solo_necesita_permiso(env):
    c, _, fake = env
    verificado(c, fake)
    d = cobro(c)
    n = len(pushes(fake))
    r = scan_yo(c, d["qrString"]).json()
    assert r["resultado"] == "necesita_permiso" and r["respaldo"] == "Laura"
    assert len(pushes(fake)) == n  # no se manda ningún push


def test_yo_con_puede_solo_true_empuja_a_su_celular(env):
    c, store, fake = env
    vid = verificado(c, fake)
    rules.set_puede_pagar_solo(vid, True)
    d = cobro(c)
    r = scan_yo(c, d["qrString"]).json()
    assert r["resultado"] == "enviado"
    assert pushes(fake)[-1].phoneNumber == MIO


def test_yo_no_cobra_dos_veces(env):
    c, _, fake = env
    d = cobro(c)
    a = scan_yo(c, d["qrString"]).json()
    n = len(pushes(fake))
    b = scan_yo(c, d["qrString"]).json()
    assert b["pagoId"] == a["pagoId"]
    assert len(pushes(fake)) == n


def test_yo_pagado_con_webhook(env):
    c, store, fake = env
    d = cobro(c)
    pid = scan_yo(c, d["qrString"]).json()["pagoId"]
    wh(c, fake.pay_push(store.get(pid).transaction_id))
    assert c.get(f"/api/pay/{pid}").json()["estado"] == "PAGADO"


def test_yo_con_con_permiso_no_salta_puede_pagar_solo(env):
    c, _, fake = env
    verificado(c, fake)
    d = cobro(c)
    n = len(pushes(fake))
    r = scan_yo(c, d["qrString"], conPermiso=True).json()
    assert r["resultado"] == "necesita_permiso"
    assert len(pushes(fake)) == n


def test_yo_con_con_permiso_no_salta_los_limites(env):
    c, _, fake = env
    vid = verificado(c, fake)
    rules.set_puede_pagar_solo(vid, True)
    rules.set_regla(Regla(vinculo=vid, maximo_por_pago=10))
    d = cobro(c)
    n = len(pushes(fake))
    r = scan_yo(c, d["qrString"], conPermiso=True).json()
    assert r["resultado"] == "necesita_permiso"
    assert len(pushes(fake)) == n
