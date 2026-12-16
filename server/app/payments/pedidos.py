"""Pedidos (PAY-040): catálogo por negocio y checkout. Una función por negocio de datos, no por ruta.

`crear(negocio, items)` calcula el total con el catálogo del servidor (nunca con precios del cliente) y crea
el cobro con `caja.crear_cobro`. El router de la tienda (`app/routers/tienda.py`) y el MCP (PAY-041) lo usan.
"""
from fastapi import HTTPException

from app.payments import caja
from app.pey.base import PeyError

__all__ = ["catalogo", "buscar", "crear", "NEGOCIOS"]

NEGOCIOS: dict[str, dict] = {
    "don-pepe": {
        "nombre": "Tiendita de Don Pepe",
        "productos": [
            {"id": "tortillas", "nombre": "Tortillas (1 kg)", "precio": 0.01},  # demo: cobro real de 1 centavo
            {"id": "frijol", "nombre": "Frijol negro (1 kg)", "precio": 38.0},
            {"id": "arroz", "nombre": "Arroz (1 kg)", "precio": 29.5},
            {"id": "leche", "nombre": "Leche entera (1 L)", "precio": 27.0},
            {"id": "huevo", "nombre": "Huevo (12 pzas)", "precio": 52.0},
            {"id": "pan", "nombre": "Pan dulce (6 pzas)", "precio": 35.0},
        ],
    },
}


def _negocio(negocio: str) -> dict:
    n = NEGOCIOS.get(negocio)
    if n is None:
        raise HTTPException(404, f"negocio sin catálogo: {negocio}")
    return n


def catalogo(negocio: str) -> list[dict]:
    """Productos del negocio (copia). 404 si el negocio no tiene catálogo."""
    return [dict(p) for p in _negocio(negocio)["productos"]]


def buscar(texto: str, negocio: str | None = None) -> list[dict]:
    """Productos cuyo id o nombre contiene `texto` (sin distinguir mayúsculas). Sin `negocio`, busca en todos."""
    q = texto.strip().lower()
    negocios = [negocio] if negocio is not None else list(NEGOCIOS)
    out = []
    for nid in negocios:
        for p in _negocio(nid)["productos"]:
            if q in p["id"].lower() or q in p["nombre"].lower():
                out.append({**p, "negocio": nid})
    return out


def crear(negocio: str, items: list[dict]) -> dict:
    """Crea el pedido. `items`: [{"id": str, "cantidad": int}]. Devuelve saleId, idc, qrString, total, items, expira.

    422 si un producto no existe en el catálogo del negocio; 502 si Pey falla.
    """
    n = _negocio(negocio)
    precios = {p["id"]: p for p in n["productos"]}
    lineas = []
    total = 0.0
    for it in items:
        p = precios.get(it["id"])
        if p is None:
            raise HTTPException(422, f"producto desconocido: {it['id']}")
        cantidad = int(it["cantidad"])
        total += p["precio"] * cantidad
        lineas.append({"id": p["id"], "nombre": p["nombre"], "cantidad": cantidad, "precio": p["precio"]})
    total = round(total, 2)
    concepto = n["nombre"][:40]
    try:
        c = caja.crear_cobro(negocio, total, concepto)
    except PeyError as e:
        raise HTTPException(502, f"pey: {e.type}")
    return {"saleId": c.sale_id, "idc": c.idc, "qrString": c.qr_string, "total": total,
            "items": lineas, "expira": c.expira}
