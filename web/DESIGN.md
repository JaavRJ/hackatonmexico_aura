# DESIGN · AURA Pay y AURA Negocios

Sustituye al DESIGN provisional (PAY-002). Fuente: `server/app/static/aura/aura.css` (web) y
`app/.../presentation/theme/Brand.kt` (Android, espejo; si cambias uno, cambia el otro).

## Dirección: Halo (elegida el 2026-12-15)
Tablero de exploración con las tres direcciones (Halo, Mercado, Señal): `docs/design/direcciones.html`.
`docs/design/mockup-aura.html` quedó **reemplazado**: muestra la identidad anterior; la referencia visual es la columna A
del tablero y las pantallas reales.
**Halo:** serena, cálida, de confianza. El isotipo deja de ser un logo chico y cuenta el pago:
- **Tipografía:** *Fraunces* (serif suave) en títulos, saludos y montos, con cifras tabulares; *Atkinson Hyperlegible*
  (Braille Institute, hecha para baja visión) en todo el texto. Se sirven desde el propio servidor
  (`static/aura/fonts/`, `.woff2` latino con licencia OFL, `font-display: swap`; las precarga el service worker de
  `negocio`), con respaldo a Georgia / fuente del sistema. Sin Google Fonts: funcionan sin red.
- **Motivo:** el halo grande, recortado a la derecha de la franja de la marca (opacidad 22–26 %). **Nunca detrás de
  texto:** medido, sobre el halo el `muted` de Pay baja a 6.5:1. Se apaga en Alto contraste y Sencilla. **Esperando:** el halo abierto gira (quieto con `prefers-reduced-motion`). **¡Pagado!:** el halo
  se cierra en un anillo completo con palomita.
- **Pay:** saluda por nombre ("Hola, *Doña Lupe*") cuando ya lo conoce; botón Pagar con ícono de QR y canto inferior.
- **Negocios:** el cobro es un **ticket de mostrador**: tarjeta con borde de 3 px, muescas laterales y perforado punteado
  entre monto y concepto; monto en serif grande. Botones con sombra dura que "se hunden" al tocarlos.
- **Panel:** cada respaldo se encabeza con su inicial en un círculo (eco del isotipo).

### Variación elegida: Medidor (2026-12-15)
Tablero de variaciones: `docs/design/variaciones-halo.html` (Base, **Medidor**, Noche, Barro + set de íconos).
- **Pasos con ícono** (`ol.pasos`, `AuraUI.pasos`): palomita = hecho, reloj = ahora, número = falta; texto ≥ 20 px y
  `aria-current="step"`. Pay: Escanear · Respaldo · Listo. Caja/Negocio: Monto · Cobro · Pagado. Se ocultan en Sencilla.
- **El halo mide un dato real** (`.medidor`, `AuraUI.medir`): en la caja, el cuadro se vacía con el tiempo que le queda
  al cobro (`expira` del servidor) y dice "Vence en m:ss". Nunca se dibuja un número que el servidor no dio.
- **Hoja de acciones en Pay:** el bloque de inicio sube desde abajo (zona del pulgar) con "<Nombre> te respalda"
  (ícono de escudo), leído de `/api/circle/{usuario}`; si no hay respaldo verificado, no se muestra.
- **Te quedan hoy (Pay):** con respaldo verificado y límite diario, `pagar` muestra el halo lleno en proporción a lo
  disponible, con "$415.00 de $500.00" leído de `/api/pay/limite/{usuario}`; sin esos datos no se dibuja.

## Idea
Una raíz común y dos caras. **Raíz AURA:** fondo cálido, tinta casi negra, un halo de dos arcos con un punto (el
isotipo), texto grande, botones enormes y español claro. **Cara por app:** acento y forma propios, para distinguirlas
de un vistazo (también con daltonismo: la forma cambia, no solo el color).

| | **AURA Pay** (quien paga) | **AURA Negocios** (quien cobra) |
|---|---|---|
| Quién | Adulto mayor y su respaldo familiar | Dueño de tienda, caja |
| Tono | Cálido, tranquilo, de confianza | Directo, rápido, de mostrador |
| Acento | Verde azulado profundo `#0A4752` (texto blanco 10.3:1) | Mostaza `#F2AE00` (texto `#1A1300` 9.5:1) |
| Forma | Botones tipo pastilla, tarjetas de 28 px | Esquinas de 14 px, borde de 3 px y sombra dura de 5 px (ticket) |
| Isotipo | Halo en **círculo** | Halo en **cuadro** redondeado |
| Pantallas | `pagar`, `tienda`, `panel` (+ Android: pagar, pedir) | `caja`, `negocio` (+ Android: cobrar) |

Nombres: **AURA Pay** y **AURA Negocios** (decisión del equipo; el nombre del producto madre sigue en IDEA.md).
El isotipo es provisional (SVG en `aura.js`); si llega un logo definitivo, solo cambia esa constante y los íconos PWA.

## Pantallas: receta y protagonista
El protagonista es lo más grande de la pantalla y debe verse sin desplazarse (390×844 y 1280×720).

| Pantalla | Receta (de arriba abajo) | Protagonista | Acción principal |
|---|---|---|---|
| `pagar` | Saludo, pasos, hoja de acciones | Botón Pagar (inicio); estado (esperando, pagado) | Pagar |
| `tienda` | Título, catálogo, carrito, total | Total y, al pagar, el QR | Pagar con CoDi |
| `panel` | Una tarjeta por respaldado: reglas e historial | Las reglas | Guardar reglas |
| `caja` | Título, pasos, ticket | Monto y QR; después, el estado | Cobrar / Cobrar otra vez |
| `negocio` | Igual que `caja`, con el nombre del negocio | Monto y QR | Cobrar / Cobrar otra vez |

## Niveles de visualización (`html[data-nivel]`)
Botón "Ajustes de pantalla" al pie de cada pantalla, con vista previa (`Normal · Letra grande · Alto contraste · Pantalla sencilla`), recordado en `localStorage`
(`aura.nivel`), forzable con `?nivel=grande`. Con `prefers-contrast: more` arranca en Alto contraste.

| Nivel | Para quién | Cambia |
|---|---|---|
| `estandar` | Usuario cómodo con el celular | Texto 20 px, botones 72 px |
| `grande` | Baja visión, temblor, poca práctica | Texto 26 px, botones 96 px, más aire; cifras y estados escalan con el texto |
| `contraste` | Cataratas, mucha luz, baja visión severa | Blanco/negro puros (o negro/blanco en oscuro), bordes de 3 px, sin tintes ni halo de fondo |
| `simple` | Poca práctica, se abruma con opciones | Texto 28 px, botones 104 px; oculta lo marcado `.opc` y el halo de fondo |

En Android el equivalente es el tamaño de letra y el contraste del sistema (las pantallas ya escalan con `sp`).

## Reglas (se conservan)
- Texto normal ≥ 20 px; cifras y estados ≥ 48 px. Botones, campos y tarjetas ≥ 72 px de alto.
- **Contraste ≥ 7:1 (WCAG AAA)** en todo texto, en los tres niveles y en claro/oscuro (medido con la fórmula WCAG 2.x).
- El estado nunca depende solo del color: texto + ícono (ícono SVG de triángulo en error, palomita en bien, halo abierto en espera, anillo cerrado en pagado).
  **Sin emojis:** todo ícono es SVG de trazo (`currentColor`); set de referencia en `docs/design/variaciones-halo.html`.
- Foco visible: anillo de 4 px de tinta + halo amarillo de 8 px.
- `prefers-reduced-motion`: sin animación; solo cambia el texto.
- Español claro y sin jerga ("Esperando a Laura…").

## Heurísticas de Nielsen, cómo se cumplen
1. **Visibilidad del estado:** cada fase de la caja y del pago tiene texto grande + ícono (esperando, pagado, vencido).
2. **Lenguaje del usuario:** "Cobrar", "Pagar", "Escribir el código"; nada de "Pending".
3. **Control y libertad:** cada pantalla tiene salida ("Cancelar", "Volver", "Cobrar otra vez"); el nivel se cambia sin perder datos.
4. **Consistencia:** una sola hoja de estilos para web y la misma marca en Android; mismo botón principal siempre abajo.
5. **Prevención de errores:** el QR se oculta mientras espera al respaldo (evita doble pago); botón deshabilitado con borde punteado + texto.
6. **Reconocer antes que recordar:** montos y nombres a la vista; sin menús escondidos.
7. **Flexibilidad:** tres niveles de visualización; voz en Android.
8. **Minimalismo:** una acción principal por pantalla.
9. **Recuperación de errores:** mensajes que dicen qué pasó y qué hacer ("Sin conexión.", "El cobro venció.").
10. **Ayuda:** texto de apoyo bajo cada acción; tutorial en Android.

## Paleta (tokens `--*`)
| Token | Pay claro | Pay oscuro | Negocios claro | Negocios oscuro |
|---|---|---|---|---|
| `bg` | `#F4EEE3` | `#0F1B1E` | `#FBF1D9` | `#1A1408` |
| `card` | `#FFFDF8` | `#16282C` | `#FFFDF6` | `#251D0E` |
| `ink` | `#15171C` 15.5:1 | `#F2F0EA` | `#1A1509` 16.2:1 | `#F6F0E2` |
| `muted` | `#44464E` 8.2:1 | `#B5BDBF` 9.2:1 | `#4A4232` 8.8:1 | `#BDB6A6` 9.1:1 |
| `accent` / `on-accent` | `#0A4752` / `#FFF` 10.3:1 | `#7FD6E3` / `#06262B` 9.6:1 | `#F2AE00` / `#1A1300` 9.5:1 | `#FFC53D` / `#1A1100` 11.8:1 |
| `link` | `#0A4752` 8.9:1 | `#7FD6E3` | `#7A3E00` 7.4:1 | `#FFC53D` |
| `help` | `#9E0F24` 7.1:1 | `#FF9AA6` 7.6:1 | `#9E0F24` 7.3:1 | `#FF9AA6` 8.3:1 |
| `ok` / `on-ok` | `#0A5527` / `#FFF` 9.0:1 (sobre `bg` 7.8:1) | `#7EE2A0` / `#06210F` 10.8:1 | igual que Pay claro | igual que Pay oscuro |
| `pressed` (halo de foco) | `#FFD23F` | `#FFD23F` | `#FFD23F` | `#FFD23F` |

`soft` (`#DCE8E5`/`#FFE7A3`) es superficie con `ink` (≥ 14:1); Pay `accent` sobre `soft` da 8.2:1.

## Estados de la caja (Negocios)
1. **Cobro:** monto grande y QR al centro (≥ 280 × 280 px, margen blanco de 4 módulos).
2. **"Esperando al respaldo de <nombre>…"**: el QR **se oculta**; quedan el medidor cuadrado con el monto y "Vence en
   m:ss" y el texto a 48 px o más (48 estándar, 56 Sencilla).
3. **"¡Pagado!"**: fondo `ok`, anillo cerrado y texto grande (caja: 51 px a 390 y 68 px a 1280 en estándar; hasta 95 px
   en Sencilla), con el monto y quién pagó.
4. **Vencido / por conciliar:** texto `help` con ícono de aviso (SVG) y la acción "Cobrar otra vez".

## Panel del respaldo (Pay)
Una columna (≤ 640 px), tarjetas ≥ 72 px: respaldos y su estado, reglas (límite diario, máximo por pago, comercios,
horario) e historial con `transactionId`.

## Sin verificar
Verificado el 2026-12-15 (PAY-049) con `server/tests/e2e/test_rediseno_capturas.py`: la app real (FastAPI) con datos
de demo y FakePey, en Edge sin ventana manejado por CDP (no Playwright) y con movimiento reducido.
- `pagar` (inicio, esperando, pagado), `tienda` (catálogo, QR), `panel`, `caja` (formulario, QR, esperando, pagado,
  vencido) y `negocio` (formulario, QR), en los 4 niveles, claro y oscuro, a 390 y 1280 px (208 capturas).
- En todas: sin scroll horizontal, sin emojis y sin texto menor de 20 px.
- QR: 306–316 px en `caja` y `tienda`, 328–414 px en `negocio`; sin recorte a los lados (la prueba no mide si cabe sin
  desplazarse: ver Falta).
- Contraste: calculado antes con la fórmula WCAG 2.x (también mezclado con el halo); la prueba no lo vuelve a medir.

Falta (lo de pantallas quedó como tareas PAY-050 a PAY-053):
- Escritorio (1280): las pantallas siguen en una columna de 640 px; no hay diseño de escritorio.
- Brechas contra estas reglas (pantallas fuera de PAY-049): en `pagar`, "Esperando a …" mide 36 px (estándar) y la cifra
  de "Te quedan hoy" 38 px, bajo los 48 px pedidos; `pagado` de `pagar` muestra el id del comercio (`don-pepe`) en vez
  del nombre; `panel` muestra el estado como `VERIFICADO`; en Sencilla a 390 px los textos de estado parten en 4 a 6 líneas.
- En `negocio` a 1280×720 el QR queda cortado por el borde inferior (termina hacia los 773 px; 865 en Letra grande).
- En `tienda` cada Agregar/Quitar es un botón relleno (9 en la vista); deberían ser de contorno.
- La etiqueta "Monto a cobrar" va en mayúsculas espaciadas (`aura.css`); debe ir en minúsculas normales.
- En `panel` en oscuro el ícono de reloj de Desde/Hasta casi no se ve (falta `color-scheme` por tema).
- Cámara y lector de QR, voz, foco con teclado y teléfono real; Android (se revisa en PAY-047).
