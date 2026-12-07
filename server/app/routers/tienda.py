"""Tienda demo "Tiendita de Don Pepe" (PAY-014). El checkout crea un cobro en la caja de `don-pepe`
(QR CoDi, para conocer el IDC): PAY-008 `/api/pay/scan` lo encuentra por IDC."""
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from app.payments import caja
from app.pey.base import PeyError

router = APIRouter(tags=["tienda"])

COMERCIO = "don-pepe"
PRODUCTOS = [
    {"id": "tortillas", "nombre": "Tortillas (1 kg)", "precio": 24.0},
    {"id": "frijol", "nombre": "Frijol negro (1 kg)", "precio": 38.0},
    {"id": "arroz", "nombre": "Arroz (1 kg)", "precio": 29.5},
    {"id": "leche", "nombre": "Leche entera (1 L)", "precio": 27.0},
    {"id": "huevo", "nombre": "Huevo (12 pzas)", "precio": 52.0},
    {"id": "pan", "nombre": "Pan dulce (6 pzas)", "precio": 35.0},
]
_BY_ID = {p["id"]: p for p in PRODUCTOS}


class Linea(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str
    cantidad: int = Field(ge=1, le=20)


class CheckoutRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    items: list[Linea] = Field(min_length=1, max_length=20)


@router.get("/api/tienda/productos")
def productos() -> dict:
    return {"comercio": COMERCIO, "productos": PRODUCTOS}


@router.post("/api/tienda/checkout")
def checkout(body: CheckoutRequest) -> dict:
    total = 0.0
    for it in body.items:
        p = _BY_ID.get(it.id)
        if p is None:
            raise HTTPException(422, f"producto desconocido: {it.id}")
        total += p["precio"] * it.cantidad
    total = round(total, 2)
    concepto = "Tiendita de Don Pepe"[:40]
    try:
        c = caja.crear_cobro(COMERCIO, total, concepto)
    except PeyError as e:
        raise HTTPException(502, f"pey: {e.type}")
    return {"comercio": COMERCIO, "saleId": c.sale_id, "idc": c.idc, "qrString": c.qr_string,
            "monto": total, "expira": c.expira}
