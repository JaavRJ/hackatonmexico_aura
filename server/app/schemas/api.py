"""Requests y responses de la API de AURA Respaldo. JSON en camelCase (ver docs/contract/api.md)."""
from datetime import datetime
from enum import Enum
from typing import Literal, Optional

from pydantic import BaseModel, ConfigDict, Field, model_validator
from pydantic.alias_generators import to_camel

from app.schemas.models import EstadoCobro, EstadoPago, EstadoVinculo, Regla
from app.schemas.pey import PHONE_PATTERN

__all__ = [
    "ApiModel", "Contacto", "CircleInviteRequest", "CircleInviteResponse", "RespaldoItem",
    "CircleListResponse", "CajaCobroRequest", "CajaCobroResponse", "CajaCobroEstado",
    "ResultadoScan", "ScanRequest", "ScanResponse", "PagoEstadoResponse", "ReglaRequest",
    "ReglaResponse", "EvaluacionRegla", "TipoCharge", "ChargeRequest", "ChargeResponse",
    "VerifyRequest", "VerifyResponse", "WebhookAck",
]


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)


class Contacto(ApiModel):
    nombre: str = Field(min_length=1)
    celular: str = Field(pattern=PHONE_PATTERN)


# --- Círculo (PAY-006) ---
class CircleInviteRequest(ApiModel):
    usuario: str
    respaldo: Contacto


class CircleInviteResponse(ApiModel):
    vinculo_id: str
    estado: EstadoVinculo
    pago_id: str  # el push de $0.01
    expira: datetime


class RespaldoItem(ApiModel):
    vinculo_id: str
    nombre: str
    celular: str
    estado: EstadoVinculo


class CircleListResponse(ApiModel):
    usuario: str
    respaldos: list[RespaldoItem]


# --- Caja (PAY-007) ---
class CajaCobroRequest(ApiModel):
    monto: float = Field(gt=0, le=1_000_000)
    concepto: str = Field("", max_length=40)


class CajaCobroResponse(ApiModel):
    sale_id: str
    idc: str
    qr_string: str
    expira: datetime


class CajaCobroEstado(ApiModel):
    sale_id: str
    estado: EstadoCobro
    monto: float
    respaldo: Optional[str] = None  # nombre, cuando estado = DELEGADO o PAGADO


# --- Pago delegado (PAY-008) ---
class ResultadoScan(str, Enum):
    ENVIADO = "enviado"
    NECESITA_PERMISO = "necesita_permiso"
    DESCONOCIDO = "desconocido"


class ScanRequest(ApiModel):
    usuario: str
    qr_string: str
    con_permiso: bool = False  # reintento tras "¿le pido permiso?"
    pagador: Literal["yo", "respaldo"] = "respaldo"  # quién paga; por defecto el respaldo (clientes actuales)
    celular: Optional[str] = Field(None, pattern=PHONE_PATTERN)  # celular propio del usuario; obligatorio con pagador=yo

    @model_validator(mode="after")
    def _yo_requiere_celular(self) -> "ScanRequest":
        if self.pagador == "yo" and not self.celular:
            raise ValueError("con pagador 'yo' hace falta el celular del usuario")
        return self


class ScanResponse(ApiModel):
    conocido: bool
    resultado: ResultadoScan
    pago_id: Optional[str] = None
    monto: Optional[float] = None
    comercio: Optional[str] = None
    respaldo: Optional[str] = None  # nombre de quien paga
    motivo: Optional[str] = None  # por qué necesita permiso


class PagoEstadoResponse(ApiModel):
    pago_id: str
    estado: EstadoPago
    monto: float
    comercio: Optional[str] = None
    respaldo: Optional[str] = None
    transaction_id: Optional[str] = None
    actualizado: Optional[datetime] = None


# --- Reglas (PAY-009) ---
class ReglaRequest(ApiModel):
    limite_diario: Optional[float] = Field(None, ge=0)
    maximo_por_pago: Optional[float] = Field(None, ge=0)
    comercios_permitidos: list[str] = Field(default_factory=list)
    hora_inicio: Optional[str] = Field(None, pattern=r"^\d{2}:\d{2}$")
    hora_fin: Optional[str] = Field(None, pattern=r"^\d{2}:\d{2}$")


class ReglaResponse(Regla):
    pass


class EvaluacionRegla(ApiModel):
    permitido: bool
    motivo: Optional[str] = None


# --- Cobrar (PAY-012) ---
class TipoCharge(str, Enum):
    PUSH = "push"
    QR = "qr"
    LINK = "link"


class ChargeRequest(ApiModel):
    usuario: str
    tipo: TipoCharge
    monto: float = Field(gt=0, le=1_000_000)
    a: Optional[Contacto] = None  # requerido para push


class ChargeResponse(ApiModel):
    cobro_id: str
    tipo: TipoCharge
    estado: EstadoCobro
    qr_string: Optional[str] = None
    url: Optional[str] = None
    pago_id: Optional[str] = None


# --- Verificar (PAY-013) ---
class VerifyRequest(ApiModel):
    usuario: str
    contacto: str  # Persona.id de un contacto ya verificado del círculo


class VerifyResponse(ApiModel):
    pago_id: str
    estado: EstadoPago
    contacto: str
    expira: datetime


class WebhookAck(ApiModel):
    ok: Literal[True] = True
    duplicado: bool = False
