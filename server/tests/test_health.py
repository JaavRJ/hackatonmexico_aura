from app.config import Settings


def test_health_ok(client):
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json() == {"ok": True}


def test_static_is_served(tmp_path):
    from fastapi.testclient import TestClient

    from app.main import create_app

    (tmp_path / "index.html").write_text("<p>AURA</p>", encoding="utf-8")
    with TestClient(create_app(static_dir=tmp_path)) as client:
        r = client.get("/static/index.html")
        assert r.status_code == 200
        assert "AURA" in r.text


def test_health_router_autodiscovered():
    from fastapi import FastAPI

    from app.main import include_routers

    app = FastAPI()
    assert "health" in include_routers(app)
    from fastapi.testclient import TestClient

    assert TestClient(app).get("/health").json() == {"ok": True}


def test_settings_read_env(monkeypatch):
    monkeypatch.setenv("PEY_API_KEY", "k-test")
    monkeypatch.setenv("PEY_BASE_URL", "https://sandbox.example")
    s = Settings(_env_file=None)
    assert s.PEY_API_KEY == "k-test"
    assert s.PEY_BASE_URL == "https://sandbox.example"
    for name in ("PEY_WEBHOOK_SECRET", "PUBLIC_BASE_URL", "DATABASE_URL"):
        assert hasattr(s, name)
