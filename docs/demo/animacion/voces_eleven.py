"""Voces del video con ElevenLabs (solo biblioteca estándar, sin dependencias).

La clave sale de la variable ELEVENLABS_API_KEY o de un .env (raíz del repo principal o server/.env).
Nunca se imprime.

  python voces_eleven.py buscar               # voces en español de tu cuenta y de la biblioteca pública
  python voces_eleven.py muestras             # una línea por personaje -> render/voces11/muestra_*.mp3
  python voces_eleven.py generar              # todas las líneas -> render/voces11/*.mp3
Las voces por personaje se fijan en voces11.json ({"roberto": "<voice_id>", ...}).
"""
import json
import os
import sys
import urllib.parse
import urllib.request

AQUI = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(AQUI, "render", "voces11")
CFG = os.path.join(AQUI, "voces11.json")
API = "https://api.elevenlabs.io"
MODELO = "eleven_multilingual_v2"

# (archivo, personaje, texto, estilo 0-1)
LINEAS = [
    ("01_pepe", "pepe", "¡Pura transferencia, jefe!", 0.6),
    ("02_roberto", "roberto", "¿Transfe... qué? ...Yo nomás quiero mis tortillas.", 0.7),
    ("03_sofi", "sofi", "¿Y yo? ¡Ni cuenta tengo!", 0.7),
    ("04_pitch", "narra", "Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco.", 0.3),
    ("05_caja", "narra", "Don Pepe cobra con AURA Negocios. El QR es un cobro CoDi real de pey.", 0.3),
    ("06_sofi_paga", "narra", "Sofi no tiene banco. Escanea, y AURA le pide el pago a su mamá.", 0.3),
    ("07_laura", "narra", "Laura aprueba con un toque, desde su propio banco.", 0.3),
    ("08_pagado", "narra", "pey avisa por webhook, y los dos ven: ¡Pagado!", 0.4),
    ("09_voz", "narra", "Roberto ni escanea: lo pide con la voz. Un asistente compra por MCP en la tienda de Don Pepe.", 0.3),
    ("10_si", "narra", "La inteligencia artificial nunca decide el dinero: solo crea el pedido. La que paga es Laura.", 0.3),
    ("11_reglas", "narra", "Laura pone las reglas. Lo que se pasa, le pide permiso.", 0.3),
    ("11b_negocios", "narra", "Cualquier negocio cobra desde el navegador, sin terminal.", 0.3),
    ("12_cierre", "roberto", "Un toque... ¡y AURA hace el resto!", 0.7),
    # v3 (guion de una sola historia, tono casual; los nombres nuevos evitan reusar audios viejos)
    ("20b_casa", "narra", "Roberto cuenta sus monedas. Hoy le toca ir por tortillas.", 0.3),
    ("02b_roberto", "roberto", "¿Transfe... qué? Yo nomás quiero mis tortillas.", 0.7),
    ("21_errores", "narra", "Y el celular le escupe puros errores.", 0.3),
    ("22_coope", "narra", "Y en la cooperativa, todos pagan con el celular.", 0.3),
    ("23b_datos", "narra", "Solo 15 a 21 por ciento de los de 60 o más paga en digital, según la ENIF.", 0.3),
    ("24b_oficina", "narra", "Roberto y Sofi piden. Laura aprueba con un toque. Don Pepe cobra.", 0.3),
    ("30b_cierre", "narra", "Roberto con sus tortillas, Sofi con su torta, y Laura guiñando el ojo.", 0.4),
]


def clave():
    k = os.environ.get("ELEVENLABS_API_KEY")
    if k:
        return k.strip()
    raiz = os.path.abspath(os.path.join(AQUI, "..", "..", ".."))
    candidatos = [os.path.join(raiz, ".env"), os.path.join(raiz, "server", ".env")]
    # el worktree vive en <padre>/hackatonmexico_aura-wt/<id>; el repo principal en <padre>/hackatonmexico_aura
    principal = os.path.join(os.path.dirname(os.path.dirname(raiz)), "hackatonmexico_aura")
    candidatos += [os.path.join(principal, ".env"), os.path.join(principal, "server", ".env")]
    # worktree de PAY-030: el .env vive en el repo principal (ruta absoluta del usuario)
    candidatos.append("C:/Users/javis/Desktop/hackatonmexico_aura/.env")
    for p in candidatos:
        if os.path.exists(p):
            for linea in open(p, encoding="utf-8-sig"):
                linea = linea.strip().removeprefix("export ").strip()
                if linea.startswith("ELEVENLABS_API_KEY"):
                    k = linea.split("=", 1)[1].strip().strip('"').strip("'") if "=" in linea else ""
                    if k:
                        return k
    sys.exit("Falta ELEVENLABS_API_KEY (en .env o en el entorno).")


def pedir(metodo, ruta, cuerpo=None, binario=False):
    req = urllib.request.Request(API + ruta, method=metodo,
                                 data=json.dumps(cuerpo).encode() if cuerpo is not None else None,
                                 headers={"xi-api-key": clave(), "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            data = r.read()
    except urllib.error.HTTPError as e:
        sys.exit(f"ElevenLabs {e.code} en {ruta}: {e.read().decode(errors='replace')[:300]}")
    return data if binario else json.loads(data)


def buscar():
    mias = pedir("GET", "/v1/voices")["voices"]
    print("== Tu cuenta ==")
    for v in mias:
        print(f"{v['voice_id']}  {v['name']:<28} {v.get('labels', {})}")
    for genero in ("male", "female"):
        q = urllib.parse.urlencode({"page_size": 25, "language": "es", "gender": genero, "sort": "usage_character_count_1y"})
        print(f"\n== Biblioteca pública · es · {genero} ==")
        for v in pedir("GET", "/v1/shared-voices?" + q)["voices"]:
            print(f"{v['voice_id']}  {v['public_owner_id']}  {v['name'][:28]:<28} {v.get('accent', '')}/{v.get('age', '')}  {v.get('descriptive', '')} {v.get('use_case', '')}")


def agregar(owner, voice_id, nombre):
    """Agrega una voz pública a tu cuenta (necesario para usarla por API)."""
    r = pedir("POST", f"/v1/voices/add/{owner}/{voice_id}", {"new_name": nombre})
    print("agregada", r.get("voice_id"), nombre)


def tts(voice_id, texto, estilo, destino):
    cuerpo = {"text": texto, "model_id": MODELO,
              "voice_settings": {"stability": 0.4, "similarity_boost": 0.8, "style": estilo, "use_speaker_boost": True}}
    audio = pedir("POST", f"/v1/text-to-speech/{voice_id}?output_format=mp3_44100_128", cuerpo, binario=True)
    with open(destino, "wb") as f:
        f.write(audio)
    print(os.path.basename(destino), len(audio) // 1024, "KB")


def generar(solo_muestras=False):
    voces = json.load(open(CFG, encoding="utf-8"))
    os.makedirs(OUT, exist_ok=True)
    vistos = set()
    for archivo, quien, texto, estilo in LINEAS:
        if solo_muestras:
            if quien in vistos:
                continue
            vistos.add(quien)
            archivo = "muestra_" + quien
        destino = os.path.join(OUT, archivo + ".mp3")
        if os.path.exists(destino):  # ya generada: no gastar créditos otra vez
            print("ya existe", os.path.basename(destino))
            continue
        tts(voces[quien], texto, estilo, destino)


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "buscar"
    if cmd == "buscar":
        buscar()
    elif cmd == "agregar":
        agregar(sys.argv[2], sys.argv[3], sys.argv[4])
    elif cmd == "muestras":
        generar(True)
    elif cmd == "generar":
        generar()
    else:
        sys.exit(__doc__)
