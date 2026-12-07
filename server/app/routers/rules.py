from datetime import time

from fastapi import APIRouter, Query

from app.payments import rules
from app.schemas import Regla, ReglaRequest, ReglaResponse

router = APIRouter(tags=["rules"])


def _t(v):
    return time.fromisoformat(v) if v else None


@router.put("/api/rules/{vinculo}", response_model=ReglaResponse, response_model_by_alias=True)
def put_rules(vinculo: str, body: ReglaRequest) -> Regla:
    return rules.set_regla(Regla(
        vinculo=vinculo, limite_diario=body.limite_diario, maximo_por_pago=body.maximo_por_pago,
        comercios_permitidos=body.comercios_permitidos, hora_inicio=_t(body.hora_inicio), hora_fin=_t(body.hora_fin),
    ))


@router.get("/api/panel")
def panel(t: str = Query(min_length=1)) -> dict:
    """Datos del panel del respaldo: sus vínculos, reglas e historial."""
    return {"respaldos": [
        {"vinculoId": v, **info, "regla": rules.get_regla(v).model_dump(by_alias=True, mode="json"),
         "historial": rules.historial(v)}
        for v, info in rules.panel_vinculos(t).items()
    ]}
