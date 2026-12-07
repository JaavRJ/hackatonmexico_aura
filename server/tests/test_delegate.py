import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import caja, circle, delegate, get_store, rules
from app.pey import FakePey
from app.schemas import Regla

CEL = "5512345678"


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


def verificado(c, fake, usuario="laura"):
    d = c.post("/api/circle/invite", json={"usuario": usuario, "respaldo": {"nombre": "Mama", "celular": CEL}}).json()
    wh(c, fake.pay_push(get_store().get(d["pagoId"]).transaction_id))
    return d["vinculoId"]


def cobro(c, monto=120.5):
    return c.post("/api/caja/c1/cobros", json={"monto": monto, "concepto": "Tacos"}).json()


def scan(c, qr, usuario="laura", **kw):
    return c.post("/api/pay/scan", json={"usuario": usuario, "qrString": qr, **kw})


def test_qr_desconocido(env):
    c, _, _ = env
    for qr in ("hola", '{"IDC":"nada"}'):
        r = scan(c, qr)
        assert r.status_code == 200 and r.json()["conocido"] is False


def test_punta_a_punta(env):
    c, store, fake = env
    verificado(c, fake)
    d = cobro(c)
    n = len(fake.calls)
    r = scan(c, d["qrString"])
    j = r.json()
    assert j["conocido"] and j["resultado"] == "enviado" and j["respaldo"] == "Mama" and j["monto"] == 120.5
    name, req = fake.calls[n]
    assert name == "create_push" and req.amount == 120.5 and req.phoneNumber == CEL
    assert req.concept == "laura · c1" and req.metadata == {"saleId": d["saleId"], "requester": "laura"}
    e = c.get(f"/api/caja/c1/cobros/{d['saleId']}").json()
    assert e["estado"] == "DELEGADO" and e["respaldo"] == "Mama"
    g = c.get(f"/api/pay/{j['pagoId']}").json()
    assert g["estado"] == "ENVIADO_AL_RESPALDO" and g["respaldo"] == "Mama" and g["comercio"] == "c1"
    wh(c, fake.pay_push(store.get(j["pagoId"]).transaction_id))
    g = c.get(f"/api/pay/{j['pagoId']}").json()
    assert g["estado"] == "PAGADO" and g["transactionId"]
    assert c.get(f"/api/caja/c1/cobros/{d['saleId']}").json()["estado"] == "PAGADO"
    c.get(f"/api/pay/{j['pagoId']}")
    h = rules.historial(circle.listar("laura")[0]["vinculo_id"])
    assert len(h) == 1 and h[0]["monto"] == 120.5 and h[0]["comercio"] == "c1"


def test_reescaneo_no_duplica_push(env):
    c, _, fake = env
    verificado(c, fake)
    d = cobro(c)
    a = scan(c, d["qrString"]).json()
    n = len(fake.calls)
    b = scan(c, d["qrString"]).json()
    assert b["pagoId"] == a["pagoId"] and len(fake.calls) == n


def test_fuera_de_regla_necesita_permiso(env):
    c, store, fake = env
    vn = verificado(c, fake)
    rules.set_regla(Regla(vinculo=vn, maximoPorPago=50))
    d = cobro(c)
    n = len(fake.calls)
    j = scan(c, d["qrString"]).json()
    assert j["resultado"] == "necesita_permiso" and "máximo" in j["motivo"] and j["pagoId"] is None
    assert len(fake.calls) == n
    assert c.get(f"/api/caja/c1/cobros/{d['saleId']}").json()["estado"] == "ABIERTO"
    # con permiso del respaldo se salta la regla
    assert scan(c, d["qrString"], conPermiso=True).json()["resultado"] == "enviado"


def test_sin_respaldo_verificado(env):
    c, _, fake = env
    d = cobro(c)
    j = scan(c, d["qrString"]).json()
    assert j["resultado"] == "necesita_permiso" and "respaldo" in j["motivo"]
    c.post("/api/circle/invite", json={"usuario": "laura", "respaldo": {"nombre": "Mama", "celular": CEL}})
    assert scan(c, d["qrString"]).json()["resultado"] == "necesita_permiso"  # PENDIENTE no cuenta


def test_pago_inexistente_404(env):
    c, _, _ = env
    assert c.get("/api/pay/nope").status_code == 404
