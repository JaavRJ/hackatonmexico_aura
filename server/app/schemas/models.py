"""Entidades del dominio. La persistencia (tablas) la agregan las tareas que las usan."""
from datetime import datetime, time
from enum import Enum
from typing import Optional

from pydantic import BaseModel, ConfigDict, Field, SecretStr

__all__ = [
    "Celular", "Rol", "EstadoVinculo", "EstadoPago", "EstadoCobro", "TipoComercio",
    "Persona", "Vinculo", "Regla", "Comercio", "ComercioPublico", "Cobro", "Pago", "EventoWebhook",
]

Celular = str  # 10 dígitos, validado en los requests


class _Base(BaseModel):
    model_config = ConfigDict(populate_by_name=True)


class Rol(str, Enum):
    USUARIO = "usuario"
    RESPALDO = "respaldo"
    COMERCIO = "comercio"


class EstadoVinculo(str, Enum):
    PENDIENTE = "PENDIENTE"
    VERIFICADO = "VERIFICADO"
    VENCIDO = "VENCIDO"


class EstadoPago(str, Enum):
    SOLICITADO = "SOLICITADO"
    ENVIADO_AL_RESPALDO = "ENVIADO_AL_RESPALDO"
    PAGADO = "PAGADO"
    VENCIDO = "VENCIDO"
    RECHAZADO_POR_REGLA = "RECHAZADO_POR_REGLA"
    POR_CONCILIAR = "POR_CONCILIAR"


class EstadoCobro(str, Enum):
    ABIERTO = "ABIERTO"
    DELEGADO = "DELEGADO"  # un pago delegado empezó: la caja oculta el QR
    PAGADO = "PAGADO"
    VENCIDO = "VENCIDO"
    POR_CONCILIAR = "POR_CONCILIAR"


class TipoComercio(str, Enum):
    CAJA_AURA = "caja_aura"
    EXTERNO = "externo"


class Persona(_Base):
    id: str
    nombre: str
    celular: Celular
    rol: Rol = Rol.USUARIO
    dispositivo: Optional[str] = None  # token FCM


class Vinculo(_Base):
    id: str
    usuario: str  # Persona.id de quien pide
    respaldo: str  # Persona.id de quien paga
    estado: EstadoVinculo = EstadoVinculo.PENDIENTE
    verificado_con: Optional[str] = Field(None, alias="verificadoCon")  # transactionId del $0.01


class Regla(_Base):
    vinculo: str
    limite_diario: Optional[float] = Field(None, alias="limiteDiario", ge=0)
    maximo_por_pago: Optional[float] = Field(None, alias="maximoPorPago", ge=0)
    comercios_permitidos: list[str] = Field(default_factory=list, alias="comerciosPermitidos")  # vacío = todos
    hora_inicio: Optional[time] = Field(None, alias="horaInicio")
    hora_fin: Optional[time] = Field(None, alias="horaFin")


class ComercioPublico(_Base):
    id: str
    nombre: str
    tipo: TipoComercio = TipoComercio.CAJA_AURA


class Comercio(ComercioPublico):
    """Interno: nunca se devuelve en una respuesta (usa ComercioPublico)."""

    pey_api_key: SecretStr = Field(SecretStr(""), alias="peyApiKey")
    pey_webhook_secret: SecretStr = Field(SecretStr(""), alias="peyWebhookSecret")


class Cobro(_Base):
    """Lo que pide el comercio. `idc` = `id` de /codi/qr = `codiQrId` del webhook."""

    sale_id: str = Field(alias="saleId")
    comercio: str
    monto: float = Field(ge=0)
    concepto: str = ""
    idc: Optional[str] = None
    payment_link_id: Optional[str] = Field(None, alias="paymentLinkId")
    qr_string: Optional[str] = Field(None, alias="qrString")
    estado: EstadoCobro = EstadoCobro.ABIERTO
    expira: Optional[datetime] = None


class Pago(_Base):
    """La petición de pagar. El webhook de push no trae codiId: se concilia por `transaction_id`."""

    id: str
    quien_pide: str = Field(alias="quienPide")
    quien_paga: str = Field(alias="quienPaga")
    cobro: Optional[str] = None  # Cobro.saleId
    monto: float = Field(gt=0)
    concepto: str = ""
    codi_id: Optional[str] = Field(None, alias="codiId")
    transaction_id: Optional[str] = Field(None, alias="transactionId")
    estado: EstadoPago = EstadoPago.SOLICITADO
    motivo: Optional[str] = None
    creado: Optional[datetime] = None
    actualizado: Optional[datetime] = None
    expira: Optional[datetime] = None


class EventoWebhook(_Base):
    webhook_id: str = Field(alias="webhookId")
    tipo: str
    payload: dict
    procesado: bool = False
