import asyncio
import json

import httpx
import pytest

from app import asistente
from app.payments import caja, get_store
from app.pey import FakePey


@pytest.fixture
def fake(monkeypatch):
    for k in ("GEMINI_API_KEY", "GROQ_API_KEY", "LLM_PRIMARY_PROVIDER"):
        monkeypatch.delenv(k, raising=False)
    store = get_store()
    store.__init__()
    caja.reset()
    f = FakePey()
    store.set_secret("don-pepe", f.webhook_secret)
    caja.set_pey_factory(lambda comercio: f)
    yield f
    caja.set_pey_factory(None)


def _pedir(texto, http=None):
    return asyncio.run(asistente.pedir(texto, http))


def _llamada(nombre, args):
    tc = {"id": "c1", "type": "function", "function": {"name": nombre, "arguments": json.dumps(args)}}
    return httpx.Response(200, json={"choices": [{"message": {"role": "assistant", "tool_calls": [tc]}}]})


def _cliente_llm(respuestas, vistas):
    def handler(request):
        vistas.append(json.loads(request.content))
        return respuestas.pop(0) if respuestas else httpx.Response(500)

    return httpx.AsyncClient(transport=httpx.MockTransport(handler))


@pytest.mark.parametrize("texto,total,lineas", [
    ("pide un kilo de tortillas a Don Pepe", 0.01, {"tortillas": 1}),
    ("Quiero dos leches y un pan dulce en la tiendita de don pepe", 89.0, {"leche": 2, "pan": 1}),
    ("compra 3 kilos de frijoles, huevo a Don Pepe", 166.0, {"frijol": 3, "huevo": 1}),
    ("pide mis tortillas", 0.01, {"tortillas": 1}),
])
def test_frase_determinista_crea_el_pedido(fake, texto, total, lineas):
    r = _pedir(texto)
    p = r["pedido"]
    assert p["total"] == total
    assert p["negocio"] == "don-pepe"
    assert {i["id"]: i["cantidad"] for i in p["items"]} == lineas
    assert p["saleId"] and p["qrString"]
    assert f"${total:.2f}" in r["respuesta"]


@pytest.mark.parametrize("texto", [
    "pide caviar a Don Pepe",
    "pide tortillas y caviar a Don Pepe",
    "pide pan de muerto a Don Pepe",
    "pide tortillas a la farmacia",
    "pide 50 kilos de tortillas a Don Pepe",
    "medio kilo de tortillas",
    "hola, qué tal",
])
def test_lo_que_no_se_entiende_no_crea_pedido(fake, texto):
    r = _pedir(texto)
    assert r["pedido"] is None
    assert r["respuesta"]


def test_con_clave_el_llm_elige_y_el_total_sale_del_catalogo(fake, monkeypatch):
    monkeypatch.setenv("GROQ_API_KEY", "clave-de-prueba")
    vistas = []
    http = _cliente_llm([
        _llamada("buscar_productos", {"texto": "arroz"}),
        _llamada("crear_pedido", {"negocio": "don-pepe", "items": [{"id": "arroz", "cantidad": 2}]}),
    ], vistas)
    r = _pedir("se me acabó el arroz, consígueme dos", http)
    assert r["pedido"]["total"] == 59.0
    assert len(vistas) == 2  # con el pedido creado ya no vuelve a llamar


def test_si_el_llm_falla_usa_el_camino_determinista(fake, monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "clave-de-prueba")
    r = _pedir("pide un kilo de tortillas a Don Pepe", _cliente_llm([], []))
    assert r["pedido"]["total"] == 0.01


def test_el_llm_hace_cuatro_pasos_como_maximo(fake, monkeypatch):
    monkeypatch.setenv("GROQ_API_KEY", "clave-de-prueba")
    vistas = []
    http = _cliente_llm([_llamada("listar_negocios", {}) for _ in range(9)], vistas)
    r = _pedir("hola", http)
    assert len(vistas) == 4
    assert r["pedido"] is None


def test_endpoint(fake, client):
    r = client.post("/api/asistente/pedido", json={"usuario": "sofi", "texto": "pide tortillas a Don Pepe"})
    assert r.status_code == 200
    assert r.json()["pedido"]["total"] == 0.01
    assert r.json()["pedido"]["qrString"]
