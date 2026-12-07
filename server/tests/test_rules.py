from datetime import datetime

import pytest
from fastapi.testclient import TestClient

from app.main import app
from app.payments import rules
from app.schemas import Pago

NOON = datetime(2026, 12, 6, 12, 0)


@pytest.fixture(autouse=True)
def _clean():
    rules.reset()
    yield
    rules.reset()


def pago(monto, i="p1"):
    return Pago(id=i, quienPide="sofi", quienPaga="mama", monto=monto)


def put(c, v="v1", **kw):
    return c.put(f"/api/rules/{v}", json=kw)


def test_sofi_100_diarios_permite_45_dos_veces_y_rechaza_el_tercero():
    with TestClient(app) as c:
        assert put(c, limiteDiario=100).status_code == 200
    for i in (1, 2):
        p = pago(45, f"p{i}")
        assert rules.evaluate(p, "v1", ahora=NOON).permitido
        rules.record_paid("v1", p, ahora=NOON)
    r = rules.evaluate(pago(45, "p3"), "v1", ahora=NOON)
    assert not r.permitido and "límite diario" in r.motivo
    # al día siguiente vuelve a permitir
    assert rules.evaluate(pago(45), "v1", ahora=datetime(2026, 12, 7, 9, 0)).permitido


def test_sin_regla_permite():
    assert rules.evaluate(pago(500), "nadie", ahora=NOON).permitido


def test_maximo_por_pago_comercios_y_horario():
    with TestClient(app) as c:
        body = put(c, maximoPorPago=50, comerciosPermitidos=["tienda"], horaInicio="08:00", horaFin="20:00").json()
    assert body["maximoPorPago"] == 50 and body["horaInicio"].startswith("08:00")
    assert not rules.evaluate(pago(60), "v1", comercio="tienda", ahora=NOON).permitido
    assert not rules.evaluate(pago(10), "v1", comercio="bar", ahora=NOON).permitido
    assert not rules.evaluate(pago(10), "v1", comercio="tienda", ahora=datetime(2026, 12, 6, 23, 0)).permitido
    assert rules.evaluate(pago(10), "v1", comercio="tienda", ahora=NOON).permitido


def test_panel_y_estatico():
    rules.link_panel("tok", "v1", "Sofi")
    rules.record_paid("v1", Pago(id="p", quienPide="a", quienPaga="b", monto=5, transactionId="tx1"), ahora=NOON)
    with TestClient(app) as c:
        d = c.get("/api/panel", params={"t": "tok"}).json()
        assert d["respaldos"][0]["nombre"] == "Sofi" and d["respaldos"][0]["historial"][0]["transactionId"] == "tx1"
        assert c.get("/api/panel", params={"t": "otro"}).json() == {"respaldos": []}
        assert "Panel del respaldo" in c.get("/static/panel/?t=tok").text
