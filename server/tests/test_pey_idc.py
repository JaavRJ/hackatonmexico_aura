"""El IDC de un qrString CoDi: formato plano viejo y el anidado del QR real de pey (ic.IDC)."""
import json

from app.schemas.pey import idc_from_qr_string

QR_PEY_REAL = (
    '{"TYP":20,"v":{"DEV":"29442719514356328005/0"},"ic":{"IDC":"351f246418","SER":818375804,'
    '"ENC":"Ul9EwL1s2xi57s/8dfff+npCvB3TXK45oT4u6ieSb/8HgLqCdNLDUSCtx8a3sLBHLhwm1CSBE+EpL8EyZaj0cxsfBtQXThSMwdwot5+EdvmRivrGetidFWq/a141zY58Bu11cbWeXHE7cruxQ8RwWTJd5TjOyZHetkSteb5VD4JrXuourg1a1hvQF0fE6mfchnKcQXxtUhU7rKm9/a/BcP6kpK+5HyG+pVH5EVpqbCk24v/UbfpewiQLX6JOw6pN79v5D2/4ZgQ+j5OcJAF2dQTTfuZM7jyQP5U5SKMom4Bl5zj23kdXxEgrzpBm0V2K"},'
    '"CRY":"OxuUIU5+DVC+xXpF25bgou0L8Rsf5RUQxNUV42PZECw="}'
)


def test_idc_del_qr_real_de_pey_anidado():
    assert idc_from_qr_string(QR_PEY_REAL) == "351f246418"


def test_idc_formato_plano_sigue_funcionando():
    assert idc_from_qr_string(json.dumps({"TYP": 1, "IDC": "abc123"})) == "abc123"
    assert idc_from_qr_string(json.dumps({"TYP": 1, "idc": "abc123"})) == "abc123"


def test_idc_ausente_o_no_codi():
    assert idc_from_qr_string(json.dumps({"TYP": 20, "ic": {"SER": 1}})) is None
    assert idc_from_qr_string(json.dumps({"TYP": 20, "ic": "no-es-dict"})) is None
    assert idc_from_qr_string("no es json") is None
