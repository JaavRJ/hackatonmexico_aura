import pytest
from fastapi import HTTPException

from app.payments import caja, get_store, pedidos
from app.pey import FakePey
from app.schemas.pey import idc_from_qr_string


@pytest.fixture
def fake():
    store = get_store()
    store.__init__()
    caja.reset()
    f = FakePey()
    store.set_secret("don-pepe", f.webhook_secret)
    caja.set_pey_factory(lambda comercio: f)
    yield f
    caja.set_pey_factory(None)


def test_catalogo_don_pepe_y_negocio_desconocido():
    assert len(pedidos.catalogo("don-pepe")) == 6
    with pytest.raises(HTTPException) as e:
        pedidos.catalogo("nadie")
    assert e.value.status_code == 404


def test_buscar_por_texto_con_y_sin_negocio():
    hits = pedidos.buscar("TORT")
    assert [p["id"] for p in hits] == ["tortillas"] and hits[0]["negocio"] == "don-pepe"
    assert len(pedidos.buscar("", "don-pepe")) == 6
    with pytest.raises(HTTPException) as e:
        pedidos.buscar("x", "nadie")
    assert e.value.status_code == 404


def test_crear_calcula_total_con_catalogo_y_crea_cobro(fake):
    d = pedidos.crear("don-pepe", [{"id": "tortillas", "cantidad": 2}, {"id": "leche", "cantidad": 1}])
    assert set(d) == {"saleId", "idc", "qrString", "total", "items", "expira"}
    assert d["total"] == 27.02
    assert [i["id"] for i in d["items"]] == ["tortillas", "leche"]
    assert idc_from_qr_string(d["qrString"]) == d["idc"]
    cobro = caja.find_by_idc(d["idc"])
    assert cobro is not None and cobro.comercio == "don-pepe" and cobro.monto == 27.02


def test_crear_producto_desconocido_422(fake):
    with pytest.raises(HTTPException) as e:
        pedidos.crear("don-pepe", [{"id": "nada", "cantidad": 1}])
    assert e.value.status_code == 422


def test_crear_negocio_sin_catalogo_404(fake):
    with pytest.raises(HTTPException) as e:
        pedidos.crear("nadie", [{"id": "pan", "cantidad": 1}])
    assert e.value.status_code == 404
