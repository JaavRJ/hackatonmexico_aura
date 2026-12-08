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


class _RealPey:
    """Proxy que NO es FakePey (como pey real) y deja fijar el estado que pey reporta del push."""
    def __init__(self, fake, status="PENDING", falla=False):
        self._f, self.status, self.falla = fake, status, falla

    def __getattr__(self, n):
        return getattr(self._f, n)

    def get_transaction(self, tx):
        if self.falla:
            raise RuntimeError("pey caido")
        t = self._f.get_transaction(tx)
        t.status = self.status
        return t


def _rechazo(c, pid, tok=None):
    return c.post(f"/api/circle/pago/{pid}/rechazo", headers={"X-Respaldo-Token": tok} if tok else {})


def test_rechazo_real_exige_token_del_respaldo(env):
    c, store, fake = env
    mama = alta(c, fake, "Mama", MAMA); alta(c, fake, "Papa", PAPA)
    r, _ = escanear(c)
    real = _RealPey(fake, "REJECTED")
    circle.set_pey(real)
    assert _rechazo(c, r["pagoId"]).status_code == 403  # sin token
    assert _rechazo(c, r["pagoId"], "otro").status_code == 403  # token ajeno
    assert len(pushes(fake)) == 1 and estado(c, r["pagoId"])["estado"] != "VENCIDO"
    assert _rechazo(c, r["pagoId"], delegate.token_rechazo(r["pagoId"])).json()["respaldo"] == "Papa"
    assert len(pushes(fake)) == 2


def test_rechazo_no_avanza_si_pey_no_confirma(env):
    c, store, fake = env
    mama = alta(c, fake, "Mama", MAMA); alta(c, fake, "Papa", PAPA)
    r, _ = escanear(c)
    for st, falla in (("PENDING", False), ("PAID", False), (None, False), ("PENDING", True)):
        circle.set_pey(_RealPey(fake, st, falla))
        assert _rechazo(c, r["pagoId"], delegate.token_rechazo(r["pagoId"])).status_code == 409
        assert len(pushes(fake)) == 1 and estado(c, r["pagoId"])["estado"] != "VENCIDO"
    circle.set_pey(_RealPey(fake, "CANCELLED"))
    assert _rechazo(c, r["pagoId"], delegate.token_rechazo(r["pagoId"])).status_code == 200
    assert len(pushes(fake)) == 2


def test_rechazo_con_fakepey_conserva_demo(env):
    c, store, fake = env
    alta(c, fake, "Mama", MAMA), alta(c, fake, "Papa", PAPA)
    r, _ = escanear(c)
    assert _rechazo(c, r["pagoId"], "equivocado").status_code == 403  # token dado y malo: siempre 403


def test_token_rechazo_es_secreto_y_no_es_el_vinculo(env):
    c, store, fake = env
    mama = alta(c, fake, "Mama", MAMA); alta(c, fake, "Papa", PAPA)
    r, _ = escanear(c)
    tok = delegate.token_rechazo(r["pagoId"])
    assert tok and tok != mama and len(tok) >= 24
    assert tok not in c.get("/api/circle/laura").text and tok not in str(estado(c, r["pagoId"]))
    circle.set_pey(_RealPey(fake, "REJECTED"))
    assert _rechazo(c, r["pagoId"], mama).status_code == 403  # el vinculoId público ya no sirve
    assert _rechazo(c, r["pagoId"], tok).status_code == 200
