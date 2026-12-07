from datetime import datetime, timedelta, timezone

import pytest

from app.payments import (
    InvalidTransition, PagoStore, can_transition, mark_pagado, mark_por_conciliar, mark_vencido, transition,
)
from app.payments.reconcile import expirar_vencidos, reconcile
from app.pey import FakePey
from app.schemas.models import EstadoPago as E
from app.schemas.models import Pago
from app.schemas.pey import PushCreateRequest


def mk(id="p1", monto=100.0, estado=E.SOLICITADO, **kw) -> Pago:
    return Pago(id=id, quienPide="a", quienPaga="b", monto=monto, estado=estado, **kw)


def test_flujo_feliz():
    p = mk()
    transition(p, E.ENVIADO_AL_RESPALDO)
    mark_pagado(p, "tx1")
    assert p.estado == E.PAGADO and p.transaction_id == "tx1" and p.actualizado


@pytest.mark.parametrize("desde,hacia", [
    (E.PAGADO, E.VENCIDO), (E.PAGADO, E.SOLICITADO), (E.VENCIDO, E.PAGADO),
    (E.RECHAZADO_POR_REGLA, E.PAGADO), (E.ENVIADO_AL_RESPALDO, E.SOLICITADO), (E.SOLICITADO, E.SOLICITADO),
])
def test_transiciones_invalidas(desde, hacia):
    p = mk(estado=desde)
    assert not can_transition(desde, hacia)
    with pytest.raises(InvalidTransition):
        transition(p, hacia)
    assert p.estado == desde


def test_tardio_va_a_por_conciliar():
    p = mark_vencido(mk())
    mark_por_conciliar(p, "pago tardío", "tx9")
    assert p.estado == E.POR_CONCILIAR and p.motivo == "pago tardío"


def test_timeout_vence_solo_lo_no_pagado():
    s, now = PagoStore(), datetime.now(timezone.utc)
    s.add(mk("a", expira=now - timedelta(seconds=120)))
    s.add(mk("b", expira=now - timedelta(seconds=10)))  # dentro del margen
    s.add(mk("c", expira=now - timedelta(seconds=999), estado=E.PAGADO))
    assert expirar_vencidos(s, now, margen_s=60) == ["a"]
    assert s.get("a").estado == E.VENCIDO and s.get("b").estado == E.SOLICITADO and s.get("c").estado == E.PAGADO


def _push(fake, s, monto=50.0):
    r = fake.create_push(PushCreateRequest(amount=monto, phoneNumber="5512345678"))
    s.add(mk("p1", monto=monto, transaction_id=r.transactionId))
    return r.transactionId


def test_reconcile_pagado_y_pendiente():
    fake, s = FakePey(), PagoStore()
    tx = _push(fake, s)
    assert reconcile(s, fake) == {}
    fake.pay_push(tx)
    assert reconcile(s, fake) == {"p1": "PAGADO"}
    assert s.get("p1").estado == E.PAGADO


def test_reconcile_vencido_pagado_es_tardio():
    fake, s = FakePey(), PagoStore()
    tx = _push(fake, s)
    mark_vencido(s.get("p1"))
    fake.pay_push(tx)
    assert reconcile(s, fake) == {"p1": "POR_CONCILIAR"}


def test_reconcile_monto_distinto():
    fake, s = FakePey(), PagoStore()
    tx = _push(fake, s, 50)
    fake.pay_push(tx)
    fake.transactions[tx].amount = 49
    assert reconcile(s, fake) == {"p1": "POR_CONCILIAR"}
