"""Escenas animadas del video de AURA (intro y cierre), hechas solo con Blender, sin assets externos.

Uso (desde cualquier carpeta):
  blender -b -P escenas.py -- --out DIR [--shots casa,tienda,coope,diagrama,cierre] [--stills] [--preview]

--stills  renderiza PNG de cuadros clave (para revisar rápido) en vez de los videos.
--preview mitad de resolución y menos muestras.
Cada escena sale como DIR/<shot>.mp4 (1080x1920, 30 fps, sin audio; las voces las pega mezcla.py).
Intro = casa (150) + tienda (360) + coope (360) + diagrama (480) = 1350 cuadros (45 s).
Cierre = cierre (450 cuadros, 15 s).
Los cuadros de cada diálogo (habla) coinciden con los de mezcla.py: la boca se mueve mientras suena la voz.
"""
import math
import os
import sys

import bpy

FPS = 30
ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []


def arg(name, default=None):
    return ARGS[ARGS.index(name) + 1] if name in ARGS else default


OUT = os.path.abspath(arg("--out", "render"))
SHOTS = arg("--shots", "casa,tienda,coope,diagrama,cierre").split(",")
STILLS = "--stills" in ARGS
PREVIEW = "--preview" in ARGS

# ---------- utilidades ----------


def limpiar():
    for coll in (bpy.data.objects, bpy.data.meshes, bpy.data.materials, bpy.data.curves,
                 bpy.data.lights, bpy.data.cameras, bpy.data.actions):
        for b in list(coll):
            coll.remove(b)


_mats = {}


def mat(rgb, rough=0.55, emit=0.0):
    k = (rgb, rough, emit)
    if k in _mats and _mats[k].name in bpy.data.materials:
        return _mats[k]
    m = bpy.data.materials.new(f"m{len(_mats)}")
    m.use_nodes = True
    b = m.node_tree.nodes.get("Principled BSDF")
    b.inputs["Base Color"].default_value = (*rgb, 1)
    b.inputs["Roughness"].default_value = rough
    if emit:
        b.inputs["Emission Color" if "Emission Color" in b.inputs else "Emission"].default_value = (*rgb, 1)
        b.inputs["Emission Strength"].default_value = emit
    _mats[k] = m
    return m


def _fin(o, name, m, parent, smooth=True):
    o.name = name
    if m:
        o.data.materials.append(m)
    if smooth:
        bpy.ops.object.shade_smooth()
    if parent:
        o.parent = parent
    return o


def esfera(name, loc, esc, m, parent=None):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, radius=1, location=loc)
    o = bpy.context.object
    o.scale = esc
    return _fin(o, name, m, parent)


def cilindro(name, loc, r, h, m, parent=None, rot=(0, 0, 0)):
    bpy.ops.mesh.primitive_cylinder_add(vertices=24, radius=r, depth=h, location=loc, rotation=rot)
    return _fin(bpy.context.object, name, m, parent)


def caja(name, loc, esc, m, parent=None, smooth=False):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o = bpy.context.object
    o.scale = esc
    bev = o.modifiers.new("bev", "BEVEL")
    bev.width, bev.segments = 0.04, 3
    return _fin(o, name, m, parent, smooth)


def aro(name, loc, R, r, m, parent=None):
    bpy.ops.mesh.primitive_torus_add(major_radius=R, minor_radius=r, location=loc, rotation=(math.pi / 2, 0, 0))
    return _fin(bpy.context.object, name, m, parent)


def vacio(name, loc=(0, 0, 0), parent=None):
    o = bpy.data.objects.new(name, None)
    bpy.context.collection.objects.link(o)
    o.location = loc
    o.parent = parent
    return o


def texto(name, body, loc, size, m, parent=None, extr=0.02):
    cu = bpy.data.curves.new(name, "FONT")
    cu.body, cu.size, cu.extrude, cu.align_x, cu.align_y = body, size, extr, "CENTER", "CENTER"
    o = bpy.data.objects.new(name, cu)
    bpy.context.collection.objects.link(o)
    o.location, o.rotation_euler = loc, (math.pi / 2, 0, 0)
    o.data.materials.append(m)
    o.parent = parent
    if hasattr(o, "visible_shadow"):
        o.visible_shadow = False
    return o


def key(o, attr, f, val):
    setattr(o, attr, val)
    o.keyframe_insert(data_path=attr, frame=f)


def _base(o):
    if "base" not in o:
        o["base"] = tuple(o.scale)
    return o["base"]


def aparece(o, f, dur=6):
    """Pop: de 0 a su escala con rebote."""
    b = _base(o)
    key(o, "scale", f - 1, tuple(v * 0.001 for v in b))
    key(o, "scale", f + dur, tuple(v * 1.15 for v in b))
    key(o, "scale", f + dur + 4, b)


def desaparece(o, f):
    b = _base(o)
    key(o, "scale", f, b)
    key(o, "scale", f + 5, tuple(v * 0.001 for v in b))


def globo(name, body, loc, f_in, f_out, ancho=2.2, alto=0.7, size=0.26):
    """Globo de diálogo o tarjeta blanca con texto negro, mirando a cámara."""
    g = vacio(name, loc)
    fondo = cilindro(name + "_f", (0, 0.05, 0), 1, 0.05, mat((1, 1, 1), 0.8), g, rot=(math.pi / 2, 0, 0))
    fondo.scale = (ancho / 2, alto / 2, 1)
    esfera(name + "_c", (-ancho * 0.25, 0.05, -alto / 2 - 0.08), (0.12, 0.03, 0.16), mat((1, 1, 1), 0.8), g)
    texto(name + "_t", body, (0, -0.02, 0), size, mat((0.05, 0.05, 0.08)), g)
    aparece(g, f_in)
    desaparece(g, f_out)
    return g


def habla(p, f0, f1):
    """Boca abre y cierra entre f0 y f1 (f0..f1 = los cuadros que dura la voz)."""
    b = p["boca"]
    s0 = tuple(b.scale)
    for f in range(f0, f1, 4):
        key(b, "scale", f, (s0[0], s0[1], s0[2] * 0.4))
        key(b, "scale", f + 2, (s0[0], s0[1], s0[2] * 1.9))
    key(b, "scale", f1, s0)


def parpadea(p, frames):
    for f in frames:
        for o in p["ojos"]:
            s = tuple(o.scale)
            key(o, "scale", f, s)
            key(o, "scale", f + 2, (s[0], s[1], s[2] * 0.1))
            key(o, "scale", f + 4, s)


def guino(p, f):
    """Solo cierra el ojo izquierdo del personaje."""
    o = p["ojos"][0]
    s = tuple(o.scale)
    key(o, "scale", f, s)
    key(o, "scale", f + 3, (s[0], s[1], s[2] * 0.1))
    key(o, "scale", f + 8, s)


def respira(p, f0, f1, amp=0.03, paso=20):
    r = p["root"]
    z0 = r.location.z
    for i, f in enumerate(range(f0, f1, paso)):
        key(r, "location", f, (r.location.x, r.location.y, z0 + (amp if i % 2 else 0)))


def brazo(p, lado, f, grados):
    s = p["hombro_" + lado]
    key(s, "rotation_euler", f, (0, math.radians(grados) * (-1 if lado == "d" else 1), 0))


def gesto(p, lado, f, rx_grados):
    """Brazo hacia adelante (negativo = arriba, frente a la cara)."""
    key(p["hombro_" + lado], "rotation_euler", f, (math.radians(rx_grados), 0, 0))


def salto(p, f, alto=0.5, dur=10):
    r = p["root"]
    x, y, z = r.location
    key(r, "location", f, (x, y, z))
    key(r, "location", f + dur // 2, (x, y, z + alto))
    key(r, "location", f + dur, (x, y, z))


def camina(p, f0, f1, dx, paso=12, amp=0.35):
    """Avanza dx en f0..f1: caderas y brazos en contrafase, cuerpo que rebota."""
    r = p["root"]
    x0, y0, z0 = r.location
    frames = list(range(f0, f1, paso)) + [f1]
    for k, f in enumerate(frames):
        t = (f - f0) / max(1, f1 - f0)
        s = 1 if k % 2 == 0 else -1
        r.location = (x0 + dx * t, y0, z0 + (0.04 if k % 2 else 0))
        r.keyframe_insert("location", frame=f)
        for lado, sg in (("i", s), ("d", -s)):
            c = p["cadera_" + lado]
            c.rotation_euler = (0, amp * sg, 0)
            c.keyframe_insert("rotation_euler", frame=f)
            h = p["hombro_" + lado]
            h.rotation_euler = (0, -amp * sg * 1.1, 0)
            h.keyframe_insert("rotation_euler", frame=f)


# ---------- personajes ----------
PIEL = (0.80, 0.56, 0.42)
NEGRO = (0.03, 0.03, 0.04)


def persona(nombre, x, ropa, pantalon, piel=PIEL, esc=1.0, panza=1.0):
    root = vacio(nombre, (x, 0, 0))
    root.scale = (esc,) * 3
    p = {"root": root}
    mr, mp, mpi = mat(ropa), mat(pantalon), mat(piel)
    esfera(nombre + "_cuerpo", (0, 0, 0.85), (0.40 * panza, 0.32 * panza, 0.48), mr, root)
    for lado, sx in (("i", -1), ("d", 1)):
        # cadera (pivote de la pierna) para poder caminar
        cad = vacio(f"{nombre}_cadera{lado}", (0.15 * sx, 0, 0.5), root)
        cilindro(f"{nombre}_pierna{lado}", (0, 0, -0.22), 0.09, 0.45, mp, cad)
        esfera(f"{nombre}_zapato{lado}", (0, -0.06, -0.44), (0.12, 0.17, 0.07), mat(NEGRO), cad)
        h = vacio(f"{nombre}_hombro{lado}", (0.36 * sx * panza, 0, 1.12), root)
        cilindro(f"{nombre}_brazo{lado}", (0, 0, -0.28), 0.075, 0.52, mr, h)
        esfera(f"{nombre}_mano{lado}", (0, 0, -0.58), (0.1, 0.1, 0.1), mpi, h)
        p["hombro_" + lado] = h
        p["cadera_" + lado] = cad
    cab = vacio(nombre + "_cabeza", (0, 0, 1.28), root)
    p["cabeza"] = cab
    esfera(nombre + "_craneo", (0, 0, 0.42), (0.46, 0.43, 0.46), mpi, cab)
    p["ojos"] = []
    for sx in (-1, 1):
        o = esfera(f"{nombre}_ojo{sx}", (0.16 * sx, -0.36, 0.50), (0.10, 0.06, 0.12), mat((1, 1, 1), 0.3), cab)
        esfera(f"{nombre}_pupila{sx}", (0, -0.7, 0), (0.55, 0.5, 0.55), mat(NEGRO, 0.2), o)
        esfera(f"{nombre}_cachete{sx}", (0.28 * sx, -0.33, 0.30), (0.08, 0.03, 0.05), mat((0.95, 0.45, 0.45)), cab)
        p["ojos"].append(o)
    esfera(nombre + "_nariz", (0, -0.45, 0.40), (0.07, 0.06, 0.06), mat((piel[0] * 0.9, piel[1] * 0.8, piel[2] * 0.8)), cab)
    p["boca"] = esfera(nombre + "_boca", (0, -0.41, 0.24), (0.11, 0.04, 0.035), mat((0.35, 0.05, 0.08)), cab)
    return p


def celular(p, lado="d", brillo=(0.3, 0.8, 1.0)):
    h = p["hombro_" + lado]
    c = caja(p["root"].name + "_cel", (0, -0.12, -0.66), (0.13, 0.03, 0.24), mat(NEGRO, 0.3), h)
    caja(p["root"].name + "_pantalla", (0, -0.6, 0), (0.85, 0.3, 0.85), mat(brillo, 0.3, 2.0), c)
    return c


def roberto(x):
    p = persona("Roberto", x, (0.45, 0.28, 0.16), (0.35, 0.33, 0.30))
    cab, blanco = p["cabeza"], mat((0.95, 0.95, 0.93), 0.9)
    for sx in (-1, 1):
        aro(f"lente{sx}", (0.16 * sx, -0.43, 0.50), 0.13, 0.022, mat(NEGRO, 0.2), cab)
        esfera(f"bigote{sx}", (0.09 * sx, -0.44, 0.31), (0.11, 0.05, 0.05), blanco, cab)
        esfera(f"cana{sx}", (0.40 * sx, 0.05, 0.50), (0.12, 0.22, 0.16), blanco, cab)
    cilindro("puente", (0, -0.44, 0.52), 0.015, 0.07, mat(NEGRO), cab, rot=(0, math.pi / 2, 0))
    esfera("calva", (0, 0.10, 0.62), (0.40, 0.33, 0.20), mat(PIEL), cab)
    return p


def sofi(x):
    p = persona("Sofi", x, (0.96, 0.96, 0.98), (0.12, 0.18, 0.42), esc=0.85)
    cab, pelo = p["cabeza"], mat((0.20, 0.11, 0.06), 0.7)
    esfera("pelo_s", (0, 0.10, 0.56), (0.47, 0.40, 0.38), pelo, cab)
    esfera("chongo", (0, 0.05, 0.98), (0.17, 0.17, 0.15), pelo, cab)
    caja("mochila", (0, 0.36, 0.90), (0.50, 0.22, 0.55), mat((0.85, 0.15, 0.15)), p["root"], smooth=False)
    caja("corbata", (0, -0.31, 1.05), (0.06, 0.02, 0.22), mat((0.12, 0.18, 0.42)), p["root"])
    return p


def laura(x, esc=1.0):
    p = persona("Laura", x, (0.18, 0.62, 0.38), (0.15, 0.15, 0.20), esc=esc)
    cab, pelo = p["cabeza"], mat((0.12, 0.07, 0.04), 0.7)
    esfera("pelo_l", (0, 0.12, 0.50), (0.50, 0.40, 0.44), pelo, cab)
    esfera("melena", (0, 0.22, 0.05), (0.42, 0.18, 0.42), pelo, cab)
    return p


def pepe(x):
    p = persona("DonPepe", x, (0.85, 0.40, 0.20), (0.25, 0.25, 0.30), panza=1.25)
    cab, m = p["cabeza"], mat(NEGRO, 0.8)
    for sx in (-1, 1):
        esfera(f"bigoteP{sx}", (0.10 * sx, -0.44, 0.31), (0.13, 0.05, 0.05), m, cab)
    gorra = mat((0.80, 0.10, 0.10))
    esfera("gorra", (0, 0.02, 0.70), (0.47, 0.45, 0.25), gorra, cab)
    caja("visera", (0, -0.40, 0.66), (0.40, 0.30, 0.04), gorra, cab)
    caja("mandil", (0, -0.36, 0.75), (0.55, 0.06, 0.65), mat((0.97, 0.97, 0.95)), p["root"])
    return p


# ---------- escenario, luz, cámara ----------

def escenario(pared, piso, letrero=None):
    bpy.ops.mesh.primitive_plane_add(size=30, location=(0, 0, 0))
    _fin(bpy.context.object, "piso", mat(piso, 0.9), None, False)
    bpy.ops.mesh.primitive_plane_add(size=30, location=(0, 3, 0), rotation=(math.pi / 2, 0, 0))
    _fin(bpy.context.object, "pared", mat(pared, 0.95), None, False)
    if letrero:
        caja("letrero", (0, 2.9, 3.75), (2.6, 0.1, 0.6), mat((0.98, 0.80, 0.15), 0.6))
        texto("letrero_t", letrero, (0, 2.8, 3.75), 0.26, mat((0.25, 0.08, 0.02)))
    w = bpy.data.worlds.new("w")
    bpy.context.scene.world = w
    w.use_nodes = True
    w.node_tree.nodes["Background"].inputs[0].default_value = (0.9, 0.85, 0.8, 1)
    w.node_tree.nodes["Background"].inputs[1].default_value = 0.3
    sol = bpy.data.objects.new("sol", bpy.data.lights.new("sol", "SUN"))
    sol.data.energy, sol.rotation_euler = 2.4, (math.radians(50), math.radians(-25), math.radians(20))
    bpy.context.collection.objects.link(sol)
    area = bpy.data.objects.new("relleno", bpy.data.lights.new("relleno", "AREA"))
    area.data.energy, area.data.size, area.location = 250, 6, (-2, -6, 5)
    area.rotation_euler = (math.radians(55), 0, math.radians(-20))
    bpy.context.collection.objects.link(area)


def camara(loc=(0, -7, 1.6), mira=(0, 0, 1.75), lente=50):
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    cam.data.lens = lente
    bpy.context.collection.objects.link(cam)
    cam.location = loc
    obj = vacio("mira", mira)
    t = cam.constraints.new("TRACK_TO")
    t.target, t.track_axis, t.up_axis = obj, "TRACK_NEGATIVE_Z", "UP_Y"
    bpy.context.scene.camera = cam
    return cam, obj


def motor(sc, frames):
    sc.render.fps = FPS
    sc.frame_start, sc.frame_end = 1, frames
    sc.render.resolution_x, sc.render.resolution_y = 1080, 1920
    sc.render.resolution_percentage = 50 if PREVIEW else 100
    for e in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            sc.render.engine = e
            break
        except TypeError:
            continue
    try:
        sc.eevee.taa_render_samples = 8 if PREVIEW else 24
    except AttributeError:
        pass
    sc.view_settings.view_transform = "Standard"


# ---------- escenas ----------

def casa():
    """0:00-0:05 · Roberto cuenta sus monedas: hoy le toca ir por tortillas."""
    escenario((0.98, 0.88, 0.62), (0.55, 0.38, 0.25))
    caja("mesa", (0.9, 0.3, 0.5), (1.3, 0.8, 1.0), mat((0.55, 0.32, 0.16), 0.7))
    r = roberto(-0.2)
    cam, _ = camara(loc=(0.0, -7.0, 1.6), mira=(0.3, 0, 1.6), lente=40)
    key(cam, "location", 1, (0.0, -7.0, 1.6))
    key(cam, "location", 150, (0.5, -6.1, 1.6))
    for i in range(6):  # monedas que va poniendo sobre la mesa
        c = cilindro(f"moneda{i}", (0.55 + (i % 3) * 0.3, 0.2 + (i // 3) * 0.25, 1.02), 0.09, 0.025,
                     mat((0.95, 0.75, 0.2), 0.2, 0.3))
        aparece(c, 25 + i * 18, 4)
    gesto(r, "d", 1, 0)
    for i, f in enumerate(range(30, 150, 22)):  # cuenta: la mano va y viene
        gesto(r, "d", f, -70 if i % 2 == 0 else -10)
    parpadea(r, [60, 110])
    lbl = texto("monto", "Hoy: $12", (0.9, -0.6, 2.0), 0.28, mat((0.2, 0.1, 0.05)))
    aparece(lbl, 120, 6)
    return 150


def tienda():
    """0:05-0:17 · Roberto llega; Don Pepe pide transferencia; el banco lo marea."""
    escenario((0.98, 0.88, 0.62), (0.55, 0.38, 0.25), "Solo transferencia")
    caja("mostrador", (0.75, 0.6, 0.55), (1.6, 0.8, 1.1), mat((0.55, 0.30, 0.15), 0.7))
    for i in range(6):
        cilindro(f"tortilla{i}", (1.1, 0.5, 1.12 + i * 0.035), 0.28, 0.03, mat((0.95, 0.85, 0.55)))
    pp = pepe(0.7)
    pp["root"].location.y = 1.1
    r = roberto(-3.4)
    celular(r, "d")
    cam, _ = camara(loc=(-1.4, -8.0, 1.6), mira=(-0.2, 0, 1.6), lente=40)
    key(cam, "location", 1, (-1.4, -8.0, 1.6))
    key(cam, "location", 360, (-0.6, -7.4, 1.6))
    camina(r, 1, 60, 2.5)                       # Roberto entra a la tiendita
    gesto(r, "d", 95, -150)                     # saca el celular frente a la cara
    respira(pp, 1, 360)
    parpadea(pp, [40, 180])
    # Don Pepe: 60-113 (voz de 1.8 s)
    globo("g_pepe", "Pura transferencia,\njefe", (0.2, -0.8, 2.95), 55, 118, ancho=2.0, alto=0.8, size=0.2)
    habla(pp, 60, 113)
    # narradora: "Y el celular le escupe puros errores" (125-205) -> pantallas del banco
    globo("e1", "Token inválido", (-0.9, -0.9, 3.0), 115, 145, ancho=2.6, alto=0.7, size=0.2)
    globo("e2", "Sesión expirada", (-0.9, -0.9, 3.0), 145, 175, ancho=2.6, alto=0.7, size=0.2)
    globo("e3", "Ingresa tu CLABE", (-0.9, -0.9, 3.0), 175, 210, ancho=2.6, alto=0.7, size=0.2)
    # Roberto: 220-324 (voz de 3.5 s)
    globo("g_rob", "¿Transfe... qué?\nYo nomás quiero\nmis tortillas", (-0.6, -0.8, 2.95), 215, 330,
          ancho=2.4, alto=1.05, size=0.19)
    habla(r, 220, 324)
    # se marea: palabras que giran alrededor de la cabeza
    cab = vacio("remolino", (-0.9, -0.6, 1.9))
    for i, w in enumerate(["TOKEN", "CLABE", "NIP", "?", "SPEI", "??", "Contraseña"]):
        t = texto(f"w{i}", w, (0, 0, 0), 0.2, mat((0.9, 0.1, 0.1) if "?" in w else (0.1, 0.2, 0.6), 0.5), cab)
        for f in range(205, 361, 6):
            a = i / 7 * 2 * math.pi + (f - 205) * 0.045
            key(t, "location", f, (math.cos(a) * 0.6, -0.1 * math.sin(a), math.sin(a) * 0.45 + 0.55))
        aparece(t, 210 + i * 5)
    for f in range(205, 361, 8):  # Roberto tiembla
        key(r["cabeza"], "rotation_euler", f, (0, math.radians(6 if (f // 8) % 2 else -6), 0))
    return 360


def coope():
    """0:17-0:29 · Cooperativa: los demás pagan con el celular; Sofi no tiene cuenta."""
    escenario((0.70, 0.86, 0.98), (0.60, 0.60, 0.62), "Cooperativa escolar")
    caja("mesa", (0.75, 0.6, 0.5), (1.4, 0.8, 1.0), mat((0.75, 0.50, 0.30), 0.6))
    caja("torta", (0.75, 0.5, 1.1), (0.45, 0.3, 0.18), mat((0.85, 0.60, 0.30)))
    s = sofi(-0.9)
    camara(loc=(0.7, -7.0, 1.6), mira=(0.7, 0, 1.7), lente=34)
    for i, (x, col) in enumerate(((0.6, (0.9, 0.5, 0.2)), (1.9, (0.3, 0.5, 0.9)))):
        c = persona(f"Cliente{i}", x, col, (0.2, 0.2, 0.3))
        celular(c, "d", (0.3, 0.8, 1.0))
        gesto(c, "d", 10 + i * 12, -150)
        t = texto(f"pagado{i}", "PAGADO", (x, -0.6, 2.5), 0.22, mat((0.1, 0.6, 0.25), 0.4, 1.0))
        aparece(t, 40 + i * 12, 5)
    respira(s, 1, 360)
    parpadea(s, [30, 200])
    for f in (60, 75):  # Sofi encoge los hombros
        brazo(s, "d", f, 40 if f == 60 else 0)
        brazo(s, "i", f, 40 if f == 60 else 0)
    key(s["cabeza"], "rotation_euler", 115, (0, 0, 0))
    key(s["cabeza"], "rotation_euler", 135, (0, math.radians(12), 0))
    key(s["cabeza"], "rotation_euler", 170, (0, 0, 0))
    # Sofi: 120-169 (voz de 1.6 s); la narradora habla antes (15-111) y después (190-353)
    globo("g_sofi", "¿Y yo?\n¡Ni cuenta tengo!", (0.0, -0.8, 2.6), 115, 175, ancho=2.0, alto=0.85, size=0.2)
    habla(s, 120, 169)
    return 360


def diagrama():
    """0:29-0:45 · Cómo funciona: Roberto/Sofi -> AURA -> Laura aprueba -> Don Pepe cobra."""
    escenario((0.98, 0.88, 0.62), (0.55, 0.38, 0.25))
    caja("pizarron", (0, 2.85, 2.2), (8.0, 0.05, 3.6), mat((0.98, 0.98, 0.96), 0.8))
    dark = mat((0.05, 0.05, 0.08))

    def nodo(nombre, body, x, z, w, h, col, size=0.3):
        b = caja(nombre + "_b", (x, 2.8, z), (w, 0.04, h), mat(col, 0.5))
        t = texto(nombre + "_t", body, (x, 2.76, z), size, dark, extr=0.005)
        return b, t

    def flecha(nombre, p0, p1, f):
        (x0, z0), (x1, z1) = p0, p1
        L = math.hypot(x1 - x0, z1 - z0)
        th = math.atan2(x1 - x0, z1 - z0)  # gira el cilindro (eje Z) hacia (dx, dz)
        o = cilindro(nombre, ((x0 + x1) / 2, 2.75, (z0 + z1) / 2), 0.04, L, mat((0.15, 0.2, 0.35), 0.4), rot=(0, th, 0))
        aparece(o, f, 4)

    def moneda(nombre, a, b, f0, f1):
        o = esfera(nombre, a, (0.14, 0.14, 0.14), mat((1.0, 0.8, 0.2), 0.2, 1.5))
        key(o, "scale", f0 - 1, (0.001,) * 3)
        key(o, "scale", f0, (0.14,) * 3)
        key(o, "location", f0, a)
        key(o, "location", f1, b)
        key(o, "scale", f1, (0.14,) * 3)
        key(o, "scale", f1 + 1, (0.001,) * 3)

    nA = nodo("a", "Roberto y\nSofi", -2.4, 2.2, 2.2, 1.2, (0.98, 0.80, 0.55))
    nB = nodo("b", "AURA", 0, 2.2, 1.5, 1.2, (1.0, 0.80, 0.2), size=0.5)
    nC = nodo("c", "Laura\naprueba", 2.4, 3.1, 2.2, 1.1, (0.70, 0.85, 1.0))
    nD = nodo("d", "Don Pepe\ncobra", 2.4, 1.3, 2.2, 1.1, (1.0, 0.70, 0.45))
    for (b, t), f in ((nA, 10), (nB, 50), (nC, 80), (nD, 110)):
        aparece(b, f, 6)
        aparece(t, f, 6)
    flecha("f_ab", (-1.3, 2.2), (-0.75, 2.2), 40)
    flecha("f_bc", (0.75, 2.5), (1.3, 3.0), 120)
    flecha("f_bd", (0.75, 1.9), (1.3, 1.4), 180)
    moneda("m1", (-2.4, 2.7, 2.2), (0, 2.7, 2.2), 60, 100)     # pide el pago
    moneda("m2", (0, 2.7, 2.2), (2.4, 2.7, 3.1), 130, 170)     # llega a Laura
    moneda("m3", (0, 2.7, 2.2), (2.4, 2.7, 1.3), 190, 230)     # Don Pepe cobra
    ok_c = texto("ok_c", "APROBADO", (2.4, 2.76, 3.95), 0.25, mat((0.1, 0.6, 0.25), 0.4, 1.0))
    aparece(ok_c, 175, 5)
    ok_d = texto("ok_d", "COBRA $100", (2.4, 2.76, 0.6), 0.25, mat((0.85, 0.35, 0.05), 0.4, 1.0))
    aparece(ok_d, 235, 5)
    # Laura en primer plano: saca el celular y aprueba
    l = laura(-1.3, esc=0.8)
    l["root"].location.y = -1.2
    celular(l, "d", (1.0, 0.85, 0.3))
    gesto(l, "d", 140, -150)
    parpadea(l, [200, 330])
    globo("regla", "Regla: $100 al día", (-0.3, -1.2, 1.1), 300, 470, ancho=3.0, alto=0.7, size=0.22)
    # narración explicativa 15-199 y pitch 215-471 (voz de 8.5 s); la marca aparece con el pitch
    slogan = texto("slogan", "Alguien de confianza paga por ti", (0, 2.76, 3.95), 0.22, dark)
    aparece(slogan, 215, 6)
    camara(loc=(0, -10.5, 2.2), mira=(0, 2.9, 2.2), lente=32)
    return 480


def cierre():
    """0:00-0:15 · Todos felices: tortillas, torta, Laura guiña y cierre de marca."""
    escenario((0.98, 0.88, 0.62), (0.55, 0.38, 0.25))
    r, s = roberto(-1.0), sofi(0.4)
    l = laura(1.9)
    caja("bolsa", (0, -0.15, -0.70), (0.30, 0.20, 0.30), mat((0.85, 0.75, 0.55)), r["hombro_i"])
    caja("torta2", (0, -0.15, -0.66), (0.30, 0.18, 0.12), mat((0.85, 0.60, 0.30)), s["hombro_d"])
    cam, _ = camara(loc=(0.4, -9.5, 1.6), mira=(0.4, 0, 1.5), lente=40)
    key(cam, "location", 1, (0.4, -9.5, 1.6))
    key(cam, "location", 450, (0.4, -8.8, 1.6))
    for p, f0 in ((r, 20), (s, 26)):
        brazo(p, "i", 1, 15)
        brazo(p, "d", 1, 15)
        for k in range(3):
            salto(p, f0 + k * 22, 0.45)
        brazo(p, "i", f0 + 10, 150)
        brazo(p, "d", f0 + 10, 150)
    salto(l, 120, 0.2, 12)
    brazo(l, "d", 100, 140)
    brazo(l, "d", 190, 15)
    guino(l, 150)
    guino(l, 330)
    parpadea(r, [110, 220])
    parpadea(s, [130, 240])
    # Roberto: 240-318 (voz de 2.6 s)
    globo("g_fin", "Un toque...\n¡y AURA hace el resto!", (-0.2, -0.8, 2.7), 230, 400, ancho=2.6, alto=0.95, size=0.2)
    habla(r, 240, 318)
    logo = texto("aura2", "AURA", (0.4, -0.8, 3.85), 1.2, mat((1.0, 0.70, 0.05), 0.35, 0.6), extr=0.08)
    aparece(logo, 380, 8)
    fin = texto("fin", "Hackatón México 2026 - CoDi con pey", (0.4, -0.8, 0.45), 0.2, mat((1, 1, 1), 0.5, 0.6))
    aparece(fin, 400, 6)
    return 450


ESCENAS = {"casa": casa, "tienda": tienda, "coope": coope, "diagrama": diagrama, "cierre": cierre}


def render(shot):
    limpiar()
    _mats.clear()
    sc = bpy.context.scene
    frames = ESCENAS[shot]()
    motor(sc, frames)
    os.makedirs(OUT, exist_ok=True)
    if STILLS:
        sc.render.image_settings.file_format = "PNG"
        for f in (int(frames * 0.15), int(frames * 0.5), int(frames * 0.85)):
            sc.frame_set(f)
            sc.render.filepath = os.path.join(OUT, f"{shot}_{f:04d}.png")
            bpy.ops.render.render(write_still=True)
        return
    if hasattr(sc.render.image_settings, "media_type"):  # Blender 5+
        sc.render.image_settings.media_type = "VIDEO"
    sc.render.image_settings.file_format = "FFMPEG"
    sc.render.ffmpeg.format = "MPEG4"
    sc.render.ffmpeg.codec = "H264"
    sc.render.ffmpeg.constant_rate_factor = "HIGH"
    sc.render.filepath = os.path.join(OUT, shot + ".mp4")
    bpy.ops.render.render(animation=True)


for s in SHOTS:
    print("ESCENA", s, flush=True)
    render(s)
print("LISTO", OUT, flush=True)
