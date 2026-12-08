from fastapi.testclient import TestClient

from app.main import create_app


def page():
    with TestClient(create_app()) as c:
        r = c.get("/static/pagar/")
        assert r.status_code == 200
        return r.text


def test_pagar_se_sirve():
    html = page()
    assert 'lang="es"' in html and "Pagar" in html


def test_pagar_llama_a_scan_y_estado():
    html = page()
    assert "/api/pay/scan" in html
    assert 'fetch("/api/pay/" +' in html
    assert "qrString" in html and "usuario" in html
    assert "2000" in html  # polling cada 2 s


def test_pagar_camara_y_alternativa_manual():
    html = page()
    assert "getUserMedia" in html and "BarcodeDetector" in html
    assert 'id="codigo"' in html  # sin cámara: escribir el código


def test_pagar_sin_scripts_externos_ni_innerhtml():
    html = page()
    assert "<script src=" not in html and "http://" not in html and "https://" not in html
    assert "innerHTML" not in html


def test_pagar_mensajes_de_estado():
    html = page()
    assert "ya pagó" in html and "no confirmó" in html and "Esperando a" in html
