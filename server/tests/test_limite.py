from datetime import datetime

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import circle, rules
from app.schemas import Pago, Regla

RESPALDO = {"vinculo_id": "v1", "nombre": "Ana", "celular": "5512345678", "estado": "VERIFICADO"}


@pytest.fixture
def env(monkeypatch):
    rules.reset()
    lista = []
    monkeypatch.setattr(circle, "listar", lambda usuario: list(lista))
    with TestClient(create_app()) as c:
        yield c, lista
    rules.reset()


def test_limite_con_regla_da_disponible(env):
    c, lista = env
    lista.append(RESPALDO)
    rules.set_regla(Regla(vinculo="v1", limiteDiario=500))
    r = c.get("/api/pay/limite/abuela")
    assert r.status_code == 200
    assert r.json() == {"respaldo": "Ana", "limiteDiario": 500.0, "gastadoHoy": 0.0, "disponible": 500.0}


def test_limite_sin_regla_da_null(env):
    c, lista = env
    lista.append(RESPALDO)
    r = c.get("/api/pay/limite/abuela")
    assert r.status_code == 200
    assert r.json() == {"respaldo": "Ana", "limiteDiario": None, "gastadoHoy": 0.0, "disponible": None}


def test_limite_sin_respaldo_verificado_404(env):
    c, lista = env
    assert c.get("/api/pay/limite/abuela").status_code == 404
    lista.append({**RESPALDO, "estado": "PENDIENTE"})
    assert c.get("/api/pay/limite/abuela").status_code == 404


def test_limite_resta_lo_pagado_hoy(env):
    c, lista = env
    lista.append(RESPALDO)
    rules.set_regla(Regla(vinculo="v1", limiteDiario=500))
    rules.record_paid("v1", Pago(id="p1", quienPide="sofi", quienPaga="abuela", monto=85), ahora=datetime.now())
    rules.record_paid("v1", Pago(id="p0", quienPide="sofi", quienPaga="abuela", monto=300), ahora=datetime(2020, 1, 1, 9, 0))
    d = c.get("/api/pay/limite/abuela").json()
    assert d["gastadoHoy"] == 85.0 and d["disponible"] == 415.0
    rules.record_paid("v1", Pago(id="p2", quienPide="sofi", quienPaga="abuela", monto=900), ahora=datetime.now())
    assert c.get("/api/pay/limite/abuela").json()["disponible"] == 0.0


def pagina_pagar():
    with TestClient(create_app()) as c:
        return c.get("/static/pagar/").text


def test_pagar_estado_y_cifra_al_menos_48px():
    html = pagina_pagar()
    assert ".estado{font-size:max(48px," in html  # "Esperando a…", permiso y fallo
    assert "#mQuedan{font-size:max(48px," in html  # lo que te queda hoy
    assert "#pagadoCifra{" in html and "font-size:max(48px," in html.split("#pagadoCifra{")[1].split("}")[0]


def test_pagar_muestra_nombre_del_comercio_no_el_id(tmp_path, monkeypatch):
    monkeypatch.setenv("AURA_DB_PATH", str(tmp_path / "aura.db"))
    with TestClient(create_app()) as c:
        assert c.get("/negocios/don-pepe").json()["nombre"] == "Abarrotes Don Pepe"
    html = pagina_pagar()
    assert 'fetch("/negocios/" + encodeURIComponent(' in html
    assert '" · " + d.comercio' not in html
