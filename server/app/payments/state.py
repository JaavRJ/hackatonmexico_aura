"""Máquina de estados del Pago. Solo un webhook firmado o GET /transaction/{id} mueven a PAGADO."""
from datetime import datetime, timezone
from threading import RLock
from typing import Optional

from app.schemas.models import EstadoPago as E
from app.schemas.models import Pago

__all__ = [
    "TRANSITIONS", "InvalidTransition", "PagoStore", "can_transition", "transition",
    "mark_pagado", "mark_por_conciliar", "mark_vencido",
]

TRANSITIONS: dict[E, frozenset[E]] = {
    E.SOLICITADO: frozenset({E.ENVIADO_AL_RESPALDO, E.PAGADO, E.VENCIDO, E.RECHAZADO_POR_REGLA, E.POR_CONCILIAR}),
    E.ENVIADO_AL_RESPALDO: frozenset({E.PAGADO, E.VENCIDO, E.POR_CONCILIAR}),
    E.VENCIDO: frozenset({E.POR_CONCILIAR}),  # pago tardío: nunca directo a PAGADO
    E.POR_CONCILIAR: frozenset({E.PAGADO}),  # resolución por reconcile
    E.PAGADO: frozenset(),
    E.RECHAZADO_POR_REGLA: frozenset(),
}


class InvalidTransition(Exception):
    def __init__(self, actual: E, nuevo: E):
        super().__init__(f"transición inválida {actual.value} → {nuevo.value}")
        self.actual, self.nuevo = actual, nuevo


def can_transition(actual: E, nuevo: E) -> bool:
    return nuevo in TRANSITIONS[actual]


def _now() -> datetime:
    return datetime.now(timezone.utc)


def transition(pago: Pago, nuevo: E, motivo: Optional[str] = None, now: Optional[datetime] = None) -> Pago:
    if not can_transition(pago.estado, nuevo):
        raise InvalidTransition(pago.estado, nuevo)
    pago.estado = nuevo
    if motivo is not None:
        pago.motivo = motivo
    pago.actualizado = now or _now()
    return pago


def mark_pagado(pago: Pago, transaction_id: Optional[str] = None) -> Pago:
    if transaction_id:
        pago.transaction_id = transaction_id
    return transition(pago, E.PAGADO)


def mark_por_conciliar(pago: Pago, motivo: str, transaction_id: Optional[str] = None) -> Pago:
    if transaction_id:
        pago.transaction_id = transaction_id
    return transition(pago, E.POR_CONCILIAR, motivo)


def mark_vencido(pago: Pago, motivo: str = "timeout") -> Pago:
    return transition(pago, E.VENCIDO, motivo)


class PagoStore:
    """Almacén en memoria (hasta que db.py tenga tablas). Seguro entre hilos."""

    def __init__(self) -> None:
        self.lock = RLock()
        self.pagos: dict[str, Pago] = {}
        self.link_ids: dict[str, str] = {}  # paymentLinkId -> Pago.id
        self.webhook_ids: set[str] = set()
        self.transaction_ids: set[str] = set()
        self.secrets: dict[str, str] = {}  # comercio_id -> secreto whsec_

    def add(self, pago: Pago) -> Pago:
        with self.lock:
            self.pagos[pago.id] = pago
        return pago

    def get(self, pago_id: str) -> Optional[Pago]:
        return self.pagos.get(pago_id)

    def find(self, *, transaction_id: Optional[str] = None, codi_id: Optional[str] = None,
             payment_link_id: Optional[str] = None, pago_id: Optional[str] = None) -> Optional[Pago]:
        with self.lock:
            if payment_link_id and payment_link_id in self.link_ids:
                return self.pagos.get(self.link_ids[payment_link_id])
            if pago_id and pago_id in self.pagos:
                return self.pagos[pago_id]
            for p in self.pagos.values():
                if transaction_id and p.transaction_id == transaction_id:
                    return p
            for p in self.pagos.values():
                if codi_id and p.codi_id == codi_id and p.estado in (
                        E.SOLICITADO, E.ENVIADO_AL_RESPALDO, E.VENCIDO):
                    return p
        return None

    def set_secret(self, comercio_id: str, secret: str) -> None:
        self.secrets[comercio_id] = secret


_store = PagoStore()


def get_store() -> PagoStore:
    return _store
