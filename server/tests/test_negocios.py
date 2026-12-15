import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.payments import caja, get_store
from app.pey import FakePey


@pytest.fixture
def env(tmp_path, monkeypatch):
    monkeypatch.setenv("AURA_DB_PATH", str(tmp_path / "aura.db"))
    get_store().__init__()
    caja.reset()
    caja.set_pey_factory(None)
    yield
    caja.set_pey_factory(None)
    caja.reset()


def alta(c, **kw):
    body = {"nombre": "Tacos El Güero", "celular": "5512345678", **kw}
    return c.post("/negocios", json=body)


def test_alta_devuelve_id_y_token_y_get_sin_token(env):
    with TestClient(create_app()) as c:
        r = alta(c, clabe="012345678901234567")
        assert r.status_code == 200, r.text
        d = r.json()
        assert d["id"] == "tacos-el-guero" and d["token"] and d["clabe"] == "012345678901234567"
        g = c.get(f"/negocios/{d['id']}")
        assert g.status_code == 200 and "token" not in g.json() and g.json()["nombre"] == "Tacos El Güero"
        assert alta(c).json()["id"] == "tacos-el-guero-2"


def test_alta_valida_celular(env):
    with TestClient(create_app()) as c:
        assert alta(c, celular="123").status_code == 422
        assert alta(c, clabe="12").status_code == 422


def test_persiste_al_recrear_la_app(env):
    with TestClient(create_app()) as c:
        nid = alta(c).json()["id"]
    with TestClient(create_app()) as c2:
        assert c2.get(f"/negocios/{nid}").json()["nombre"] == "Tacos El Güero"


def test_negocio_desconocido_404(env):
    with TestClient(create_app()) as c:
        assert c.get("/negocios/nadie").status_code == 404
        r = c.post("/api/caja/nadie/cobros", json={"monto": 10, "concepto": "x"})
        assert r.status_code == 404


def test_don_pepe_sembrado(env):
    with TestClient(create_app()) as c:
        assert c.get("/negocios/don-pepe").status_code == 200


def test_cobro_sin_bank_account_y_persiste(env):
    fake = FakePey()
    get_store().set_secret("tacos-el-guero", fake.webhook_secret)
    with TestClient(create_app()) as c:
        nid = alta(c).json()["id"]
        caja.set_pey_factory(lambda comercio: fake)
        d = c.post(f"/api/caja/{nid}/cobros", json={"monto": 50, "concepto": "Tacos"}).json()
        assert all(getattr(call[1], "bankAccountId", None) is None for call in fake.calls)
    caja.reset()  # simula reinicio: la memoria se pierde, el disco no
    with TestClient(create_app()) as c2:
        assert c2.get(f"/api/caja/{nid}/cobros/{d['saleId']}").status_code == 200
        assert caja.find_by_idc(d["idc"]).sale_id == d["saleId"]


def test_rules_rechaza_comercio_no_registrado_y_acepta_alta(monkeypatch, tmp_path):
    monkeypatch.setenv("AURA_DB_PATH", str(tmp_path / "aura.db"))
    from datetime import datetime
    from app.payments import negocios, rules
    from app.schemas import Regla
    import app.routers.negocios  # noqa: F401  registra el lookup
    rules.reset()
    rules.set_registro_lookup(negocios.existe)
    try:
        ahora = datetime(2026, 1, 1, 12, 0)
        assert not rules.check(Regla(vinculo="v"), 10, "fantasma", ahora, 0).permitido
        assert rules.check(Regla(vinculo="v"), 10, "don-pepe", ahora, 0).permitido
        n = negocios.alta("Tacos Lupe", "5512345678")
        assert rules.check(Regla(vinculo="v"), 10, n["id"], ahora, 0).permitido
    finally:
        rules.reset()


def test_db_path_en_tests_no_usa_server_data(monkeypatch):
    monkeypatch.delenv("AURA_DB_PATH", raising=False)
    from app.payments import db
    assert db.db_path() != db.DEFAULT_PATH


def test_get_publico_no_expone_celular_ni_clabe(env):
    with TestClient(create_app()) as c:
        nid = alta(c, clabe="012345678901234567").json()["id"]
        assert c.get(f"/negocios/{nid}").json() == {"id": nid, "nombre": "Tacos El Güero"}
