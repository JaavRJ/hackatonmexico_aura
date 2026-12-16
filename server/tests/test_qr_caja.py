"""El dibujador QR de la caja (static/caja/qr.js) debe producir la misma matriz que la
librería `qrcode` (modo byte, corrección L), módulo a módulo, en versiones 1-25.

Corre qr.js con Node (si no hay node, se omite). Requiere `qrcode` (requirements.txt).
"""
import json
import shutil
import subprocess
from pathlib import Path

import pytest

qrcode = pytest.importorskip("qrcode")
from qrcode import base as qbase  # noqa: E402
from qrcode import constants  # noqa: E402

NODE = shutil.which("node")
pytestmark = pytest.mark.skipif(NODE is None, reason="requiere node")

QR_JS = Path(__file__).resolve().parent.parent / "app" / "static" / "caja" / "qr.js"

# String real de pey (CoDi), ~471 caracteres: lo que truena el dibujador anterior.
EJEMPLO_PEY = (
    '{"TYP":20,"v":{"DEV":"29442719514356328005/0"},"ic":{"IDC":"351f246418","SER":818375804,'
    '"ENC":"Ul9EwL1s2xi57s/8dfff+npCvB3TXK45oT4u6ieSb/8HgLqCdNLDUSCtx8a3sLBHLhwm1CSBE+EpL8EyZaj0cxsfBtQXThSMwdwot5+EdvmRivrGetidFWq/a141zY58Bu11cbWeXHE7cruxQ8RwWTJd5TjOyZHetkSteb5VD4JrXuourg1a1hvQF0fE6mfchnKcQXxtUhU7rKm9/a/BcP6kpK+5HyG+pVH5EVpqbCk24v/UbfpewiQLX6JOw6pN79v5D2/4ZgQ+j5OcJAF2dQTTfuZM7jyQP5U5SKMom4Bl5zj23kdXxEgrzpBm0V2K"},'
    '"CRY":"OxuUIU5+DVC+xXpF25bgou0L8Rsf5RUQxNUV42PZECw="}'
)

_JS_RUNNER = r"""
const fs = require('fs'), vm = require('vm');
const input = JSON.parse(fs.readFileSync(0, 'utf8'));
vm.runInThisContext(fs.readFileSync(input.js, 'utf8'));
const out = input.cases.map(c => {
  const opts = {};
  if (c.version != null) opts.version = c.version;
  if (c.mask != null) opts.mask = c.mask;
  return qrMatrix(c.text, opts).map(r => r.map(b => (b ? '1' : '0')).join(''));
});
process.stdout.write(JSON.stringify(out));
"""


def _node_matrices(cases):
    payload = json.dumps({"js": str(QR_JS), "cases": cases})
    res = subprocess.run(
        [NODE, "-e", _JS_RUNNER], input=payload, capture_output=True, text=True,
        encoding="utf-8", timeout=120,
    )
    assert res.returncode == 0, res.stderr
    return json.loads(res.stdout)


def _lib_matrix(text, version, mask):
    qr = qrcode.QRCode(
        version=version, error_correction=constants.ERROR_CORRECT_L,
        box_size=1, border=0,
    )
    qr.add_data(text, optimize=0)
    if mask is None:
        qr.make(fit=False)
    else:
        qr.makeImpl(False, mask)
    return ["".join("1" if m else "0" for m in row) for row in qr.modules]


def _max_len(version):
    """Bytes que caben en modo byte, corrección L, en esta versión."""
    groups = qbase.RS_BLOCK_TABLE[(version - 1) * 4 + qbase.RS_BLOCK_OFFSET[constants.ERROR_CORRECT_L]]
    cap = sum(groups[i] * groups[i + 2] for i in range(0, len(groups), 3))
    cc = 8 if version <= 9 else 16
    return (cap * 8 - 4 - cc) // 8


def test_string_pey_real_dibuja_igual_que_qrcode():
    texto = EJEMPLO_PEY
    assert 400 < len(texto) < 500
    qr =qrcode.QRCode(error_correction=constants.ERROR_CORRECT_L, box_size=1, border=0)
    qr.add_data(texto, optimize=0)
    qr.make(fit=True)
    assert qr.version == 15, qr.version
    ref = ["".join("1" if m else "0" for m in row) for row in qr.modules]
    got = _node_matrices([{"text": texto}])[0]
    assert len(got) == 77
    assert got == ref


def _casos():
    casos = []
    for v in range(1, 26):
        largo = _max_len(v)
        casos.append((v, (EJEMPLO_PEY * 5)[:largo], v % 8))
        casos.append((v, (EJEMPLO_PEY * 5)[:max(1, largo // 3)], (v + 3) % 8))
    return casos


def test_todas_las_versiones_modulo_a_modulo():
    casos = _casos()
    got = _node_matrices([
        {"text": t, "version": v, "mask": m} for v, t, m in casos
    ])
    for (v, t, m), g in zip(casos, got):
        ref = _lib_matrix(t, v, m)
        assert len(g) == v * 4 + 17, v
        assert g == ref, f"version {v}, mascara {m}, {len(t)} bytes"


def test_todas_las_mascaras_en_version_15():
    texto = EJEMPLO_PEY
    got = _node_matrices([{"text": texto, "version": 15, "mask": m} for m in range(8)])
    for m, g in enumerate(got):
        assert g == _lib_matrix(texto, 15, m), f"mascara {m}"


def test_texto_demasiado_largo_falla():
    res = subprocess.run(
        [NODE, "-e", _JS_RUNNER],
        input=json.dumps({"js": str(QR_JS), "cases": [{"text": "x" * 2954}]}),
        capture_output=True, text=True, encoding="utf-8", timeout=60,
    )
    assert res.returncode != 0
    assert "QR demasiado largo" in res.stderr


def test_copias_de_qr_js_identicas():
    """negocio/ y tienda/ cargan copias de qr.js: deben ser iguales."""
    static = QR_JS.parent.parent
    copia = (static / "negocio" / "qr.js").read_bytes()
    assert copia == QR_JS.read_bytes()
