from datetime import datetime

from fastapi import APIRouter, HTTPException

from app.payments import circle, rules

router = APIRouter(tags=["limite"])


@router.get("/api/pay/limite/{usuario}")
def get_limite(usuario: str) -> dict:
    """Cuánto le queda hoy a quien paga con respaldo. Solo cuatro campos: sin celular ni historial."""
    for r in circle.listar(usuario):
        if r["estado"] == "VERIFICADO":
            vid = r["vinculo_id"]
            limite = rules.get_regla(vid).limite_diario
            gastado = rules.gastado_hoy(vid, datetime.now())
            return {"respaldo": r["nombre"], "limiteDiario": limite, "gastadoHoy": gastado,
                    "disponible": None if limite is None else round(max(0.0, limite - gastado), 2)}
    raise HTTPException(404, "sin respaldo verificado")
