# DESIGN · AURA Pay y AURA Negocios

Sustituye al DESIGN provisional (PAY-002). Fuente: `server/app/static/aura/aura.css` (web) y
`app/.../presentation/theme/Brand.kt` (Android, espejo; si cambias uno, cambia el otro).

## Idea
Una raíz común y dos caras. **Raíz AURA:** fondo cálido, tinta casi negra, un halo de dos arcos con un punto (el
isotipo), texto grande, botones enormes y español claro. **Cara por app:** acento y forma propios, para distinguirlas
de un vistazo (también con daltonismo: la forma cambia, no solo el color).

| | **AURA Pay** (quien paga) | **AURA Negocios** (quien cobra) |
|---|---|---|
| Quién | Adulto mayor y su respaldo familiar | Dueño de tienda, caja |
| Tono | Cálido, tranquilo, de confianza | Directo, rápido, de mostrador |
| Acento | Verde azulado `#0B5563` (texto blanco 8.4:1) | Mostaza `#FFB703` (texto `#1B1200` 10.6:1) |
| Forma | Botones tipo pastilla, tarjetas de 28 px | Esquinas de 12 px, borde de 3 px y sombra dura (ticket) |
| Isotipo | Halo en **círculo** | Halo en **cuadro** redondeado |
| Pantallas | `pagar`, `tienda`, `panel` (+ Android: pagar, pedir) | `caja`, `negocio` (+ Android: cobrar) |

Nombres: **AURA Pay** y **AURA Negocios** (decisión del equipo; el nombre del producto madre sigue en IDEA.md).
El isotipo es provisional (SVG en `aura.js`); si llega un logo definitivo, solo cambia esa constante y los íconos PWA.

## Niveles de visualización (`html[data-nivel]`)
Selector visible al pie de cada pantalla (`Normal · Letra grande · Alto contraste`), recordado en `localStorage`
(`aura.nivel`), forzable con `?nivel=grande`. Con `prefers-contrast: more` arranca en Alto contraste.

| Nivel | Para quién | Cambia |
|---|---|---|
| `estandar` | Usuario cómodo con el celular | Texto 20 px, botones 72 px |
| `grande` | Baja visión, temblor, poca práctica | Texto 26 px, botones 96 px, más aire; cifras y estados escalan con el texto |
| `contraste` | Cataratas, mucha luz, baja visión severa | Blanco/negro puros (o negro/blanco en oscuro), bordes de 3 px, sin tintes |

En Android el equivalente es el tamaño de letra y el contraste del sistema (las pantallas ya escalan con `sp`).

## Reglas (se conservan)
- Texto normal ≥ 20 px; cifras y estados ≥ 48 px. Botones, campos y tarjetas ≥ 72 px de alto.
- **Contraste ≥ 7:1 (WCAG AAA)** en todo texto, en los tres niveles y en claro/oscuro (medido con la fórmula WCAG 2.x).
- El estado nunca depende solo del color: texto + ícono (`⚠` error, `✓` bien, `⏳` espera, `✓` en el nivel elegido).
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
| `bg` | `#FBF8F1` | `#0F1B1E` | `#FFF9EC` | `#1A1408` |
| `card` | `#FFFFFF` | `#16282C` | `#FFFFFF` | `#251D0E` |
| `ink` | `#1B1B1F` | `#F2F0EA` | `#1B1B1F` | `#F6F0E2` |
| `muted` | `#4A4A52` 8.3:1 | `#B5BDBF` 9.2:1 | `#4A4A52` 8.4:1 | `#BDB6A6` 9.1:1 |
| `accent` / `on-accent` | `#0B5563` / `#FFF` 8.4:1 | `#7FD6E3` / `#06262B` 9.6:1 | `#FFB703` / `#1B1200` 10.6:1 | `#FFC53D` / `#1A1100` 11.8:1 |
| `link` | `#0B5563` 7.9:1 | `#7FD6E3` | `#7A3E00` 7.9:1 | `#FFC53D` |
| `help` | `#9E0F24` 7.8:1 | `#FF9AA6` 7.6:1 | `#9E0F24` 7.9:1 | `#FF9AA6` 8.3:1 |
| `ok` / `on-ok` | `#0B5D2A` / `#FFF` 8.0:1 | `#7EE2A0` / `#06210F` 10.8:1 | igual que Pay claro | igual que Pay oscuro |
| `pressed` (halo de foco) | `#FFD23F` | `#FFD23F` | `#FFD23F` | `#FFD23F` |

`soft` (`#D9EEF0`/`#FFF1CC`) es solo superficie decorativa con `ink`; nunca lleva texto de color de acento
(Pay `accent` sobre `soft` da 7.0:1, justo en el límite).

## Estados de la caja (Negocios)
1. **Cobro:** monto grande y QR al centro (≥ 280 × 280 px, margen blanco de 4 módulos).
2. **"Esperando al respaldo de <nombre>…"**: el QR **se oculta**; texto ≥ 48 px con `⏳`.
3. **"¡Pagado!"**: fondo `ok`, texto ≥ 96 px (estándar), monto y `transactionId` abajo.
4. **Vencido / por conciliar:** texto `help` con `⚠` y la acción "Cobrar otra vez".

## Panel del respaldo (Pay)
Una columna (≤ 640 px), tarjetas ≥ 72 px: respaldos y su estado, reglas (límite diario, máximo por pago, comercios,
horario) e historial con `transactionId`.

## Sin verificar
Probado solo con cálculo de contraste y lectura de código. Falta: capturas en navegador de los tres niveles en las
cinco pantallas, y compilar/probar Android en teléfono (no hay SDK ni teléfono en esta máquina).
