"""Tienda demo "Tiendita de Don Pepe" (PAY-014). El checkout crea un cobro en la caja de `don-pepe`
(QR CoDi, para conocer el IDC): PAY-008 `/api/pay/scan` lo encuentra por IDC. La lógica de pedidos vive en
`app/payments/pedidos.py` (PAY-040)."""
from fastapi import APIRouter
from pydantic import BaseModel, ConfigDict, Field

from app.payments import pedidos

router = APIRouter(tags=["tienda"])

COMERCIO = "don-pepe"


class Linea(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str
    cantidad: int = Field(ge=1, le=20)


class CheckoutRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    items: list[Linea] = Field(min_length=1, max_length=20)


@router.get("/api/tienda/productos")
def productos() -> dict:
    return {"comercio": COMERCIO, "productos": pedidos.catalogo(COMERCIO)}


@router.post("/api/tienda/checkout")
def checkout(body: CheckoutRequest) -> dict:
    d = pedidos.crear(COMERCIO, [it.model_dump() for it in body.items])
    return {"comercio": COMERCIO, "saleId": d["saleId"], "idc": d["idc"], "qrString": d["qrString"],
            "monto": d["total"], "expira": d["expira"]}
