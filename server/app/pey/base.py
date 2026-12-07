"""Interfaz del cliente de pey. `HttpPey` (PAY-005) y `FakePey` la implementan."""
from abc import ABC, abstractmethod

from app.schemas.pey import (
    PaymentLinkCreateRequest,
    PaymentLinkCreateResponse,
    PushCreateRequest,
    PushCreateResponse,
    QrCreateRequest,
    QrCreateResponse,
    TransactionResponse,
)


class PeyError(Exception):
    """Error de la API de pey: `{"error": {"message", "type", "requestId"}}`."""

    def __init__(self, status: int, type_: str, message: str = "", request_id: str | None = None):
        super().__init__(f"{status} {type_}: {message}")
        self.status, self.type, self.message, self.request_id = status, type_, message, request_id


class PeyClient(ABC):
    @abstractmethod
    def create_qr(self, req: QrCreateRequest) -> QrCreateResponse:
        """POST /codi/qr → 201."""

    @abstractmethod
    def create_push(self, req: PushCreateRequest) -> PushCreateResponse:
        """POST /codi/pn → 200."""

    @abstractmethod
    def create_payment_link(self, req: PaymentLinkCreateRequest) -> PaymentLinkCreateResponse:
        """POST /payment-link/create. Esquema UNVERIFIED (PAY-003)."""

    @abstractmethod
    def get_transaction(self, transaction_id: str) -> TransactionResponse:
        """GET /transaction/{id}. Esquema UNVERIFIED (PAY-003)."""
