#!/usr/bin/env python3
"""PAY-003 · sonda de la API real de pey. La corre un HUMANO con su propia clave.

Uso (desde la raiz del repo):
  python scripts/pey_probe.py push 5512345678            # dry-run: solo muestra lo que mandaria
  python scripts/pey_probe.py push 5512345678 --live     # manda $0.01 de verdad y consulta hasta PAID
  python scripts/pey_probe.py qr --live                  # crea un QR de $0.01 y lo dibuja en terminal
  python scripts/pey_probe.py link --live                # crea un link de pago de $0.01 (esquema UNVERIFIED)
  python scripts/pey_probe.py tx <transactionId> --live  # consulta GET /transaction/{id}

Sin --live no hay ninguna llamada de red. La clave sale de PEY_API_KEY (entorno o server/.env);
nunca se imprime ni se guarda. Las formas observadas se escriben en scripts/pey_probe_out.json
(git-ignored) con la clave y los telefonos redactados, para pegarlas de vuelta.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "scripts" / "pey_probe_out.json"
AMOUNT = 0.01
SENSITIVE_KEYS = {"authorization", "apikey", "api_key", "token", "secret", "phonenumber", "qrimage",
                  "clabe", "trackingkey"}  # datos de la cuenta del pagador
log: list[dict] = []


def load_env() -> dict:
    """Entorno + server/.env (parser minimo). Solo se usan PEY_API_KEY y PEY_BASE_URL."""
    env = dict(os.environ)
    f = ROOT / "server" / ".env"
    if f.is_file():
        for line in f.read_text(encoding="utf-8").splitlines():
            m = re.match(r"\s*([A-Z_][A-Z0-9_]*)\s*=\s*(.*)\s*$", line)
            if m and m.group(1) not in env:
                env[m.group(1)] = m.group(2).strip().strip("'\"")
    return env


def redact(v, key=""):
    if isinstance(v, dict):
        return {k: redact(x, k) for k, x in v.items()}
    if isinstance(v, list):
        return [redact(x, key) for x in v]
    if key.lower() in SENSITIVE_KEYS and isinstance(v, str):
        return f"<redacted len={len(v)}>"
    return v


def shape(v):
    """Tipos de cada campo (para comparar contra las fixtures sin exponer valores)."""
    if isinstance(v, dict):
        return {k: shape(x) for k, x in v.items()}
    if isinstance(v, list):
        return [shape(v[0])] if v else []
    return type(v).__name__


class Probe:
    def __init__(self, base: str, key: str, live: bool):
        self.base, self.key, self.live = base.rstrip("/"), key, live
        self.http = httpx.Client(base_url=self.base, timeout=20.0)

    def call(self, method: str, path: str, body: dict | None = None) -> httpx.Response | None:
        entry = {"t": datetime.now(timezone.utc).isoformat(), "method": method, "path": path,
                 "request_body": redact(body) if body else None, "live": self.live}
        log.append(entry)
        print(f"-> {method} {self.base}{path}  body={json.dumps(entry['request_body'], ensure_ascii=False)}")
        if not self.live:
            entry["skipped"] = "dry-run (sin --live)"
            print("   [dry-run] no se envio nada")
            return None
        t0 = time.monotonic()
        try:
            r = self.http.request(method, path, json=body, headers={"Authorization": f"Bearer {self.key}"})
        except httpx.HTTPError as e:
            entry["network_error"] = type(e).__name__
            print(f"   ERROR de red: {type(e).__name__}")
            return None
        entry["elapsed_s"] = round(time.monotonic() - t0, 3)
        entry["status"] = r.status_code
        entry["response_headers"] = {k: v for k, v in r.headers.items()
                                     if k.lower() in ("content-type", "x-request-id", "retry-after")}
        try:
            data = r.json()
            entry["response_body"] = redact(data)
            entry["response_shape"] = shape(data)
        except ValueError:
            entry["response_text"] = r.text[:300]
        print(f"   <- {r.status_code} en {entry['elapsed_s']}s  {json.dumps(entry.get('response_body', entry.get('response_text')), ensure_ascii=False)[:400]}")
        return r


def poll(p: Probe, tx_id: str, timeout: int, every: int = 5) -> None:
    start = time.monotonic()
    while time.monotonic() - start < timeout:
        r = p.call("GET", f"/transaction/{tx_id}")
        if r is None:
            return
        status = (r.json() if r.headers.get("content-type", "").startswith("application/json") else {}).get("status")
        log[-1]["seconds_since_start"] = round(time.monotonic() - start, 1)
        if r.status_code == 404:
            print("   (404: el id de un push pendiente quiza no se consulta; anotalo)")
        if status and str(status).upper() == "PAID":
            print(f"   PAID a los {round(time.monotonic() - start)}s")
            return
        time.sleep(every)
    print(f"   timeout de {timeout}s sin PAID")


def cmd_push(p: Probe, a) -> None:
    if not re.fullmatch(r"[0-9]{10}", a.celular):
        sys.exit("celular: 10 digitos")
    body = {"amount": AMOUNT, "phoneNumber": a.celular, "concept": a.concept, "expiration": 360,
            "metadata": {"probe": "pay-003"}}
    if not a.sin_numref:
        body["numRef"] = "0"
    r = p.call("POST", "/codi/pn", body)
    if r is not None and r.status_code < 300:
        tx = r.json().get("transactionId")
        if tx:
            print("Acepta el cobro en tu app bancaria; consultando estado...")
            poll(p, tx, a.timeout)


def cmd_qr(p: Probe, a) -> None:
    body = {"amount": AMOUNT, "concept": a.concept, "expiration": 360, "generateImage": False,
            "metadata": {"probe": "pay-003"}}
    if not a.sin_numref:
        body["numRef"] = "0"
    r = p.call("POST", "/codi/qr", body)
    if r is not None and r.status_code < 300:
        qs = r.json().get("qrString", "")
        log[-1]["qrString_parses_as_json"] = qs.strip().startswith("{")
        try:
            import qrcode  # opcional
            q = qrcode.QRCode(border=1)
            q.add_data(qs)
            q.print_ascii(invert=True)
        except ImportError:
            print("(pip install qrcode para verlo en terminal) qrString:", qs)


def cmd_link(p: Probe, a) -> None:
    # UNVERIFIED: esquema supuesto desde server/app/schemas/pey.py
    p.call("POST", "/payment-link/create", {"amount": AMOUNT, "clientReferenceId": "probe-pay-003"})
    print("Abre la url del link y anota que metodos ofrece el checkout (CoDi QR, tarjeta...).")


def cmd_tx(p: Probe, a) -> None:
    p.call("GET", f"/transaction/{a.id}")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--live", action="store_true", help="hacer llamadas reales (puede mover $0.01)")
    sub = ap.add_subparsers(dest="cmd", required=True)
    for name, fn in (("push", cmd_push), ("qr", cmd_qr), ("link", cmd_link), ("tx", cmd_tx)):
        sp = sub.add_parser(name)
        sp.add_argument("--live", action="store_true", default=argparse.SUPPRESS)
        sp.set_defaults(fn=fn)
        if name == "push":
            sp.add_argument("celular")
            sp.add_argument("--timeout", type=int, default=300)
        if name in ("push", "qr"):
            sp.add_argument("--concept", default="AURA prueba")
            sp.add_argument("--sin-numref", action="store_true", help="omite numRef para ver si es obligatorio")
        if name == "tx":
            sp.add_argument("id")
    a = ap.parse_args()
    env = load_env()
    key = env.get("PEY_API_KEY", "")
    live = bool(getattr(a, "live", False))
    if live and not key:
        sys.exit("falta PEY_API_KEY (entorno o server/.env)")
    p = Probe(env.get("PEY_BASE_URL", "https://api.pey.mx"), key, live)
    print(f"modo: {'LIVE' if live else 'dry-run'}  base: {p.base}  clave: {'presente' if key else 'ausente'}")
    try:
        a.fn(p, a)
    finally:
        OUT.write_text(json.dumps({"generated": datetime.now(timezone.utc).isoformat(), "live": live,
                                   "calls": log}, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"\nFormas observadas (sin secretos) en {OUT.relative_to(ROOT)}: pega su contenido de vuelta.")


if __name__ == "__main__":
    main()
