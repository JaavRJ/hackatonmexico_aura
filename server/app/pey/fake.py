"""FakePey: simula pey en memoria y emite webhooks firmados (Standard Webhooks) para pruebas y demo sin red."""
import base64
import itertools
import json
import time
from dataclasses import dataclass, field
from datetime import datetime, timezone

from standardwebhooks.webhooks import Webhook

from app.pey.base import PeyClient
from app.schemas.pey import (
    PaymentLinkCreateRequest,
    PaymentLinkCreateResponse,
    PushCreateRequest,
    PushCreateResponse,
    QrCreateRequest,
    QrCreateResponse,
    TransactionResponse,
)

TEST_WEBHOOK_SECRET = "whsec_" + base64.b64encode(b"aura-fakepey-test-secret-32bytes").decode()


@dataclass
class SignedWebhook:
    body: str
    headers: dict[str, str]  # webhook-id, webhook-timestamp, webhook-signature (Standard Webhooks)
    payload: dict


@dataclass
class _Tx:
    kind: str  # qr | pn | link
    amount: float
    concept: str | None
    num_ref: str
    metadata: dict[str, str]
    status: str = "PENDING"
    extra: dict = field(default_factory=dict)


class FakePey(PeyClient):
    def __init__(self, webhook_secret: str = TEST_WEBHOOK_SECRET, api_key_id: str = "fake-api-key"):
        self.webhook_secret = webhook_secret
        self.api_key_id = api_key_id
        self.calls: list[tuple[str, object]] = []
        self.qrs: dict[str, _Tx] = {}
        self.pushes: dict[str, _Tx] = {}
        self.links: dict[str, _Tx] = {}
        self.transactions: dict[str, _Tx] = {}
        self._seq = itertools.count(1)

    def _ulid(self) -> str:
        return f"01FAKE{next(self._seq):020d}"

    # --- PeyClient ---
    def create_qr(self, req: QrCreateRequest) -> QrCreateResponse:
        self.calls.append(("create_qr", req))
        idc = f"FK{next(self._seq):08d}"
        self.qrs[idc] = _Tx("qr", req.amount, req.concept, req.numRef, dict(req.metadata))
        qr_string = json.dumps({"TYP": 1, "v": "01", "ic": 0, "IDC": idc}, separators=(",", ":"))
        return QrCreateResponse(id=idc, qrString=qr_string)

    def create_push(self, req: PushCreateRequest) -> PushCreateResponse:
        self.calls.append(("create_push", req))
        tx_id = self._ulid()
        tx = _Tx("pn", req.amount, req.concept, req.numRef, dict(req.metadata), extra={"phone": req.phoneNumber})
        self.pushes[tx_id] = self.transactions[tx_id] = tx
        return PushCreateResponse(transactionId=tx_id, codiId=f"{next(self._seq):020d}")

    def create_payment_link(self, req: PaymentLinkCreateRequest) -> PaymentLinkCreateResponse:
        self.calls.append(("create_payment_link", req))
        link_id = self._ulid()
        self.links[link_id] = _Tx("link", req.amount, None, "0", {}, extra={"ref": req.clientReferenceId})
        return PaymentLinkCreateResponse(id=link_id, url=f"https://fake.pey.local/l/{link_id}", status="PENDING")

    def get_transaction(self, transaction_id: str) -> TransactionResponse:
        self.calls.append(("get_transaction", transaction_id))
        tx = self.transactions[transaction_id]
        return TransactionResponse(
            transactionId=transaction_id, status=tx.status, amount=tx.amount, metadata=tx.metadata
        )

    # --- Simular pagos: regresan el webhook firmado que mandaría pey ---
    def pay_push(self, transaction_id: str, amount: float | None = None) -> SignedWebhook:
        tx = self.pushes[transaction_id]
        tx.status = "PAID"
        return self.sign(self._common("codi.pn.payment_received", tx, transaction_id, amount))

    def pay_qr(self, idc: str, amount: float | None = None) -> SignedWebhook:
        qr = self.qrs[idc]
        tx_id = self._ulid()  # cada pago del mismo QR es otra transacción
        self.transactions[tx_id] = _Tx("qr", amount or qr.amount, qr.concept, qr.num_ref, qr.metadata, "PAID")
        payload = self._common("codi.qr.payment_received", qr, tx_id, amount)
        payload["codiQrId"] = idc
        return self.sign(payload)

    def pay_link(self, link_id: str) -> SignedWebhook:
        link = self.links[link_id]
        link.status = "PAID"
        tx_id = self._ulid()
        payload = {
            "apiKeyId": self.api_key_id,
            "type": "payment_link.status_updated",
            "paymentLinkId": link_id,
            "status": "PAID",
            "clientReferenceId": link.extra.get("ref") or "",
            "remainingAmount": 0,
            "transactions": [{
                "transactionId": tx_id,
                "paymentMethod": "CODI",
                "datePaid": int(time.time()),
                "amount": link.amount,
                "amountBreakdown": {"base": link.amount, "tip": 0, "fee": 0},
                "applicationFee": None,
                "metadata": {},
            }],
        }
        return self.sign(payload)

    def _common(self, type_: str, tx: _Tx, tx_id: str, amount: float | None) -> dict:
        return {
            "amount": tx.amount if amount is None else amount,
            "apiKeyId": self.api_key_id,
            "concept": tx.concept or "",
            "datePaid": int(time.time()),
            "metadata": dict(tx.metadata),
            "numRef": tx.num_ref,
            "transactionId": tx_id,
            "type": type_,
        }

    def sign(self, payload: dict, msg_id: str | None = None) -> SignedWebhook:
        msg_id = msg_id or f"msg_{self._ulid()}"
        body = json.dumps(payload)
        now = datetime.now(timezone.utc)
        signature = Webhook(self.webhook_secret).sign(msg_id, now, body)
        headers = {
            "webhook-id": msg_id,
            "webhook-timestamp": str(int(now.timestamp())),
            "webhook-signature": signature,
        }
        return SignedWebhook(body=body, headers=headers, payload=payload)
