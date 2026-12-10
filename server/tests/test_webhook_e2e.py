"""PAY-031: el script de punta a punta del webhook, con el backend simulado por httpx.MockTransport."""
import importlib.util
from pathlib import Path

import httpx

_spec = importlib.util.spec_from_file_location(
    "webhook_e2e", Path(__file__).resolve().parents[2] / "scripts" / "webhook_e2e.py")
e2e = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(e2e)


def _client(handler):
    return httpx.Client(base_url="https://x.test", transport=httpx.MockTransport(handler))


def _quiet(*_a, **_k):
    pass


def test_despertar_reintenta_hasta_200():
    calls = {"n": 0}

    def h(req):
        calls["n"] += 1
        return httpx.Response(503 if calls["n"] < 3 else 200, json={"ok": True})

    assert e2e.despertar(_client(h), dormir=_quiet, log=_quiet) is True
    assert calls["n"] == 3


def test_despertar_falla_si_nunca_responde():
    assert e2e.despertar(_client(lambda r: httpx.Response(502)), intentos=2, dormir=_quiet, log=_quiet) is False


def test_crear_push_manda_contrato_y_no_imprime_celular():
    seen, out = {}, []

    def h(req):
        seen["body"] = req.read()
        return httpx.Response(200, json={"cobroId": "ch_1", "tipo": "push", "estado": "ABIERTO"})

    assert e2e.crear_push(_client(h), "5512345678", 0.01, log=out.append) == "ch_1"
    assert b'"tipo":"push"' in seen["body"].replace(b" ", b"")
    assert all("5512345678" not in line for line in out)


def test_crear_push_error_da_pista():
    out = []
    h = lambda r: httpx.Response(502, text='{"detail":"API key does not have CoDi enabled"}')
    assert e2e.crear_push(_client(h), "5512345678", 0.01, log=out.append) is None
    assert any("PEY_API_KEY" in line for line in out)


def test_esperar_pagado_cuando_llega_el_webhook():
    estados = iter(["ABIERTO", "ABIERTO", "PAGADO"])
    t = iter(range(0, 100, 5))
    h = lambda r: httpx.Response(200, json={"estado": next(estados)})
    assert e2e.esperar_pagado(_client(h), "ch_1", reloj=lambda: next(t), dormir=_quiet, log=_quiet) == "PAGADO"


def test_esperar_pagado_timeout_explica_webhook_logs():
    out = []
    t = iter(range(0, 10_000, 100))
    h = lambda r: httpx.Response(200, json={"estado": "ABIERTO"})
    assert e2e.esperar_pagado(_client(h), "ch_1", timeout=300, reloj=lambda: next(t), dormir=_quiet,
                              log=out.append) == "TIMEOUT"
    assert any("Webhook Logs" in line for line in out)


def test_main_dry_run_no_crea_cobro():
    import sys
    calls = []

    def h(req):
        calls.append(req.url.path)
        return httpx.Response(200, json={"ok": True})

    orig = e2e.httpx.Client
    mock = orig(base_url="https://x.test", transport=httpx.MockTransport(h))
    e2e.httpx.Client = lambda base_url: mock
    try:
        assert e2e.main(["--base", "https://x.test"]) == 0
    finally:
        e2e.httpx.Client = orig
    assert calls == ["/health"]
