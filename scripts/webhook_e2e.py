#!/usr/bin/env python3
"""PAY-031 · prueba de punta a punta del webhook de pey contra el backend desplegado.

  python scripts/webhook_e2e.py --base https://aura-backend.onrender.com
      Despierta el deploy (/health). No crea cobros.
  python scripts/webhook_e2e.py --base URL --celular 55XXXXXXXX --live
      Crea un push CoDi real de $0.01 con POST /api/charge y espera a que GET /api/charge/{id}
      diga PAGADO. Solo el webhook firmado de pey lo marca PAGADO, asi que PAGADO = webhook OK.

No usa ni imprime claves; el celular se muestra enmascarado.
"""
from __future__ import annotations

import argparse
import sys
import time
from typing import Callable, Optional

import httpx

FINALES = {"PAGADO", "VENCIDO", "POR_CONCILIAR"}


def mask(cel: str) -> str:
    return "******" + cel[-4:] if len(cel) >= 4 else "****"


def despertar(client: httpx.Client, intentos: int = 6, espera: float = 10.0,
              dormir: Callable[[float], None] = time.sleep, log=print) -> bool:
    """Render free duerme: el primer request puede tardar ~60 s."""
    for i in range(1, intentos + 1):
        try:
            r = client.get("/health", timeout=70)
            if r.status_code == 200:
                log(f"OK   health {r.status_code} (intento {i})")
                return True
            log(f"...  health {r.status_code} (intento {i})")
        except httpx.HTTPError as e:
            log(f"...  health sin respuesta (intento {i}): {type(e).__name__}")
        if i < intentos:
            dormir(espera)
    log("FAIL el backend no responde: revisa que el servicio exista en Render y este desplegado")
    return False


def crear_push(client: httpx.Client, celular: str, monto: float, log=print) -> Optional[str]:
    body = {"usuario": "e2e", "tipo": "push", "monto": monto, "a": {"nombre": "Prueba", "celular": celular}}
    r = client.post("/api/charge", json=body, timeout=30)
    if r.status_code != 200:
        log(f"FAIL POST /api/charge {r.status_code}: {r.text[:200]}")
        if "CoDi" in r.text or r.status_code >= 500:
            log("     revisa PEY_API_KEY en Render y que la clave tenga una cuenta CoDi activa")
        return None
    cobro = r.json().get("cobroId")
    log(f"OK   push de ${monto} creado a {mask(celular)} · cobro {cobro} · aceptalo en tu app bancaria")
    return cobro


def esperar_pagado(client: httpx.Client, cobro: str, timeout: float = 420, cada: float = 5,
                   reloj: Callable[[], float] = time.monotonic, dormir: Callable[[float], None] = time.sleep,
                   log=print) -> str:
    t0 = reloj()
    ultimo = ""
    while True:
        estado = client.get(f"/api/charge/{cobro}", timeout=30).json().get("estado", "?")
        if estado != ultimo:
            log(f"...  estado {estado} a los {reloj() - t0:.0f}s")
            ultimo = estado
        if estado in FINALES:
            break
        if reloj() - t0 > timeout:
            estado = "TIMEOUT"
            break
        dormir(cada)
    if estado == "PAGADO":
        log(f"OK   PAGADO por webhook a los {reloj() - t0:.0f}s")
    else:
        log(f"FAIL termino en {estado}. Si ya pagaste: portal.pey.mx > Desarrollador > engrane de la API key >"
            " Webhook Logs. Revisa que la URL sea <base>/webhooks/pey/aura y que PEY_WEBHOOK_SECRET en Render"
            " sea el secreto de ese webhook (401 = secreto distinto).")
    return estado


def main(argv: Optional[list[str]] = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base", required=True, help="URL publica del backend, sin / final")
    ap.add_argument("--celular", help="10 digitos del celular con CoDi que va a pagar")
    ap.add_argument("--monto", type=float, default=0.01)
    ap.add_argument("--live", action="store_true", help="crear el cobro real (sin esto no se cobra nada)")
    ap.add_argument("--timeout", type=float, default=420)
    a = ap.parse_args(argv)
    with httpx.Client(base_url=a.base.rstrip("/")) as client:
        if not despertar(client):
            return 1
        if not a.live:
            print("dry-run: no se creo ningun cobro. Agrega --celular N --live para la prueba real.")
            return 0
        if not (a.celular and a.celular.isdigit() and len(a.celular) == 10):
            print("FAIL --celular debe tener 10 digitos")
            return 2
        cobro = crear_push(client, a.celular, a.monto)
        if cobro is None:
            return 1
        return 0 if esperar_pagado(client, cobro, timeout=a.timeout) == "PAGADO" else 1


if __name__ == "__main__":
    sys.exit(main())
