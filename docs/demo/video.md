# Video de entrega (≤ 3:00) · AURA

Reglas 10: video de 3 min o menos con **un cobro CoDi completo** (cobro → pago real → webhook → "Pagado"). Una simulación no cuenta.
Historia y planes de falla: `guion.md`. Este archivo es el guion **del video**: qué se graba, qué se dice y cómo se edita.

## Formato
- Intro y cierre **animados** (personajes 3D tipo caricatura, unos 35 s en total). En medio, **todo es grabación real**: pantallas y la mano aprobando en el banco.
- Vertical 9:16 para las tomas animadas y los celulares. Las de la laptop van en recuadro sobre fondo de color.
- Subtítulos siempre (el jurado puede verlo sin audio). La voz en off la grabamos nosotros con el celular.
- Sin datos reales en pantalla: ni claves, ni números de celular, ni saldos. El `transactionId` sí se muestra.

## Personajes (los mismos en las tomas animadas y en la demo)
| Personaje | Quién es | Rasgo para el 3D |
|---|---|---|
| **Roberto** | Abuelo, 72 años, no usa su banco | Lentes gruesos, suéter café, bigote blanco, celular grande en la mano |
| **Sofi** | Nieta, 13 años, va a la cooperativa de la escuela | Uniforme escolar, mochila, chongo |
| **Laura** | Mamá de Sofi, hija de Roberto: el **respaldo** | Blusa verde, en la oficina, celular en mano |
| **Don Pepe** | Dueño de la tiendita | Mandil, gorra, mostrador con tortillas |

## Escaleta (2:50)

| # | Tiempo | Tipo | Qué se ve | Voz en off / diálogo | Subtítulo clave |
|---|---|---|---|---|---|
| 1 | 0:00–0:12 | Animado | Roberto en la tiendita de Don Pepe, sin efectivo. Don Pepe: "Pura transferencia, jefe." Roberto mira su celular: menús, contraseñas, token. Cara de pánico. | Roberto: "¿Transfe… qué? Si yo nomás quiero mis tortillas." | — |
| 2 | 0:12–0:20 | Animado | Sofi en la cooperativa con el mismo problema: no tiene banco. | Sofi: "Y yo ni cuenta tengo." | Solo 15–21 % de las personas de 60+ paga en digital (ENIF) |
| 3 | 0:20–0:30 | Animado → logo | Laura aparece con su celular, como superheroína. | Voz: "Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco." | **AURA** |
| 4 | 0:30–0:45 | Real (laptop) | La caja de Don Pepe: se teclean $1.00, "Coop. escuela" → aparece el QR CoDi. | Voz: "Don Pepe cobra con AURA Negocios. El QR es un cobro CoDi real de pey." | Cobro CoDi real · pey |
| 5 | 0:45–1:00 | Real (cel de Sofi) | Sofi toca **Pagar**, escanea el QR; la app dice "Le pedimos a mamá…". La caja cambia a "Esperando al respaldo de Sofi". | Voz: "Sofi no tiene banco. Escanea y AURA le pide el pago a su mamá." | Caso 1 · escanear en caja |
| 6 | 1:00–1:15 | Real (mano + cel de Laura) | Llega la notificación CoDi al banco de Laura; ella aprueba. **Toma con otra cámara** (los bancos bloquean la grabación de pantalla). | Voz: "Laura aprueba con un toque, desde su propio banco." | Push CoDi → Laura aprueba |
| 7 | 1:15–1:30 | Real (pantalla dividida) | La caja: **"Pagado"**; Sofi: **"¡Mamá ya pagó!"**. | Voz: "pey avisa por webhook y los dos ven ¡Pagado!" | Webhook firmado → Pagado |
| 8 | 1:30–1:45 | Real (cel de Roberto) | Roberto le habla a AURA: "Pide mis tortillas a Don Pepe." AURA arma el pedido (tortillas $24, sale del catálogo) y pregunta "¿Lo pido?". | Voz: "Roberto ni escanea: lo pide con la voz. Un asistente compra por MCP en la tienda de Don Pepe." | Caso 2 · pedido por voz (MCP) |
| 9 | 1:45–2:05 | Real | Roberto: "Sí." → Laura aprueba otra vez → "Tu pedido está pagado". | Voz: "La IA nunca decide el dinero: solo crea el pedido. El que paga es Laura." | El modelo no toca el dinero |
| 10 | 2:05–2:25 | Real (laptop) | Panel de Laura: las reglas de Sofi ($100 al día, $60 máximo, solo Don Pepe) y el historial con el `transactionId` y `PAGADO`. | Voz: "Laura pone las reglas. Lo que pasa de ahí le pide permiso." | Reglas del respaldo · transactionId |
| 11 | 2:25–2:40 | Real (laptop/iPhone) | AURA Negocios: el negocio abre su caja en cualquier navegador, también en iPhone. | Voz: "Cualquier negocio cobra desde el navegador, sin terminal." | Multi-negocio · web |
| 12 | 2:40–2:50 | Animado | Roberto con su bolsa de tortillas, Sofi con su torta; Laura les guiña desde la oficina. | Roberto: "Un toque… ¡y AURA hace el resto!" | **Un toque. AURA hace el resto.** |

Montos: en la demo real usamos de $0.01 a $1.00 (`demo_data`). Si los $45 de la historia no cuadran con lo que se ve, el subtítulo dice el monto real.

## Grabación real (orden del rodaje)
Antes de empezar: `GET /health` del deploy, correr `seed_demo.py` contra el deploy y abrir las pestañas que imprime (caja, tienda y panel).

1. **Cel de Sofi (APK), por USB:** depuración USB activada. Claude lo maneja con `adb shell input` y graba con `adb shell screenrecord --size 720x1600 /sdcard/escenaN.mp4` (máximo 3 min por clip), y luego `adb pull`.
2. **Laptop (caja, panel, tienda):** grabar con Win+Alt+R (Xbox Game Bar) o OBS, ventana del navegador al 125 %.
3. **Cel de Laura (banco):** lo opera una persona. Claude no toca apps de banco ni aprueba pagos. Se filma con otro celular: la mano, la notificación y el botón de aprobar, sin que se vea el saldo.
4. **Voz de Roberto:** la dice alguien del equipo en vivo. El micrófono tiene que oír a una persona.
5. Grabar las escenas 4–7 en una sola corrida (es un cobro), y luego las 8–9 en otra. Si una falla, se repite solo esa corrida.
6. Guardar `saleId` y `transactionId` de cada corrida para el subtítulo de la escena 10.

## Tomas animadas (escenas 1–3 y 12)
- **Opción rápida (la que da tiempo hoy):** imágenes 3D estilo caricatura de los 4 personajes, generadas con IA, más movimiento en el editor (zoom, sacudida, burbujas de texto) y voces del equipo. Unos 30 min.
- **Opción del tutorial (Diego Cabrera 22):** Claude Code instala Blender, lo opera con una skill y genera las voces con ElevenLabs (API key de la cuenta del equipo). El autor dice que cada video le tardó entre 20 y 50 min. Aquí faltan Blender, la cuenta de ElevenLabs y su clave, y la skill es un zip de terceros que habría que revisar antes de usarla. Con el freeze a las 20:30 no da tiempo; queda para después.
- Prompt base de personaje (para cualquier generador): "personaje 3D estilo caricatura animada, colores cálidos, fondo de tiendita mexicana, iluminación suave, cuerpo completo, expresión exagerada y graciosa: {descripción de la tabla de personajes}".

## Edición (CapCut o Clipchamp)
1. Línea de tiempo con la escaleta. Cortes en los tiempos de la tabla; nada pasa de 2:59.
2. Subtítulos automáticos, revisados a mano (montos y nombres).
3. Música baja (librería del editor, sin derechos de terceros), y que baje aún más durante la voz.
4. Exportar en 1080p y subir a YouTube como **no listado**. Pegar la URL en `docs/entrega/descripcion.md` (Enlaces).
5. Verlo completo una vez en otro dispositivo antes de entregarlo.

## Riesgos conocidos
- **El QR de la caja no se dibuja con un cobro real de pey:** el QR de pey mide unos 470 caracteres y `static/caja/qr.js` solo llega a la versión 10 (≈ 270). Hay que arreglarlo en una tarea aparte, fuera de las rutas de PAY-030. Mientras tanto, para grabar, el QR se puede generar en la laptop desde el `qrString` del cobro.
- Homologación de Banxico (14 dic): ya no se pueden editar los datos del beneficiario en un push CoDi. Antes de grabar, confirmar con un cobro de $0.01 que el flujo llega a `PAGADO`.
- Render gratis: el estado vive en memoria. Si el servidor se reinicia, hay que volver a correr el seed.
