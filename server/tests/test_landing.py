from fastapi.testclient import TestClient

from app.main import create_app


def test_raiz_lleva_a_la_landing():
    with TestClient(create_app()) as client:
        r = client.get("/", follow_redirects=False)
        assert r.status_code == 307
        assert r.headers["location"] == "/static/landing/"
        pagina = client.get("/static/landing/")
        assert pagina.status_code == 200
        assert "México ya paga en digital" in pagina.text
