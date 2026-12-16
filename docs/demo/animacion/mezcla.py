"""Pega las voces a los clips animados con el editor de video de Blender (sin ffmpeg aparte).

Uso: blender -b -P mezcla.py -- --dir render/v2_clips [--out render/v2]
Lee DIR/<clip>.mp4 (salida de escenas.py) y render/voces11/*.mp3 (ElevenLabs, junto a DIR).
Escribe OUT/intro_voz.mp4 y OUT/cierre_voz.mp4 (1080x1920, 30 fps, con audio AAC).

Cada secuencia pega los clips uno tras otro (cuadro de inicio de cada uno) y pone cada
voz en el cuadro donde empieza. Los cuadros coinciden con los de escenas.py:
  intro = casa 0 + tienda 150 + coope 510 + diagrama 870  (1350 cuadros, 45 s)
  cierre = cierre 0                                         (450 cuadros, 15 s)
"""
import os
import sys

import bpy

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []


def arg(name, default):
    return ARGS[ARGS.index(name) + 1] if name in ARGS else default


DIR = os.path.abspath(arg("--dir", "render/v2_clips"))
OUT = os.path.abspath(arg("--out", DIR))
VOCES = os.path.join(os.path.dirname(DIR), "voces11")
FPS = 30

# nombre de salida -> clips (clip, cuadro de inicio) y voces (archivo sin .mp3, cuadro de inicio)
SECUENCIAS = {
    "intro_voz": {
        "clips": [("casa", 0), ("tienda", 150), ("coope", 510), ("diagrama", 870)],
        "voces": [
            ("20b_casa", 15),       # narradora: Roberto cuenta sus monedas
            ("01_pepe", 210),       # Don Pepe: pura transferencia
            ("21_errores", 275),    # narradora: el celular escupe errores
            ("02b_roberto", 370),   # Roberto: ¿Transfe... qué?
            ("22_coope", 525),      # narradora: en la cooperativa todos pagan con celular
            ("03_sofi", 630),       # Sofi: ¿Y yo? ¡Ni cuenta tengo!
            ("23b_datos", 700),     # narradora: 15 a 21 % de 60+ paga en digital (ENIF)
            ("24b_oficina", 885),   # narradora: Roberto y Sofi piden, Laura aprueba, Don Pepe cobra
            ("04_pitch", 1085),     # narradora: pitch de AURA
        ],
    },
    "cierre_voz": {
        "clips": [("cierre", 0)],
        "voces": [
            ("30b_cierre", 15),     # narradora: cierre
            ("12_cierre", 240),     # Roberto: Un toque... ¡y AURA hace el resto!
        ],
    },
}


def secuencia(nombre, clips, voces):
    sc = bpy.data.scenes.new(nombre)
    sc.render.fps = FPS
    sc.render.resolution_x, sc.render.resolution_y, sc.render.resolution_percentage = 1080, 1920, 100
    ed = sc.sequence_editor_create()
    tiras = ed.strips if hasattr(ed, "strips") else ed.sequences

    fin = 0
    for clip, f in clips:
        ruta = os.path.join(DIR, clip + ".mp4")
        if not os.path.exists(ruta):
            sys.exit(f"FALTA {ruta}")
        m = tiras.new_movie("v_" + clip, ruta, channel=1, frame_start=f + 1)
        fin = max(fin, m.frame_final_end)

    for i, (voz, f) in enumerate(voces):
        ruta = os.path.join(VOCES, voz + ".mp3")
        if not os.path.exists(ruta):
            sys.exit(f"FALTA {ruta}")
        s = tiras.new_sound(voz, ruta, channel=2 + i, frame_start=f + 1)
        print(f"voz {voz}: empieza {f / FPS:.1f}s, dura {s.frame_final_duration / FPS:.1f}s", flush=True)

    sc.frame_start, sc.frame_end = 1, fin - 1
    im = sc.render.image_settings
    if hasattr(im, "media_type"):
        im.media_type = "VIDEO"
    im.file_format = "FFMPEG"
    ff = sc.render.ffmpeg
    ff.format, ff.codec, ff.constant_rate_factor = "MPEG4", "H264", "HIGH"
    ff.audio_codec, ff.audio_bitrate = "AAC", 192
    sc.render.use_sequencer = True
    os.makedirs(OUT, exist_ok=True)
    sc.render.filepath = os.path.join(OUT, nombre + ".mp4")
    bpy.context.window.scene = sc
    bpy.ops.render.render(animation=True, scene=sc.name)
    print("OK", sc.render.filepath, f"({fin - 1} cuadros)", flush=True)


for n, cfg in SECUENCIAS.items():
    secuencia(n, cfg["clips"], cfg["voces"])
