"""PAY-049: QA visual del rediseño (capturas en los 4 niveles).

Levanta la app real (uvicorn) con datos de demo y FakePey, la recorre con un navegador Chromium ya instalado
(Edge o Chrome) por su protocolo de depuración (CDP, sin Playwright) con movimiento reducido, guarda las capturas
en `.uak-shots/PAY-049/` y revisa en cada una: sin scroll horizontal, sin texto menor de 20 px, sin emojis y
QR de al menos 280 px sin recorte. Navegador distinto: variable `AURA_BROWSER`.
"""
import base64
import itertools
import json
import os
import shutil
import socket
import subprocess
import tempfile
import threading
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import quote
from urllib.request import urlopen

import uvicorn
from websockets.sync.client import connect

from app.main import create_app
from app.payments import caja, circle, delegate, get_store, rules
from app.payments.state import mark_pagado
from app.pey import FakePey
from app.schemas import Pago, Regla

SHOTS = Path(__file__).resolve().parents[3] / ".uak-shots" / "PAY-049"
NIVELES = ("estandar", "grande", "contraste", "simple")
TEMAS = (("claro", "light"), ("oscuro", "dark"))
TAMANOS = ((390, 844), (1280, 720))
USUARIO = "Doña Lupe"
COMERCIO = "don-pepe"

# Los sondeos de las pantallas (cada 2 s) se aceleran para que el recorrido no tarde minutos.
RAPIDO = "const si = window.setInterval; window.setInterval = (f, ms, ...a) => si(f, ms >= 1000 ? 150 : ms, ...a);"

REVISAR = r"""(() => {
  const W = innerWidth, malos = [];
  const tw = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let n = tw.nextNode(); n; n = tw.nextNode()) {
    const t = n.textContent.trim(), e = n.parentElement;
    if (!t || e.closest(".sr,script,style,dialog") || !e.checkVisibility()) continue;
    const px = parseFloat(getComputedStyle(e).fontSize);
    if (px < 19.9) malos.push(`texto de ${px}px: ${t.slice(0, 30)}`);
  }
  for (const i of document.querySelectorAll("input")) {
    if (i.checkVisibility() && parseFloat(getComputedStyle(i).fontSize) < 19.9) malos.push("campo con letra menor de 20px");
  }
  const sw = document.documentElement.scrollWidth;
  if (sw > W) malos.push(`scroll horizontal: ${sw} > ${W}`);
  const emojis = document.body.innerText.match(/\p{Extended_Pictographic}/gu);
  if (emojis) malos.push("emojis: " + emojis.join(""));
  const qr = document.getElementById("qr");
  if (qr && qr.checkVisibility()) {
    const r = qr.getBoundingClientRect();
    if (qr.clientWidth < 280 || r.left < 0 || r.right > W) malos.push(`QR de ${qr.clientWidth}px en ${r.left}..${r.right}`);
  }
  return malos;
})()"""


def _puerto_libre() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def _navegador() -> str:
    candidatos = [os.environ.get("AURA_BROWSER")]
    for base in (os.environ.get("ProgramFiles(x86)"), os.environ.get("ProgramFiles")):
        if base:
            candidatos += [rf"{base}\Microsoft\Edge\Application\msedge.exe", rf"{base}\Google\Chrome\Application\chrome.exe"]
    candidatos += [shutil.which(n) for n in ("google-chrome", "chromium", "chromium-browser", "microsoft-edge")]
    encontrado = next((c for c in candidatos if c and Path(c).is_file()), None)
    assert encontrado, "no hay Edge ni Chrome instalado (define AURA_BROWSER)"
    return encontrado


class Pestana:
    """Una pestaña de Chromium manejada por CDP."""

    def __init__(self, ws_url: str):
        self.ws = connect(ws_url, max_size=None)
        self.ids = itertools.count(1)

    def cdp(self, metodo: str, **params) -> dict:
        i = next(self.ids)
        self.ws.send(json.dumps({"id": i, "method": metodo, "params": params}))
        while True:
            m = json.loads(self.ws.recv(timeout=20))
            if m.get("id") == i:
                assert "error" not in m, f"{metodo}: {m['error']}"
                return m["result"]

    def js(self, expr: str):
        r = self.cdp("Runtime.evaluate", expression=expr, returnByValue=True, awaitPromise=True)
        assert "exceptionDetails" not in r, f"{expr[:60]}: {r['exceptionDetails']['text']}"
        return r["result"].get("value")

    def esperar(self, expr: str, segundos: float = 10):
        fin = time.time() + segundos
        while time.time() < fin:
            if self.js(f"document.readyState === 'complete' && !!({expr})"):
                return
            time.sleep(0.05)
        raise AssertionError(f"la pantalla no llegó a: {expr}")

    def ir(self, url: str, listo: str):
        self.js("window.__vieja = true") if self.js("!!document.body") else None
        self.cdp("Page.navigate", url=url)
        self.esperar(f"!window.__vieja && ({listo})")


def _sembrar(fake: FakePey) -> str:
    """Círculo verificado (por el flujo real) y regla de demo. Devuelve el id del vínculo (token del panel)."""
    get_store().__init__()
    for m in (caja, circle, rules, delegate):
        m.reset()
    caja.set_pey_factory(lambda comercio: fake)
    circle.set_pey(fake)
    vinculo, pago = circle.invitar(USUARIO, "Laura", "5512345678")
    mark_pagado(pago, "demo-alta")
    circle.refrescar()
    rules.set_regla(Regla(vinculo=vinculo.id, limiteDiario=500, maximoPorPago=200))
    return vinculo.id


def _historial(vinculo: str):
    """Deja siempre el mismo gasto de hoy ($85 de $500), para que las capturas no cambien de una vuelta a otra."""
    rules._pagos.clear()
    pago = Pago(id="demo-1", quienPide=USUARIO, quienPaga="5512345678", monto=85,
                concepto="Tiendita de Don Pepe", transactionId="DEMO-000085")
    rules.record_paid(vinculo, pago, COMERCIO)


def _pagar_delegado(sale_id: str, transaccion: str):
    with get_store().lock:
        mark_pagado(get_store().get(caja._delegadas[sale_id][1]), transaccion)


def _recorrer(p: Pestana, base: str, vinculo: str, nivel: str, foto):
    q = f"nivel={nivel}"
    _historial(vinculo)

    # pagar: inicio, esperando al respaldo y pagado
    p.ir(f"{base}/static/pagar/?usuario={quote(USUARIO)}&{q}", "!document.getElementById('medidor').hidden")
    foto("pagar-inicio")
    cobro = caja.crear_cobro(COMERCIO, 85, "Tortillas")
    p.js(f"enviar({json.dumps(cobro.qr_string)}, false)")
    p.esperar("!document.getElementById('espera').hidden")
    foto("pagar-espera")
    _pagar_delegado(cobro.sale_id, "DEMO-000170")
    p.esperar("!document.getElementById('pagado').hidden && document.getElementById('pagadoMonto').textContent.includes('quedan')")
    foto("pagar-pagado")
    _historial(vinculo)

    # tienda: catálogo y QR
    p.ir(f"{base}/static/tienda/?{q}", "document.querySelector('#lista li button')")
    p.js("document.querySelectorAll('#lista li button')[0].click(); document.querySelectorAll('#lista li button')[4].click()")
    foto("tienda-catalogo")
    p.js("document.getElementById('pagar').click()")
    p.esperar("!document.getElementById('pago').hidden")
    foto("tienda-qr")

    # panel del respaldo
    p.ir(f"{base}/static/panel/?t={vinculo}&{q}", "document.querySelector('#lista section')")
    foto("panel-lista")

    # caja: formulario, cobrar con QR, esperando, pagado y vencido
    p.ir(f"{base}/static/caja/?comercio={COMERCIO}&{q}", "document.querySelector('header.marca')")
    foto("caja-form")
    _cobrar(p)
    foto("caja-cobrar")
    sale = p.js("saleId")
    r = delegate.scan(USUARIO, caja.get_cobro(sale).qr_string)
    assert r.pago_id, f"el escaneo de demo no salió: {r.motivo}"
    p.esperar("!document.getElementById('espera').hidden")
    foto("caja-esperando")
    _pagar_delegado(sale, "DEMO-000255")
    p.esperar("!document.getElementById('pagado').hidden")
    foto("caja-pagado")
    p.js("document.getElementById('otra').click()")
    _cobrar(p)
    caja.get_cobro(p.js("saleId")).expira = datetime.now(timezone.utc) - timedelta(seconds=1)
    p.esperar("!document.getElementById('fallo').hidden")
    foto("caja-vencido")

    # negocio: formulario y QR
    p.ir(f"{base}/static/negocio/?{q}", "!document.getElementById('caja').hidden")
    foto("negocio-form")
    _cobrar(p)
    foto("negocio-cobrar")


def _cobrar(p: Pestana):
    p.js("document.getElementById('monto').value = '85'; document.getElementById('concepto').value = 'Tortillas';"
         "document.getElementById('form').requestSubmit()")
    p.esperar("!document.getElementById('cobro').hidden && !document.getElementById('cobrar').hidden")


def capturar() -> tuple[list[str], list[str]]:
    """(nombres de las capturas, violaciones de las reglas de web/DESIGN.md)."""
    navegador = _navegador()
    SHOTS.mkdir(parents=True, exist_ok=True)
    nombres: list[str] = []
    violaciones: list[str] = []
    puerto = int(os.environ.get("UAK_PORT") or _puerto_libre())
    base = f"http://127.0.0.1:{puerto}"
    fake = FakePey()
    proc = servidor = hilo = None
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
        previa = os.environ.get("AURA_DB_PATH")
        os.environ["AURA_DB_PATH"] = str(Path(tmp) / "aura.db")
        try:
            vinculo = _sembrar(fake)
            servidor = uvicorn.Server(uvicorn.Config(create_app(), host="127.0.0.1", port=puerto, log_level="warning"))
            hilo = threading.Thread(target=servidor.run, daemon=True)
            hilo.start()
            fin = time.time() + 15
            while not servidor.started:
                assert hilo.is_alive() and time.time() < fin, f"el servidor no arrancó en el puerto {puerto}"
                time.sleep(0.05)

            perfil = Path(tmp) / "perfil"
            proc = subprocess.Popen(
                [navegador, "--headless=new", "--remote-debugging-port=0", f"--user-data-dir={perfil}",
                 "--no-first-run", "--no-default-browser-check", "--disable-extensions", "about:blank"]
                + ([] if os.name == "nt" else ["--no-sandbox"]),
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            activo = perfil / "DevToolsActivePort"
            fin = time.time() + 20
            while not (activo.is_file() and activo.read_text().strip()):
                assert time.time() < fin, "el navegador no abrió el puerto de depuración"
                time.sleep(0.1)
            cdp_port = activo.read_text().split()[0]
            with urlopen(f"http://127.0.0.1:{cdp_port}/json/list", timeout=10) as resp:
                pagina = next(t for t in json.load(resp) if t["type"] == "page")
            p = Pestana(pagina["webSocketDebuggerUrl"])

            p.cdp("Page.enable")
            p.cdp("Network.enable")
            p.cdp("Network.setBypassServiceWorker", bypass=True)
            p.cdp("Emulation.setScrollbarsHidden", hidden=True)
            negocio = {"id": COMERCIO, "token": "demo-token-don-pepe", "nombre": "Abarrotes Don Pepe"}
            p.cdp("Page.addScriptToEvaluateOnNewDocument",
                  source=f"{RAPIDO} localStorage.setItem('aura_negocio', {json.dumps(json.dumps(negocio))});")

            for ancho, alto in TAMANOS:
                p.cdp("Emulation.setDeviceMetricsOverride", width=ancho, height=alto, deviceScaleFactor=1, mobile=False)
                for tema, esquema in TEMAS:
                    p.cdp("Emulation.setEmulatedMedia", features=[
                        {"name": "prefers-color-scheme", "value": esquema},
                        {"name": "prefers-reduced-motion", "value": "reduce"}])
                    for nivel in NIVELES:
                        def foto(estado, ancho=ancho, tema=tema, nivel=nivel):
                            nombre = f"{estado}-{nivel}-{tema}-{ancho}"
                            p.js("document.fonts.ready.then(() => true)")
                            violaciones.extend(f"{nombre}: {m}" for m in p.js(REVISAR))
                            tam = p.cdp("Page.getLayoutMetrics")["cssContentSize"]
                            png = p.cdp("Page.captureScreenshot", captureBeyondViewport=True, clip={
                                "x": 0, "y": 0, "width": ancho, "height": tam["height"], "scale": 1})["data"]
                            (SHOTS / f"{nombre}.png").write_bytes(base64.b64decode(png))
                            if nombre == f"caja-cobrar-estandar-claro-{ancho}":
                                (SHOTS / f"{ancho}.png").write_bytes(base64.b64decode(png))
                            nombres.append(nombre)

                        _recorrer(p, base, vinculo, nivel, foto)
        finally:
            if proc:
                proc.terminate()
                proc.wait(timeout=10)
            if servidor:
                servidor.should_exit = True
                hilo.join(timeout=10)
            caja.set_pey_factory(None)
            circle.set_pey(None)
            get_store().__init__()
            for m in (caja, circle, rules, delegate):
                m.reset()
            if previa is None:
                os.environ.pop("AURA_DB_PATH", None)
            else:
                os.environ["AURA_DB_PATH"] = previa
    return nombres, violaciones


def test_capturas_cinco_pantallas_cuatro_niveles():
    nombres, violaciones = capturar()
    pantallas = {n.split("-")[0] for n in nombres}
    assert pantallas == {"pagar", "tienda", "panel", "caja", "negocio"}
    # 13 capturas por vuelta x 4 niveles x claro/oscuro x 390/1280 px
    assert len(nombres) == 13 * len(NIVELES) * len(TEMAS) * len(TAMANOS)
    assert violaciones == [], "\n".join(violaciones)
