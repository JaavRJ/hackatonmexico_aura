"""POST /api/asistente/pedido (PAY-042): de una frase a un pedido listo para confirmar en AURA Pay."""
from fastapi import APIRouter
from pydantic import BaseModel, Field

from app import asistente

router = APIRouter()


class PedidoRequest(BaseModel):
    usuario: str = Field(min_length=1, max_length=60)
    texto: str = Field(min_length=1, max_length=300)


class Linea(BaseModel):
    id: str
    nombre: str
    cantidad: int
    precio: float


class Pedido(BaseModel):
    saleId: str
    qrString: str
    negocio: str
    items: list[Linea]
    total: float


class PedidoResponse(BaseModel):
    respuesta: str
    pedido: Pedido | None = None


@router.post("/api/asistente/pedido", response_model=PedidoResponse)
async def pedido(body: PedidoRequest) -> PedidoResponse:
    return PedidoResponse(**await asistente.pedir(body.texto))
