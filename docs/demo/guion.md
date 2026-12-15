# Guion de la demo (3 min) · AURA Respaldo

Rubrica C1-C5 de `.uak/TASKS.md`. Historia de `IDEA.md` §4 y `docs/concepto-respaldo.md` §9.
Datos: `python scripts/seed_demo.py` (ver `docs/demo/seed.md`). Plan B: `docs/demo/plan-b.md`.
Casos: **1** escaneo en caja (Laura paga, "Pagado") y **2** pedido por voz con el MCP ("sí", pagado). Ya no se promete "QR de cualquier comercio" ni "tomar el QR de la pantalla" (caso 3 descartado el 2026-12-09).
Frase del pitch: "Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco."
Marca **[SIN VERIFICAR]** = no se probo de punta a punta con el APK ni con pey real; lo unico probado es el backend con FakePey (ver `seed.md`).

## Antes de salir al escenario (5 min antes)
1. `GET <host>/health` (Render despierta en 30-60 s). Si el servidor se reinicio, el estado se perdio: **volver a correr `seed_demo.py`** (todo vive en memoria).
2. Correr el seed y abrir en pestañas: panel de Laura (`?t=` de Sofi), caja (`/static/caja/?comercio=don-pepe`), tienda (`/static/tienda/`). El script imprime las URLs.
3. Celular de Sofi con el APK (`pay.baseUrl` al host; el APK usa el usuario fijo `laura`, por eso el seed le da a Laura de respaldo; si la app ya tiene otro usuario, correr con `--app-usuario <ese>`). Celular de Laura con su banco (CoDi) si es pey real.
4. Plan B listo en el celular/laptop, sin conexion necesaria (`plan-b.mp4`).
5. Reglas del seed: Sofi `limite $100/dia`, `maximo $60 por pago`, solo `don-pepe`. Roberto `$500/dia`, `$200 por pago`.

## Historia

| Tiempo | Quien dice / hace | Pantalla | Resultado esperado | Si falla |
|---|---|---|---|---|
| 0:00 (20 s) | Presentador: "Sin efectivo, ¿que pasa con quien no sabe usar su banco?" Muestra a Roberto (abuelo) y Sofi (nieta). | Diapositiva o celular de Roberto | Contexto: AURA hace el pago, un familiar de confianza lo autoriza. | Sin dependencias: hablar sin pantalla. |
| 0:20 (25 s) | Roberto (voz): "Mi respaldo es mi hija Laura." | App de Roberto: "Verificando a Laura..." -> **"Laura verificada"**. Celular de Laura: push CoDi de $0.01 "Alta AURA roberto"; Laura aprueba. | Vinculo `VERIFICADO` en `GET /api/circle/roberto`. | Ver F1. |
| 0:45 (45 s) | Sofi toca **Pagar** y escanea el QR de la caja de Don Pepe ($45, "Coop. escuela"). | Caja: QR -> "Esperando al respaldo de Sofi..." (se oculta el QR). Celular de Laura: push de $45. Laura aprueba. | Caja "Pagado"; Sofi: **"¡Mama ya pago!"**. Dentro de la regla, va directo sin pedir permiso. | Ver F2-F5. |
| 1:30 (40 s) | Roberto (voz): "Pide mis tortillas a Don Pepe." AURA crea el pedido en la tienda por MCP ($24, el total sale del catálogo); Roberto dice "sí"; Laura aprueba. | Tienda de Don Pepe -> QR -> "Tu pedido esta pagado". **[SIN VERIFICAR]** el flujo de captura por voz depende de la tarea del agente de compra; con el backend solo se probo `POST /api/tienda/checkout` + `POST /api/pay/scan`. | Mismo flujo que el paso anterior (QR conocido por IDC). | Ver F6. |
| 2:10 (25 s) | Roberto: "Vende la bici en 1,500" / "cobrale 150 a Juan". | Link de pago o push enviado -> **"Ya te pagaron"**. | `POST /api/charge` `tipo=link` -> `ABIERTO`; `PAGADO` solo con webhook firmado. | Ver F7. |
| 2:35 (20 s) | Llega "Abue, soy Juan, deposítame $5,000." | "Voy a comprobar que sea Juan..." -> **"No deposites nada. Ya le avise a Laura."** | `POST /api/verify` (contacto `Juan`) -> push de $0.01 que nadie aprueba. | Ver F8: el vencimiento real tarda ~7 min. |
| 2:55 (5 s) | Cierre: "Un toque. AURA hace el resto." | Logo | — | — |

Escena de regla (si hay tiempo, 10 s, sustituye 2:10): Laura abre el panel de Sofi y sube el maximo por pago; o se muestra que un cobro de $80 en Don Pepe pide permiso ("Pasa del maximo por pago ($60.00)"). Probado con FakePey.

## Que hacer si falla cada paso

**F1 · Alta de Laura (push de $0.01)**
- pey lento / sin push: esperar hasta 20 s hablando del problema; si no llega, `GET /api/circle/roberto` y mostrar el estado. Reintento: volver a invitar (el vinculo `VENCIDO` se reintenta; `PENDIENTE` no se duplica).
- Laura no aprueba a tiempo (expira en >= 360 s): decir "Laura no confirmo; hay que intentarlo de nuevo" y pasar a la siguiente escena con el vinculo ya sembrado (por eso el seed corre **antes**).
- Sin red / sin pey: usar el plan B de esa escena, o `seed_demo.py --serve-fake` en la laptop (Laura simulada).

**F2 · Sofi no puede escanear (QR no se lee)**
- Subir brillo de la caja, acercar el celular, usar la caja en una laptop (QR grande). Si sigue sin leerse: pegar el `qrString` desde la caja, o `POST /api/pay/scan` desde la terminal (`curl`, ver `seed.md`).
- Si el QR sale como ajeno (`conocido: false`): el servidor se reinicio y no conoce ese cobro. Crear un cobro nuevo en la caja y escanear ese.

**F3 · Pey lento (push no llega a Laura)**
- Hablar sobre el "Esperando al respaldo de Sofi..." (la caja lo muestra, no es un error). Maximo 30 s. Despues: plan B de esta escena. No crear otro cobro del mismo QR: el servidor evita el doble cobro, pero Laura veria dos pushes.
- Un pago solo pasa a `PAGADO` con webhook firmado: si el banco ya cobro pero la caja no cambia, revisar en el portal de pey que el webhook se entrego (2xx) y que `PEY_WEBHOOK_SECRET` coincide (`docs/deploy.md` §4).

**F4 · El servidor responde `necesita_permiso` inesperado**
- Es la regla: Sofi tiene `$60 por pago` y solo `don-pepe`. Mostrarlo como parte de la historia ("fuera de regla, le pregunta a mama") y repetir con permiso, o cobrar $45. Si el estado es `Sin respaldo verificado`, el vinculo se perdio: correr el seed.

**F5 · Laura no aprueba / expira**
- El pago queda `VENCIDO` a los 360 s + 60 s de margen; no esperar. Seguir con el plan B desde el instante "¡Mama ya pago!".

**F6 · La compra por voz falla**
- Si PAY-043 no está verde, el caso 2 va con MCP Inspector y capturas (`docs/demo/mcp/README.md`). O hacer el pedido a mano en `/static/tienda/` (crea el QR de `don-pepe`) y escanearlo con Sofi; o plan B.

**F7 · Link de pago / "Ya te pagaron"**
- Con pey real el comprador debe pagar el link; si no hay comprador, no prometer el "Ya te pagaron" en vivo: usar el plan B. Con FakePey no hay nadie que pague el link salvo un webhook simulado. El esquema de `payment-link` es **UNVERIFIED** hasta PAY-003.

**F8 · Verificacion de Juan**
- El push vence a `expiration` (minimo 360 s) + 60 s de margen (`reconcile.py`): **en vivo la respuesta "No deposites nada" tarda ~7 min** (leido del codigo; no probado el vencimiento completo). En un video de 3 min no cabe. Opciones: mostrar el aviso "Voy a comprobar..." y cortar al plan B donde aparece el resultado, o lanzarlo 7 min antes (`POST /api/verify` con `{"usuario":"roberto","contacto":"Juan"}`) y mostrar el estado ya `VENCIDO` en la pantalla. Probado con FakePey: queda `PENDIENTE`.
- Con `--serve-fake` Laura simulada **no** aprueba las verificaciones (es la escena); con pey real, no aprobar el push de Juan.

**Fallas generales**
- Sin Internet: `seed_demo.py --serve-fake` en la laptop + APK con `pay.baseUrl` a la IP de la laptop en la misma red; o plan B completo.
- Servidor dormido / reiniciado: `GET /health`, esperar, **volver a correr el seed** (el estado se perdio).
- El APK apunta al servidor equivocado: `pay.baseUrl` en `local.properties` y recompilar (`docs/deploy.md` §5); con `pay.baseUrl` vacio o `fake` usa el modo sin backend `FakePaymentsApi` (sirve como plan C, sin pey).

## Rubrica (C1-C5)
Pendiente de tachar por el equipo con la demo real; este guion no afirma que se cumplan. Cada fila de la historia indica que se mostrara y su plan B.
