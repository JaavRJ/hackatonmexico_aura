import re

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
    srcs = re.findall(r'<script[^>]*\bsrc="([^"]+)"', html)
    assert srcs and all(s.startswith("/static/") for s in srcs)  # solo scripts del propio servidor
    assert "http://" not in html and "https://" not in html
    assert "innerHTML" not in html


def test_pagar_mensajes_de_estado():
    html = page()
    assert "ya pagó" in html and "no confirmó" in html and "Esperando a" in html


def test_pagar_respaldo_jsqr_y_ios():
    html = page()
    assert "vendor/jsQR.js" in html and "playsinline" in html
    assert "environment" in html and "BarcodeDetector" in html


def test_pagar_vendor_jsqr_servido_con_licencia():
    with TestClient(create_app()) as c:
        js = c.get("/static/pagar/vendor/jsQR.js")
        assert js.status_code == 200 and "jsQR" in js.text
        lic = c.get("/static/pagar/vendor/LICENSE-jsQR")
        assert lic.status_code == 200 and "Apache License" in lic.text and "Version 2.0" in lic.text
        assert "1.4.0" in c.get("/static/pagar/vendor/README.txt").text


def test_pagar_instalable_manifest_y_meta_apple():
    import json
    html = page()
    assert 'rel="manifest"' in html and "apple-mobile-web-app-capable" in html
    assert 'rel="apple-touch-icon"' in html
    with TestClient(create_app()) as c:
        r = c.get("/static/pagar/manifest.webmanifest")
        assert r.status_code == 200
        m = json.loads(r.text)
        assert m["display"] == "standalone" and m["start_url"] and m["name"]
        assert m["icons"] and c.get("/static/pagar/" + m["icons"][0]["src"]).status_code == 200


def test_pagar_iconos_png_servidos_como_image_png():
    import struct
    with TestClient(create_app()) as c:
        for nombre, lado in (("apple-touch-icon.png", 180), ("icon-192.png", 192), ("icon-512.png", 512)):
            r = c.get("/static/pagar/" + nombre)
            assert r.status_code == 200, nombre
            assert r.headers["content-type"].startswith("image/png"), nombre
            assert r.content[:8] == b"\x89PNG\r\n\x1a\n", nombre
            w, h = struct.unpack(">II", r.content[16:24])
            assert (w, h) == (lado, lado), nombre


def test_pagar_manifest_lista_iconos_png_192_y_512():
    import json
    with TestClient(create_app()) as c:
        m = json.loads(c.get("/static/pagar/manifest.webmanifest").text)
    pngs = {i["src"]: i["sizes"] for i in m["icons"] if i["type"] == "image/png"}
    assert pngs.get("icon-192.png") == "192x192"
    assert pngs.get("icon-512.png") == "512x512"


def test_pagar_apple_touch_icon_es_png():
    html = page()
    assert 'rel="apple-touch-icon" href="apple-touch-icon.png"' in html
