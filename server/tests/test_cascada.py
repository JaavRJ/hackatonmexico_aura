import time

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import caja, circle, delegate, get_store, rules
from app.pey import FakePey

MAMA, PAPA, TIA = "5511111111", "5522222222", "5533333333"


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
    delegate.reset()


def wh(c, w):
    assert c.post("/webhooks/pey/c1", content=w.body, headers=w.headers).status_code == 200


def alta(c, fake, nombre, cel, usuario="laura"):
    d = c.post("/api/circle/invite", json={"usuario": usuario, "respaldo": {"nombre": nombre, "celular": cel}}).json()
    wh(c, fake.pay_push(get_store().get(d["pagoId"]).transaction_id))
    return d["vinculoId"]


def escanear(c):
    q = c.post("/api/caja/c1/cobros", json={"monto": 50, "concepto": "Tacos"}).json()
    return c.post("/api/pay/scan", json={"usuario": "laura", "qrString": q["qrString"]}).json(), q["qrString"]


def pushes(fake, cobro_push=50):
    return [r for n, r in fake.calls if n == "create_push" and r.amount == cobro_push]


def estado(c, pid):
    return c.get(f"/api/pay/{pid}").json()


def test_orden_de_respaldos_y_reordenar(env):
    c, _, fake = env
    a, b = alta(c, fake, "Mama", MAMA), alta(c, fake, "Papa", PAPA)
    assert [r["nombre"] for r in c.get("/api/circle/laura").json()["respaldos"]] == ["Mama", "Papa"]
    assert c.put("/api/circle/laura/orden", json={"vinculoIds": [b]}).status_code == 200
    assert [r["nombre"] for r in c.get("/api/circle/laura").json()["respaldos"]] == ["Papa", "Mama"]
    assert c.put("/api/circle/laura/orden", json={"vinculoIds": ["vn_otro"]}).status_code == 422


def test_primero_vence_pasa_al_segundo(env):
    c, store, fake = env
    alta(c, fake, "Mama", MAMA), alta(c, fake, "Papa", PAPA)
    delegate.set_cascada_timeout(1)
    r, _ = escanear(c)
    assert r["respaldo"] == "Mama" and len(pushes(fake)) == 1
    assert estado(c, r["pagoId"])["estado"] == "ENVIADO_AL_RESPALDO" and len(pushes(fake)) == 1  # aún vivo: sin segundo push
    time.sleep(1.2)
    e = estado(c, r["pagoId"])  # el mismo pagoId sigue siendo el que se sondea
    assert e["estado"] == "ENVIADO_AL_RESPALDO" and e["respaldo"] == "Papa"
    ps = pushes(fake)
    assert [p.phoneNumber for p in ps] == [MAMA, PAPA]
    assert estado(c, r["pagoId"])["respaldo"] == "Papa" and len(pushes(fake)) == 2  # sin tercer push
    vivos = [p for p in store.pagos.values() if p.cobro and p.estado.value == "ENVIADO_AL_RESPALDO"]
    assert len(vivos) == 1


def test_primero_paga_no_hay_segundo_push(env):
    c, store, fake = env
    alta(c, fake, "Mama", MAMA), alta(c, fake, "Papa", PAPA)
    delegate.set_cascada_timeout(1)
    r, _ = escanear(c)
    wh(c, fake.pay_push(store.get(r["pagoId"]).transaction_id))
    time.sleep(1.2)
    assert estado(c, r["pagoId"])["estado"] == "PAGADO"
    assert len(pushes(fake)) == 1


def test_rechazado_pasa_al_siguiente_y_ultimo_termina(env):
    c, store, fake = env
    alta(c, fake, "Mama", MAMA), alta(c, fake, "Papa", PAPA)
    r, _ = escanear(c)
    assert c.post(f"/api/circle/pago/{r['pagoId']}/rechazo").json()["respaldo"] == "Papa"
    assert [p.phoneNumber for p in pushes(fake)] == [MAMA, PAPA]
    assert estado(c, r["pagoId"])["respaldo"] == "Papa"
    assert c.post(f"/api/circle/pago/{r['pagoId']}/rechazo").status_code == 404  # el viejo ya no está abierto
    nuevo = delegate._cadenas[store.get(r["pagoId"]).cobro]["pagos"][-1]
    assert c.post(f"/api/circle/pago/{nuevo}/rechazo").json()["estado"] == "VENCIDO"  # sin más respaldos
    assert len(pushes(fake)) == 2 and estado(c, r["pagoId"])["estado"] == "VENCIDO"


def test_sin_cascada_con_pey_real_usa_360(env):
    c, store, fake = env
    alta(c, fake, "Mama", MAMA)
    delegate.set_cascada_timeout(1)
    assert delegate._timeout() == (1, 0)  # con FakePey la cascada se acelera

    class Real:  # cliente que no es FakePey
        pass
    circle.set_pey(Real())
    assert delegate._timeout() == (360, 60)
