"""Timeout → VENCIDO y reconcile contra GET /transaction/{id}."""
from datetime import datetime, timedelta, timezone
from typing import Optional

from app.payments.state import PagoStore, mark_pagado, mark_por_conciliar, mark_vencido
from app.pey.base import PeyClient
from app.schemas.models import EstadoPago as E

MARGEN_SEGUNDOS = 60
_ABIERTOS = (E.SOLICITADO, E.ENVIADO_AL_RESPALDO)


def expirar_vencidos(store: PagoStore, now: Optional[datetime] = None, margen_s: int = MARGEN_SEGUNDOS) -> list[str]:
    """Pasa a VENCIDO lo abierto cuya `expira` + margen ya pasó. Devuelve los ids movidos."""
    now = now or datetime.now(timezone.utc)
    movidos = []
    with store.lock:
        for p in store.pagos.values():
            if p.estado in _ABIERTOS and p.expira and now > p.expira + timedelta(seconds=margen_s):
                mark_vencido(p)
                movidos.append(p.id)
    return movidos


def _paid(status: Optional[str]) -> bool:
    return (status or "").upper() == "PAID"


def reconcile(store: PagoStore, client: PeyClient) -> dict[str, str]:
    """Consulta GET /transaction/{id} de los pagos abiertos, vencidos o por conciliar.
    PAID y monto igual → PAGADO (o POR_CONCILIAR si ya estaba vencido); monto distinto → POR_CONCILIAR.
    Devuelve {pago_id: estado_nuevo} solo de los que cambiaron."""
    cambios: dict[str, str] = {}
    with store.lock:
        candidatos = [p for p in store.pagos.values()
                      if p.transaction_id and p.estado in (*_ABIERTOS, E.VENCIDO, E.POR_CONCILIAR)]
    for p in candidatos:
        tx = client.get_transaction(p.transaction_id)
        if not _paid(tx.status):
            continue
        with store.lock:
            antes = p.estado
            if tx.amount is not None and abs(tx.amount - p.monto) > 0.001:
                if antes != E.POR_CONCILIAR:
                    mark_por_conciliar(p, "monto distinto")
            elif antes in _ABIERTOS or antes == E.POR_CONCILIAR:
                mark_pagado(p)
            elif antes == E.VENCIDO:
                mark_por_conciliar(p, "pago tardío")
            if p.estado != antes:
                cambios[p.id] = p.estado.value
    return cambios
