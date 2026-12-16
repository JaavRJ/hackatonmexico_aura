"""Formas de la API de pey (docs.pey.mx, openapi 2026-10-20). Lo marcado UNVERIFIED se confirma en PAY-003."""
import json
from typing import Any, Literal, Optional, Union

from pydantic import AliasChoices, BaseModel, ConfigDict, Field, field_validator

__all__ = [
    "NUM_REF_PATTERN", "PHONE_PATTERN", "MIN_EXPIRATION",
    "QrCreateRequest", "QrCreateResponse", "PushCreateRequest", "PushCreateResponse",
    "PaymentLinkCreateRequest", "PaymentLinkCreateResponse", "TransactionResponse",
    "CodiQrPaymentReceived", "CodiPnPaymentReceived", "PaymentLinkStatusUpdated", "PeyTransaction",
    "WebhookEvent", "parse_webhook", "idc_from_qr_string",
]

NUM_REF_PATTERN = r"^[0-9]{1,7}$"
PHONE_PATTERN = r"^[0-9]{10}$"
MIN_EXPIRATION = 360
Metadata = dict[str, str]  # lo que MANDAMOS a pey
InMetadata = dict[str, Any]  # lo que pey DEVUELVE: números y objetos anidados (externalMetadata), PAY-036


class _Pey(BaseModel):
    model_config = ConfigDict(extra="allow")


class QrCreateRequest(_Pey):
    amount: float = Field(ge=0)
    concept: Optional[str] = Field(None, max_length=40)
    expiration: int = MIN_EXPIRATION  # 0 = sin vencimiento; si no, ≥ 360
    numRef: str = Field("0", pattern=NUM_REF_PATTERN)  # mandarlo siempre
    generateImage: bool = False
    bankAccountId: Optional[str] = None
    metadata: Metadata = Field(default_factory=dict)

    @field_validator("expiration")
    @classmethod
    def _exp(cls, v: int) -> int:
        if v != 0 and v < MIN_EXPIRATION:
            raise ValueError("expiration debe ser 0 o ≥ 360")
        return v


class QrCreateResponse(_Pey):  # HTTP 201
    id: str  # IDC de Banxico
    qrString: str
    qrImage: Optional[str] = None


class PushCreateRequest(_Pey):
    amount: float = Field(gt=0, le=1_000_000)
    phoneNumber: str = Field(pattern=PHONE_PATTERN)
    concept: Optional[str] = None
    expiration: int = Field(MIN_EXPIRATION, ge=MIN_EXPIRATION)
    numRef: str = Field("0", pattern=NUM_REF_PATTERN)
    bankAccountId: Optional[str] = None
    metadata: Metadata = Field(default_factory=dict)


class PushCreateResponse(_Pey):  # HTTP 200
    transactionId: str
    codiId: str


class PaymentLinkCreateRequest(_Pey):  # UNVERIFIED: el esquema no está en la doc legible
    amount: float = Field(gt=0)
    successUrl: Optional[str] = None
    backUrl: Optional[str] = None
    clientReferenceId: Optional[str] = None


class PaymentLinkCreateResponse(_Pey):  # UNVERIFIED
    id: str
    url: str
    status: Optional[str] = None


class TransactionResponse(_Pey):  # GET /transaction/{id}: verificado 2026-12-08 (PAY-003)
    transactionId: str = Field(validation_alias=AliasChoices("transactionId", "id"))
    status: Optional[str] = None  # PENDING / PAID según otros equipos
    amount: Optional[float] = None
    metadata: InMetadata = Field(default_factory=dict)


class PeyTransaction(_Pey):
    transactionId: str
    paymentMethod: Optional[str] = None
    datePaid: Optional[int] = None
    amount: float
    amountBreakdown: Optional[dict] = None
    applicationFee: Optional[float] = None
    metadata: InMetadata = Field(default_factory=dict)


class CodiQrPaymentReceived(_Pey):
    type: Literal["codi.qr.payment_received"]
    amount: float
    apiKeyId: str
    codiQrId: str  # = Cobro.idc
    concept: Optional[str] = None
    datePaid: int
    metadata: InMetadata = Field(default_factory=dict)
    numRef: Optional[str] = None
    transactionId: str
    bankAccountId: Optional[str] = None


class CodiPnPaymentReceived(_Pey):  # sin codiId: conciliar por transactionId
    type: Literal["codi.pn.payment_received"]
    amount: float
    apiKeyId: str
    concept: Optional[str] = None
    datePaid: int
    metadata: InMetadata = Field(default_factory=dict)
    numRef: Optional[str] = None
    transactionId: str
    bankAccountId: Optional[str] = None


class PaymentLinkStatusUpdated(_Pey):
    type: Literal["payment_link.status_updated"]
    apiKeyId: str
    paymentLinkId: str
    status: str  # PROCESSING / PARTIAL / PAID (la doc también dice pending/processing/paid)
    clientReferenceId: Optional[str] = None
    remainingAmount: float = 0
    transactions: list[PeyTransaction] = Field(default_factory=list)


WebhookEvent = Union[CodiQrPaymentReceived, CodiPnPaymentReceived, PaymentLinkStatusUpdated]
_BY_TYPE = {
    "codi.qr.payment_received": CodiQrPaymentReceived,
    "codi.pn.payment_received": CodiPnPaymentReceived,
    "payment_link.status_updated": PaymentLinkStatusUpdated,
}


def parse_webhook(payload: dict) -> WebhookEvent:
    """Valida un webhook de pey (campos en la raíz) según su `type`."""
    model = _BY_TYPE.get(payload.get("type", ""))
    if model is None:
        raise ValueError(f"tipo de webhook desconocido: {payload.get('type')!r}")
    return model.model_validate(payload)


def idc_from_qr_string(qr_string: str) -> Optional[str]:
    """Extrae el IDC de un `qrString` CoDi (`{"TYP":1,...,"IDC":"..."}`). None si no es CoDi."""
    try:
        data = json.loads(qr_string)
    except (TypeError, ValueError):
        return None
    if not isinstance(data, dict):
        return None
    idc = data.get("IDC") or data.get("idc")
    if not idc:
        # El QR real de pey anida el IDC: {"TYP":20,"ic":{"IDC":"..."},...}
        ic = data.get("ic")
        idc = ic.get("IDC") if isinstance(ic, dict) else None
    return idc if isinstance(idc, str) and idc else None
