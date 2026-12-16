"""Pega las voces a los clips animados con el editor de video de Blender (sin ffmpeg aparte).

Uso: blender -b -P mezcla.py -- --dir render
Lee DIR/<escena>.mp4 y DIR/voces/*.wav; escribe DIR/<escena>_voz.mp4.
"""
import os
import sys

import bpy

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
DIR = os.path.abspath(ARGS[ARGS.index("--dir") + 1] if "--dir" in ARGS else "render")

# escena -> [(wav, cuadro donde empieza)]; los cuadros coinciden con habla() en escenas.py
PISTAS = {
    "tienda": [("01_pepe", 18), ("02_roberto", 212)],
    "coope": [("03_sofi", 52)],
    "laura": [("04_pitch", 40)],
    "cierre": [("12_cierre", 102)],
}


def mezclar(nombre, pistas):
    video = os.path.join(DIR, nombre + ".mp4")
    if not os.path.exists(video):
        print("FALTA", video)
        return
    sc = bpy.data.scenes.new(nombre)
    sc.render.fps = 30
    sc.render.resolution_x, sc.render.resolution_y, sc.render.resolution_percentage = 1080, 1920, 100
    ed = sc.sequence_editor_create()
    tiras = ed.strips if hasattr(ed, "strips") else ed.sequences
    mov = tiras.new_movie("v", video, channel=1, frame_start=1)
    sc.frame_start, sc.frame_end = 1, mov.frame_final_end - 1
    for i, (wav, f) in enumerate(pistas):
        eleven = os.path.join(DIR, "voces11", wav + ".mp3")  # ElevenLabs si existe; si no, las de Windows
        ruta = eleven if os.path.exists(eleven) else os.path.join(DIR, "voces", wav + ".wav")
        tiras.new_sound(wav, ruta, channel=2 + i, frame_start=f)
    im = sc.render.image_settings
    if hasattr(im, "media_type"):
        im.media_type = "VIDEO"
    im.file_format = "FFMPEG"
    ff = sc.render.ffmpeg
    ff.format, ff.codec, ff.constant_rate_factor = "MPEG4", "H264", "HIGH"
    ff.audio_codec, ff.audio_bitrate = "AAC", 192
    sc.render.use_sequencer = True
    sc.render.filepath = os.path.join(DIR, nombre + "_voz.mp4")
    bpy.ops.render.render(animation=True, scene=sc.name)
    print("OK", sc.render.filepath, flush=True)


for n, p in PISTAS.items():
    mezclar(n, p)
