"""Cobrar (PAY-012): push directo, QR o link de pago. Cada cobro es un Pago del PagoStore (id = cobroId = pagoId).

Los webhooks de PAY-005 lo marcan PAGADO: push por `transaction_id`, QR por `codi_id` (IDC) y link por
`payment_link_id` / `clientReferenceId` (= id del Pago). El estado del cobro se deriva del Pago.
"""
import secrets
import uuid
from datetime import datetime, timedelta, timezone
from typing import Callable, Optional

from app.payments.state import get_store
from app.pey.base import PeyClient
from app.schemas.api import ChargeRequest, ChargeResponse, TipoCharge
from app.schemas.models import EstadoCobro, Pago
from app.schemas.models import EstadoPago as E
from app.schemas.pey import MIN_EXPIRATION, PaymentLinkCreateRequest, PushCreateRequest, QrCreateRequest

__all__ = ["cobrar", "estado", "set_pey_factory", "ChargeError"]

LINK_TTL = 24 * 3600
_factory: Optional[Callable[[str], PeyClient]] = None
_cache: dict[str, PeyClient] = {}
_tipos: dict[str, ChargeResponse] = {}  # cobroId -> respuesta de creación (qrString/url/tipo)


class ChargeError(ValueError):
    pass


def set_pey_factory(factory: Optional[Callable[[str], PeyClient]]) -> None:
    """Pruebas/demo: `factory(usuario) -> PeyClient`. None restaura HttpPey (credencial del equipo)."""
    global _factory
    _factory = factory
    _cache.clear()
    _tipos.clear()


def pey_for(usuario: str) -> PeyClient:
    if _factory:
        return _factory(usuario)
    if usuario not in _cache:
        from app.pey.client import HttpPey
        _cache[usuario] = HttpPey()
    return _cache[usuario]


def cobrar(req: ChargeRequest) -> ChargeResponse:
    if req.tipo == TipoCharge.PUSH and req.a is None:
        raise ChargeError("el push requiere a {nombre, celular}")
    pey = pey_for(req.usuario)
    pago_id = f"ch_{uuid.uuid4().hex[:12]}"
    now = datetime.now(timezone.utc)
    concepto = f"Cobro {req.usuario}"[:40]
    store = get_store()
    pago = Pago(id=pago_id, quienPide=req.usuario, quienPaga=req.a.celular if req.a else "", cobro=pago_id,
                monto=req.monto, concepto=concepto, creado=now, actualizado=now)
    qr_string = url = None
    if req.tipo == TipoCharge.PUSH:
        r = pey.create_push(PushCreateRequest(
            amount=req.monto, phoneNumber=req.a.celular, concept=concepto, expiration=MIN_EXPIRATION,
            numRef=str(secrets.randbelow(9_999_999) + 1), metadata={"tipo": "cobro", "pagoId": pago_id}))
        pago.codi_id, pago.transaction_id = r.codiId, r.transactionId
        pago.expira = now + timedelta(seconds=MIN_EXPIRATION)
    elif req.tipo == TipoCharge.QR:
        r = pey.create_qr(QrCreateRequest(
            amount=req.monto, concept=concepto, expiration=MIN_EXPIRATION,
            numRef=str(secrets.randbelow(9_999_999) + 1), metadata={"pagoId": pago_id}))
        pago.codi_id, qr_string = r.id, r.qrString
        pago.expira = now + timedelta(seconds=MIN_EXPIRATION)
    else:
        r = pey.create_payment_link(PaymentLinkCreateRequest(amount=req.monto, clientReferenceId=pago_id))
        url = r.url
        pago.expira = now + timedelta(seconds=LINK_TTL)
        with store.lock:
            store.link_ids[r.id] = pago_id
    store.add(pago)
    resp = ChargeResponse(cobroId=pago_id, tipo=req.tipo, estado=EstadoCobro.ABIERTO,
                          qrString=qr_string, url=url, pagoId=pago_id)
    _tipos[pago_id] = resp
    return resp


def estado(cobro_id: str, now: Optional[datetime] = None) -> Optional[ChargeResponse]:
    base = _tipos.get(cobro_id)
    pago = get_store().get(cobro_id)
    if base is None or pago is None:
        return None
    now = now or datetime.now(timezone.utc)
    if pago.estado == E.PAGADO:
        est = EstadoCobro.PAGADO
    elif pago.estado == E.POR_CONCILIAR:
        est = EstadoCobro.POR_CONCILIAR
    elif pago.estado == E.VENCIDO or (pago.expira and now > pago.expira):
        est = EstadoCobro.VENCIDO
    else:
        est = EstadoCobro.ABIERTO
    return base.model_copy(update={"estado": est})
