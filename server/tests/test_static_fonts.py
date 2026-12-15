"""PAY-048: las fuentes se sirven desde el propio servidor, sin Google Fonts."""
import re
from pathlib import Path

STATIC = Path(__file__).resolve().parent.parent / "app" / "static"
AURA = STATIC / "aura"
FONTS = AURA / "fonts"
CSS = (AURA / "aura.css").read_text(encoding="utf-8")
SW = (STATIC / "negocio" / "sw.js").read_text(encoding="utf-8")

ESPERADAS = {
    "fraunces-500.woff2", "fraunces-600.woff2", "fraunces-500-italic.woff2",
    "atkinson-400.woff2", "atkinson-700.woff2",
}


def test_css_no_usa_google_fonts():
    assert "fonts.googleapis.com" not in CSS and "fonts.gstatic.com" not in CSS
    assert "@import" not in CSS
    faces = re.findall(r"@font-face\s*\{[^}]*\}", CSS)
    assert len(faces) == len(ESPERADAS)
    for f in faces:
        assert "font-display:swap" in f.replace(" ", "")
        assert re.search(r"url\((['\"]?)fonts/[a-z0-9-]+\.woff2\1\)", f)
    usadas = set(re.findall(r"fonts/([a-z0-9-]+\.woff2)", CSS))
    assert usadas == ESPERADAS
    # las pilas de respaldo se quedan
    assert "Georgia" in CSS and "system-ui" in CSS
    # el service worker de negocio las precarga y subio la version de cache
    for nombre in ESPERADAS:
        assert "/static/aura/fonts/" + nombre in SW
    assert 'CACHE = "aura-negocio-v3"' not in SW


def test_fuentes_existen_y_pesan_menos_de_200kb():
    for nombre in ESPERADAS:
        p = FONTS / nombre
        assert p.is_file(), nombre
        assert p.read_bytes()[:4] == b"wOF2", nombre
        assert 0 < p.stat().st_size < 200 * 1024, nombre


def test_licencia_ofl_incluida():
    for familia in ("fraunces", "atkinson"):
        lic = [p for p in FONTS.glob("*") if p.name.lower().startswith("ofl-" + familia)]
        assert lic, familia
        texto = lic[0].read_text(encoding="utf-8")
        assert "SIL OPEN FONT LICENSE VERSION 1.1" in texto.upper().replace("  ", " ")


def _regla(selector_fin: str) -> str:
    return "".join(re.findall(re.escape(selector_fin) + r"\{([^}]*)\}", CSS))


def test_etiqueta_de_monto_sin_mayusculas_espaciadas():
    regla = _regla("label[for=monto]")
    assert "uppercase" not in regla and "letter-spacing" not in regla


def test_tema_oscuro_declara_color_scheme():
    oscuro = re.findall(r"@media\(prefers-color-scheme:dark\)\{(.*?)\}\}", CSS, re.S)
    assert any("color-scheme:dark" in bloque for bloque in oscuro)


def test_qr_de_negocio_se_ajusta_a_pantallas_bajas():
    # negocio/index.html fija #qr en su propio <style>, asi que la regla necesita mas especificidad que #qr
    assert re.search(r"@media[^{]*max-height[^{]*\{[^@]*#caja #cobr[a-z]+[^{]*#qr", CSS)
    # la cascara precacheada cambio: sube la version
    assert 'CACHE = "aura-negocio-v4"' not in SW
