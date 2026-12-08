import json
import struct

from fastapi.testclient import TestClient

from app.main import create_app


def get(path):
    with TestClient(create_app()) as c:
        r = c.get("/static/negocio/" + path)
        assert r.status_code == 200, path
        return r


def test_index_instalable_y_movil():
    html = get("").text
    assert 'lang="es"' in html and "AURA Negocio" in html
    assert 'rel="manifest" href="manifest.webmanifest"' in html
    assert 'rel="apple-touch-icon"' in html
    assert 'name="apple-mobile-web-app-capable"' in html
    assert "width=device-width" in html
    assert 'serviceWorker' in html and "sw.js" in html


def test_alta_y_token_en_dispositivo():
    html = get("").text
    assert 'fetch("/negocios"' in html and "localStorage" in html
    assert 'id="nombre"' in html and 'id="celular"' in html


def test_caja_por_negocio_y_pagado_en_vivo():
    html = get("").text
    assert "/api/caja/${encodeURIComponent(negocio.id)}/cobros" in html
    assert "X-Caja-Token" in html and "negocio.token" in html
    assert "qrMatrix" in html and "¡Pagado!" in html and "2000" in html
    assert 'src="qr.js"' in html
    assert "qrMatrix" in get("qr.js").text


def test_manifest_valido():
    r = get("manifest.webmanifest")
    m = json.loads(r.text)
    assert m["display"] == "standalone" and m["start_url"].startswith("/static/negocio/")
    assert m["name"] and m["short_name"] and m["theme_color"] and m["background_color"]
    sizes = {i["sizes"] for i in m["icons"]}
    assert {"192x192", "512x512"} <= sizes
    for i in m["icons"]:
        assert i["type"] == "image/png"
        png = get(i["src"]).content
        w, h = struct.unpack(">II", png[16:24])
        assert png[:8] == b"\x89PNG\r\n\x1a\n" and f"{w}x{h}" == i["sizes"]


def test_service_worker_y_apple_icon():
    sw = get("sw.js").text
    assert "addEventListener" in sw and "fetch" in sw and "/api/" in sw
    assert get("apple-touch-icon.png").content[:4] == b"\x89PNG"
