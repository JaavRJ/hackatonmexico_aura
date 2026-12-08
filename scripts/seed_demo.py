#!/usr/bin/env python3
"""Datos de la demo de AURA Respaldo (PAY-018): familia, tiendita y reglas, solo con endpoints publicos.

Crea: Roberto y Sofi con Laura como respaldo (push de $0.01 -> VERIFICADO), reglas de cada vinculo y
muestra las URLs de la demo (panel de Laura, caja y tienda de Don Pepe). Solo libreria estandar.

  # contra un servidor con pey real (Laura debe aprobar el push de $0.01 en su banco):
  python scripts/seed_demo.py https://<host> --laura-celular 55XXXXXXXX --wait 120

  # contra un servidor que YA usa FakePey: simula el webhook firmado (usa PEY_WEBHOOK_SECRET del entorno):
  python scripts/seed_demo.py http://localhost:8000 --fake

  # sin red ni pey: levanta el backend local con FakePey en este mismo proceso, siembra y lo deja corriendo.
  # Los pushes que genere la demo se "aprueban" solos a los pocos segundos (Laura simulada):
  python scripts/seed_demo.py --serve-fake

El servidor NO elige FakePey por variable de entorno: circle/caja/charge usan HttpPey salvo que alguien inyecte
FakePey (`circle.set_pey`, `caja.set_pey_factory`, `charge.set_pey_factory`). `--serve-fake` hace esa inyeccion
sin tocar el codigo del servidor. Idempotente: el servidor no duplica un vinculo PENDIENTE/VERIFICADO.
Estado en memoria: si el servidor se reinicia, hay que volver a correr el script.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import json
import os
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LAURA = {"nombre": "Laura", "celular": "5555550123"}  # ficticio; con pey real usar --laura-celular
JUAN = {"nombre": "Juan", "celular": "5555550177"}  # ficticio; nunca aprueba la verificacion (es la escena)
COMERCIO = "don-pepe"
# usuario -> regla del vinculo con Laura. Reglas del concepto: Laura fija "Sofi: hasta $100/dia".
FAMILIA = {
    "roberto": {"limiteDiario": 500.0, "maximoPorPago": 200.0, "comerciosPermitidos": [],
                "horaInicio": None, "horaFin": None},
    "sofi": {"limiteDiario": 100.0, "maximoPorPago": 60.0, "comerciosPermitidos": [COMERCIO],
             "horaInicio": None, "horaFin": None},
}


class SeedError(RuntimeError):
    pass


def call(base: str, method: str, path: str, body: dict | None = None, raw: bytes | None = None,
         headers: dict | None = None, timeout: float = 20) -> dict:
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    h = {"Content-Type": "application/json", **(headers or {})}
    req = urllib.request.Request(base + path, data=data, method=method, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        raise SeedError(f"{method} {path} -> HTTP {e.code}: {e.read().decode(errors='replace')[:200]}")
    except urllib.error.URLError as e:
        raise SeedError(f"{method} {path}: no hay conexion con {base} ({e.reason}). Revisa la URL o /health.")


def sign_webhook(secret: str, payload: dict) -> tuple[bytes, dict]:
    """Standard Webhooks (HMAC-SHA256) como lo manda pey. El secreto no se imprime nunca."""
    key = base64.b64decode(secret.removeprefix("whsec_"))
    body = json.dumps(payload).encode()
    msg_id, ts = f"msg_seed_{uuid.uuid4().hex[:16]}", str(int(time.time()))
    sig = base64.b64encode(hmac.new(key, f"{msg_id}.{ts}.".encode() + body, hashlib.sha256).digest()).decode()
    return body, {"webhook-id": msg_id, "webhook-timestamp": ts, "webhook-signature": f"v1,{sig}"}


def simular_pago_push(base: str, secret: str, pago_id: str, comercio: str = "seed") -> None:
    """Dice al servidor, con un webhook firmado, que el push de `pago_id` se pago (como haria pey)."""
    pago = call(base, "GET", f"/api/pay/{pago_id}")
    if not pago.get("transactionId"):
        raise SeedError(f"el pago {pago_id} no tiene transactionId; no es un push")
    payload = {"type": "codi.pn.payment_received", "amount": pago["monto"], "apiKeyId": "seed-demo",
               "concept": "Alta AURA", "datePaid": int(time.time()), "metadata": {},
               "numRef": "0", "transactionId": pago["transactionId"]}
    body, headers = sign_webhook(secret, payload)
    call(base, "POST", f"/webhooks/pey/{comercio}", raw=body, headers=headers)


def seed(base: str, laura: dict, juan: dict, app_usuario: str, fake_secret: str | None, wait: float) -> dict:
    health = call(base, "GET", "/health")
    if not health.get("ok"):
        raise SeedError(f"/health no esta ok: {health}")
    usuarios = list(FAMILIA)
    reglas = dict(FAMILIA)
    if app_usuario and app_usuario not in usuarios:
        # El APK trae el usuario fijo (PaymentsModule.USUARIO): el celular de la demo actua como ese usuario.
        usuarios.append(app_usuario)
        reglas[app_usuario] = FAMILIA["sofi"]
    invites = {u: call(base, "POST", "/api/circle/invite", {"usuario": u, "respaldo": laura}) for u in usuarios}
    # Juan: contacto verificado de Roberto para la escena "Abue, soy Juan" (POST /api/verify exige un contacto del circulo).
    invites["roberto/juan"] = call(base, "POST", "/api/circle/invite", {"usuario": "roberto", "respaldo": juan})
    if fake_secret:
        for u, inv in invites.items():
            if inv["estado"] == "PENDIENTE":
                simular_pago_push(base, fake_secret, inv["pagoId"])
    deadline = time.time() + wait
    while True:
        vinc = {u: next(r for r in call(base, "GET", f"/api/circle/{u.split('/')[0]}")["respaldos"]
                        if r["vinculoId"] == invites[u]["vinculoId"]) for u in invites}
        pendientes = [u for u, v in vinc.items() if v["estado"] != "VERIFICADO"]
        if not pendientes or time.time() >= deadline:
            break
        time.sleep(2)
    for u, v in vinc.items():  # reglas solo de vinculos verificados (la regla es del vinculo)
        if v["estado"] == "VERIFICADO":
            call(base, "PUT", f"/api/rules/{v['vinculoId']}", reglas.get(u, reglas["roberto"]))
    productos = call(base, "GET", "/api/tienda/productos")
    reglas["roberto/juan"] = reglas["roberto"]
    return {"vinculos": vinc, "reglas": reglas, "pendientes": pendientes, "productos": productos["productos"]}


def resumen(base: str, r: dict, laura: dict, juan: dict) -> None:
    print(f"\n=== AURA Respaldo · datos de demo en {base} ===")
    print(f"Respaldo: {laura['nombre']} ({laura['celular']}) · Juan, contacto de Roberto ({juan['celular']})")
    for u, v in r["vinculos"].items():
        reg = r["reglas"][u]
        print(f"- {u:<13} -> {v['nombre']}: {v['estado']:<10} vinculo={v['vinculoId']}"
              f" | limite/dia={reg['limiteDiario']} max/pago={reg['maximoPorPago']}"
              f" comercios={reg['comerciosPermitidos'] or 'todos'}")
    print("\nPanel de Laura (un enlace por vinculo; el token es el vinculoId):")
    for u, v in r["vinculos"].items():
        if v["estado"] == "VERIFICADO":
            print(f"  {u:<13} {base}/static/panel/?t={v['vinculoId']}")
    print(f"Caja de Don Pepe : {base}/static/caja/?comercio={COMERCIO}")
    print(f"Tienda de Don Pepe: {base}/static/tienda/  ({len(r['productos'])} productos)")
    if r["pendientes"]:
        print(f"\nPENDIENTES (sin verificar): {', '.join(r['pendientes'])}. Con pey real: Laura debe aprobar el push de"
              " $0.01 en su banco y se vuelve a correr el script. Sin pey: usa --fake o --serve-fake (ver docs/demo/seed.md).")


def serve_fake(port: int, auto_pay: float, secret: str) -> tuple[str, object, object]:
    """Backend local en este proceso con FakePey inyectado (sin editar el servidor). Devuelve (base, uvicorn.Server, FakePey)."""
    sys.path.insert(0, str(ROOT / "server"))
    os.environ["PEY_WEBHOOK_SECRET"] = secret  # antes de importar app.config (lru_cache)
    os.environ.setdefault("DATABASE_URL", f"sqlite:///{(Path(tempfile.gettempdir()) / 'aura-demo.db').as_posix()}")
    import uvicorn
    from app.main import app
    from app.payments import caja, charge, circle
    from app.pey.fake import FakePey

    fake = FakePey(webhook_secret=secret)
    circle.set_pey(fake)
    caja.set_pey_factory(lambda _c: fake)
    charge.set_pey_factory(lambda _u: fake)
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=port, log_level="warning"))
    threading.Thread(target=server.run, daemon=True).start()
    for _ in range(100):
        if server.started:
            break
        time.sleep(0.1)
    else:
        raise SeedError("el servidor local no arranco")
    port = server.servers[0].sockets[0].getsockname()[1]
    base = f"http://127.0.0.1:{port}"
    if auto_pay > 0:
        threading.Thread(target=_auto_pay, args=(base, fake, auto_pay), daemon=True).start()
    return base, server, fake


def _auto_pay(base: str, fake, delay: float) -> None:
    """Laura simulada: aprueba cada push (salvo "Verificar AURA ...", que nadie confirma) a los `delay` segundos (envia el webhook firmado por FakePey)."""
    visto: dict[str, float] = {}
    while True:
        for tx_id, tx in list(fake.pushes.items()):
            if tx.status != "PENDING" or (tx.concept or "").startswith("Verificar"):
                continue  # las verificaciones ("Abue, soy Juan") no se aprueban: es la escena
            t0 = visto.setdefault(tx_id, time.time())
            if time.time() - t0 >= delay:
                wh = fake.pay_push(tx_id)
                try:
                    call(base, "POST", "/webhooks/pey/local", raw=wh.body.encode(), headers=wh.headers)
                except SeedError as e:
                    print(f"[laura simulada] webhook fallo: {e}", file=sys.stderr)
        time.sleep(1)


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("base_url", nargs="?", default="http://localhost:8000")
    ap.add_argument("--fake", action="store_true",
                    help="simula el webhook firmado del push de alta (servidor con FakePey; secreto en PEY_WEBHOOK_SECRET)")
    ap.add_argument("--serve-fake", action="store_true",
                    help="levanta el backend local con FakePey, siembra y lo deja corriendo (Ctrl+C para salir)")
    ap.add_argument("--port", type=int, default=8000, help="puerto de --serve-fake (0 = libre)")
    ap.add_argument("--auto-pay", type=float, default=4.0, help="segundos para que Laura simulada apruebe (0 = nunca)")
    ap.add_argument("--no-block", action="store_true", help="con --serve-fake: sembrar, imprimir y salir")
    ap.add_argument("--laura-celular", default=os.environ.get("DEMO_LAURA_CELULAR", LAURA["celular"]),
                    help="celular de 10 digitos de Laura (con pey real, el de una persona que aprobara el push)")
    ap.add_argument("--juan-celular", default=os.environ.get("DEMO_JUAN_CELULAR", JUAN["celular"]),
                    help="celular de 10 digitos de Juan (contacto del circulo de Roberto para la escena de verificacion)")
    ap.add_argument("--app-usuario", default="laura",
                    help="usuario fijo del APK (PaymentsModule.USUARIO); tambien se le da a Laura de respaldo ('' = no)")
    ap.add_argument("--wait", type=float, default=0, help="segundos esperando que los vinculos queden VERIFICADOS")
    a = ap.parse_args()
    laura = {**LAURA, "celular": a.laura_celular}
    juan = {**JUAN, "celular": a.juan_celular}
    if not all(len(c) == 10 and c.isdigit() for c in (laura["celular"], juan["celular"])):
        print("--laura-celular y --juan-celular deben tener 10 digitos", file=sys.stderr)
        return 2
    base, server, secret = a.base_url.rstrip("/"), None, None
    try:
        if a.serve_fake:
            from_env = os.environ.get("PEY_WEBHOOK_SECRET", "")
            if not from_env:
                sys.path.insert(0, str(ROOT / "server"))
                from app.pey.fake import TEST_WEBHOOK_SECRET as from_env
            base, server, _fake = serve_fake(a.port, a.auto_pay, from_env)
            secret = from_env
            a.fake = True
        elif a.fake:
            secret = os.environ.get("PEY_WEBHOOK_SECRET", "")
            if not secret:
                print("--fake necesita PEY_WEBHOOK_SECRET en el entorno (el mismo del servidor).", file=sys.stderr)
                return 2
        r = seed(base, laura, juan, a.app_usuario, secret if a.fake else None, a.wait)
        resumen(base, r, laura, juan)
    except SeedError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 1
    if server is not None and not a.no_block:
        print(f"\nBackend local con FakePey en {base} (Laura simulada aprueba cada push a los {a.auto_pay:g} s). Ctrl+C para salir.")
        try:
            while True:
                time.sleep(3600)
        except KeyboardInterrupt:
            pass
    if server is not None:
        server.should_exit = True
    return 1 if r["pendientes"] else 0


if __name__ == "__main__":
    sys.exit(main())
