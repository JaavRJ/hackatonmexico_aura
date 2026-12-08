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


def test_negocio_bloqueado_necesita_permiso_y_otros_siguen_permitidos():
    rules.set_bloqueados("v1", ["Bar Luna"])
    r = rules.evaluate(pago(10), "v1", comercio="bar luna", ahora=NOON)
    assert not r.permitido and "bloque" in r.motivo.lower()
    assert rules.evaluate(pago(10), "v1", comercio="tienda", ahora=NOON).permitido
    assert rules.evaluate(pago(10), "otro", comercio="bar luna", ahora=NOON).permitido


def test_negocio_no_registrado_se_rechaza_con_lookup_inyectado():
    rules.set_registro_lookup(lambda c: c == "tienda")
    assert rules.evaluate(pago(10), "v1", comercio="tienda", ahora=NOON).permitido
    assert not rules.evaluate(pago(10), "v1", comercio="bar", ahora=NOON).permitido


def test_endpoints_limites_bloqueos_y_pagos_recientes():
    rules.record_paid("v1", pago(5, "a"), comercio="tienda", ahora=NOON)
    rules.record_paid("v1", pago(7, "b"), comercio="cafe", ahora=NOON)
    with TestClient(app) as c:
        assert c.put("/api/rules/v1", json={"limiteDiario": 100, "maximoPorPago": 50}).status_code == 200
        assert c.put("/api/rules/v1/bloqueados", json={"comercios": ["bar", "bar", " casino "]}).json()["bloqueados"] == ["bar", "casino"]
        assert c.post("/api/rules/v1/bloqueados", json={"comercio": "antro"}).json()["bloqueados"] == ["bar", "casino", "antro"]
        assert c.delete("/api/rules/v1/bloqueados/bar").json()["bloqueados"] == ["casino", "antro"]
        d = c.get("/api/rules/v1", params={"ahora": NOON.isoformat()}).json()
        assert d["regla"]["limiteDiario"] == 100 and d["bloqueados"] == ["casino", "antro"]
        assert [p["pagoId"] for p in d["pagosRecientes"]] == ["b", "a"] and d["gastadoHoy"] == 12
        assert len(c.get("/api/rules/v1", params={"limite": 1}).json()["pagosRecientes"]) == 1
    assert not rules.evaluate(pago(5), "v1", comercio="casino", ahora=NOON).permitido


def test_put_regla_no_borra_bloqueos():
    rules.set_bloqueados("v1", ["bar"])
    with TestClient(app) as c:
        c.put("/api/rules/v1", json={"limiteDiario": 10})
    assert rules.get_bloqueados("v1") == ["bar"]
