"""Camino determinista: "pide/compra/quiero <productos> a/en <negocio>"."""
import re
import unicodedata

from app.asistente.herramientas import Herramientas

_VERBO = re.compile(r"\b(?:pide|pideme|pedir|compra|comprame|comprar|quiero|encarga|encargame|manda|mandame)\b")
_NUMEROS = {
    "un": 1, "una": 1, "uno": 1, "dos": 2, "tres": 3, "cuatro": 4, "cinco": 5,
    "seis": 6, "siete": 7, "ocho": 8, "nueve": 9, "diez": 10,
}
_RELLENO = {
    "de", "del", "el", "la", "los", "las", "mi", "mis", "unos", "unas", "kilo", "kilos", "kg", "litro", "litros",
    "paquete", "paquetes", "pieza", "piezas", "docena", "docenas", "bolsa", "bolsas", "favor", "por",
}
_MAXIMO = 20
AYUDA = "Dime qué quieres y a quién, por ejemplo: «pide un kilo de tortillas a Don Pepe»."


def _normal(texto: str) -> str:
    plano = unicodedata.normalize("NFD", texto.lower())
    plano = "".join(c for c in plano if unicodedata.category(c) != "Mn")
    return " ".join(re.sub(r"[^a-z0-9, ]+", " ", plano).split())


def _formas(palabra: str) -> set[str]:
    formas = {palabra}
    if palabra.endswith("s"):
        formas.add(palabra[:-1])
    if palabra.endswith("es"):
        formas.add(palabra[:-2])
    return formas


def _es_de(palabra: str, producto: dict) -> bool:
    nombre = set(_normal(f"{producto['id']} {producto['nombre']}").split())
    nombre |= {f for n in set(nombre) for f in _formas(n)}
    return bool(_formas(palabra) & nombre)


def _renglon(trozo: str) -> tuple[int, list[str]] | None:
    """(cantidad, palabras del producto), o None si la cantidad no se puede pedir."""
    palabras = trozo.split()
    cantidad = 1
    if palabras and palabras[0].isdigit():
        cantidad = int(palabras.pop(0))
    elif palabras and palabras[0] in _NUMEROS:
        cantidad = _NUMEROS[palabras.pop(0)]
    producto = [p for p in palabras if p not in _RELLENO]
    if not producto or "medio" in producto or not 1 <= cantidad <= _MAXIMO:
        return None
    return cantidad, producto


def _tienda(dicho: str, tiendas: list[dict]) -> str | None:
    palabras = {p for p in dicho.split() if p not in _RELLENO}
    for t in tiendas:
        nombre = set(_normal(f"{t['id'].replace('-', ' ')} {t['nombre']}").split())
        if palabras and palabras <= nombre:
            return t["id"]
    return None


def confirmar(pedido: dict) -> str:
    lineas = ", ".join(f"{i['cantidad']} × {i['nombre']}" for i in pedido["items"])
    return f"Tu pedido: {lineas}. Total ${pedido['total']:.2f}. ¿Confirmas el pago?"


async def pedir(texto: str, h: Herramientas) -> str:
    """Crea el pedido si la frase se entiende entera. Devuelve el mensaje cuando no se creó."""
    frase = _normal(texto)
    verbo = _VERBO.search(frase)
    if verbo is None:
        return AYUDA
    resto = frase[verbo.end():].strip(" ,")
    ok, datos = await h.llamar("listar_negocios", {})
    if not ok:
        return AYUDA
    tiendas = datos["negocios"]
    tienda = None
    partes = re.match(r"^(.*)\s+(?:a|en)\s+(.+)$", resto)
    if partes:
        resto, dicho = partes.group(1), partes.group(2)
        tienda = _tienda(dicho, tiendas)
        if tienda is None:
            return f"No conozco la tienda «{dicho}»."

    ok, datos = await h.llamar("buscar_productos", {"texto": "", "negocio": tienda})
    if not ok:
        return AYUDA
    productos = datos["productos"]
    cantidades: dict[tuple[str, str], int] = {}
    for trozo in re.split(r",| y | e ", resto):
        renglon = _renglon(trozo.strip())
        if renglon is None:
            return f"No pude entender «{trozo.strip()}». {AYUDA}"
        cantidad, palabras = renglon
        hallado = next((p for p in productos if all(_es_de(w, p) for w in palabras)), None)
        if hallado is None:
            return f"No encontré «{' '.join(palabras)}»."
        clave = (hallado["negocio"], hallado["id"])
        cantidades[clave] = cantidades.get(clave, 0) + cantidad
    en = {negocio for negocio, _ in cantidades}
    if len(en) != 1:
        return f"Pide a una sola tienda a la vez. {AYUDA}"
    items = [{"id": pid, "cantidad": c} for (_, pid), c in cantidades.items()]
    ok, datos = await h.llamar("crear_pedido", {"negocio": en.pop(), "items": items})
    return "" if ok else "No pude crear el pedido. Intenta otra vez."
