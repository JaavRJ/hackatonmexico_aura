"""POST /webhooks/pey/{comercio_id}: verifica firma Standard Webhooks, deduplica y mueve el Pago."""
from fastapi import APIRouter, HTTPException, Request
from standardwebhooks.webhooks import Webhook, WebhookVerificationError

from app.config import get_settings
from app.payments.state import (
    InvalidTransition, PagoStore, get_store, mark_pagado, mark_por_conciliar,
)
from app.schemas.models import EstadoPago as E
from app.schemas.pey import CodiPnPaymentReceived, CodiQrPaymentReceived, PaymentLinkStatusUpdated, parse_webhook

router = APIRouter()


def _secret(store: PagoStore, comercio_id: str) -> str:
    return store.secrets.get(comercio_id) or get_settings().PEY_WEBHOOK_SECRET


def aplicar_evento(store: PagoStore, ev) -> bool:
    """Aplica un evento ya verificado. Devuelve True si el Pago cambió de estado."""
    if isinstance(ev, PaymentLinkStatusUpdated):
        if ev.status.upper() != "PAID" or not ev.transactions:
            return False
        tx = ev.transactions[0]
        pago = store.find(payment_link_id=ev.paymentLinkId, pago_id=ev.clientReferenceId, transaction_id=tx.transactionId)
        tx_id, amount = tx.transactionId, sum(t.amount for t in ev.transactions)
    else:
        assert isinstance(ev, (CodiQrPaymentReceived, CodiPnPaymentReceived))
        tx_id, amount = ev.transactionId, ev.amount
        pago = store.find(transaction_id=tx_id, codi_id=getattr(ev, "codiQrId", None))
    if pago is None:
        return False
    with store.lock:
        try:
            if pago.estado == E.VENCIDO:
                mark_por_conciliar(pago, "pago tardío", tx_id)
            elif abs(amount - pago.monto) > 0.001:
                mark_por_conciliar(pago, "monto distinto", tx_id)
            else:
                mark_pagado(pago, tx_id)
        except InvalidTransition:
            return False  # ya pagado/rechazado: no se mueve
    return True


@router.post("/webhooks/pey/{comercio_id}")
async def pey_webhook(comercio_id: str, request: Request) -> dict:
    store = get_store()
    raw = await request.body()
    secret = _secret(store, comercio_id)
    if not secret:
        raise HTTPException(401, "firma inválida")
    try:
        payload = Webhook(secret).verify(raw, dict(request.headers))
    except (WebhookVerificationError, ValueError):
        raise HTTPException(401, "firma inválida")
    webhook_id = request.headers.get("webhook-id", "")
    try:
        ev = parse_webhook(payload)
    except ValueError:
        raise HTTPException(422, "evento desconocido")
    tx_ids = ([t.transactionId for t in ev.transactions] if isinstance(ev, PaymentLinkStatusUpdated)
              else [ev.transactionId])
    with store.lock:
        if webhook_id in store.webhook_ids or (
                tx_ids and all(t in store.transaction_ids for t in tx_ids)
                and not isinstance(ev, PaymentLinkStatusUpdated)):
            return {"ok": True, "duplicado": True}
        store.webhook_ids.add(webhook_id)
        if not isinstance(ev, PaymentLinkStatusUpdated):
            store.transaction_ids.update(tx_ids)
    aplicar_evento(store, ev)
    return {"ok": True, "duplicado": False}
