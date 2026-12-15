# Plan · rediseño Halo + Medidor (wave 5, 2026-12-15)

Tareas que siguen al rediseño de la rama `feat/rediseno-identidad` (commit `9fe4b43`). Diseño de referencia:
`web/DESIGN.md` (§Dirección Halo y §Medidor), `docs/design/variaciones-halo.html` (variación 2 y set de íconos).
Publicar en claims (lo corre un humano): `UAK_HUMAN=<tu-nombre> bash .uak/bin/uak plan docs/design/plan-rediseno.md`.
Todas dependen de que esa rama esté en `main` (`git merge` de `feat/rediseno-identidad`) antes de `wt new`.
Freeze: 2026-12-15 17:59 CDMX. Orden sugerido: PAY-045 y PAY-048 primero (web, se prueban aquí); PAY-046 y
PAY-047 necesitan JDK y Android SDK.

## PAY-045 · Pay: "te quedan $X hoy" con el halo medidor

- **Type:** feature
- **Priority:** P1
- **Estimate:** 45 min
- **Rubric / Spec:** C2, C4 · `web/DESIGN.md` §Medidor (pendiente "te quedan $X hoy")
- **Depends on:** None
- **Uses contract:** None
- **Reads:** server/app/payments/circle.py#listar, server/app/payments/rules.py#get_regla, server/app/payments/rules.py#gastado_hoy, server/app/static/aura/aura.js
- **Paths:** server/app/routers/limite.py, server/tests/test_limite.py, server/app/static/pagar/index.html, docs/contract/api.md
- **Freeze-Allowed:** no
- **Tests:** test_limite_con_regla_da_disponible, test_limite_sin_regla_da_null, test_limite_sin_respaldo_verificado_404, test_limite_resta_lo_pagado_hoy
- **Acceptance:**
  - `GET /api/pay/limite/{usuario}` (router nuevo, se descubre solo) responde, para el primer respaldo `VERIFICADO` de `circle.listar`: `{"respaldo": nombre, "limiteDiario": float|null, "gastadoHoy": float, "disponible": float|null}`. `disponible = max(0, limiteDiario - gastadoHoy)`; sin límite, `limiteDiario` y `disponible` son `null`. Sin respaldo verificado: 404.
  - El endpoint no expone celular ni historial (solo esos cuatro campos). Documentado en `docs/contract/api.md`.
  - En `pagar`, si hay `limiteDiario`: arriba de la hoja de acciones se ve el medidor circular (`<div class="medidor">` + `AuraUI.medir(el, disponible/limiteDiario)`) con "Te quedan hoy · **$415** · de $500". Sin límite o si la llamada falla: no se dibuja nada (nunca un número inventado). Reemplaza la línea "X te respalda" por el medidor + el nombre.
  - Tras un pago `PAGADO`, el texto de pagado agrega "Te quedan $X hoy" volviendo a pedir el endpoint.
  - Capturas a 390 y 1280 px en `.uak-shots/PAY-045/` y `design-critic` SHIP.
- **Verify:** `cd server && python -m pytest -q tests/test_limite.py tests/test_rules.py tests/test_circle.py`
- **Next step:** `test_limite.py` con `circle` y `rules` en memoria; ver rojo con `uak red PAY-045`.

## PAY-046 · Android: emojis del modo Simple → íconos vectoriales

- **Type:** feature
- **Priority:** P1
- **Estimate:** 75 min
- **Rubric / Spec:** C4 · decisión del equipo 2026-12-15 "ningún emoji, todo con íconos" · set de íconos en `docs/design/variaciones-halo.html` (#ico)
- **Depends on:** None
- **Uses contract:** None
- **Reads:** app/src/main/java/com/aura/mvp/engine/simple/SimplifyPrompt.kt
- **Paths:** app/src/main/java/com/aura/mvp/engine/simple/SimpleIcons.kt, app/src/main/java/com/aura/mvp/ui/simple/SimpleComponents.kt, app/src/main/java/com/aura/mvp/ui/simple/SimpleScreenContent.kt, app/src/main/java/com/aura/mvp/presentation/AssistantOptions.kt, app/src/main/java/com/aura/mvp/presentation/MainActivity.kt, app/src/main/res/drawable/, app/src/test/java/com/aura/mvp/engine/simple/SimpleIconsTest.kt, app/src/test/java/com/aura/mvp/engine/simple/SimplifyPromptTest.kt
- **Freeze-Allowed:** no
- **Tests:** cadaClaveDelCatalogoTieneIcono, iconoDesconocidoUsaElGenerico, ningunTextoVisibleLlevaEmoji
- **Acceptance:**
  - Una sola tarea a propósito: los 6 archivos cambian el mismo contrato (`SimpleIcons` de emoji a drawable) y se rompen entre sí si se parten.
  - Usa `KEYS_FOR_PROMPT` tal cual: las claves no cambian.
  - `SimpleIcons.CATALOG` pasa de `clave → emoji` a `clave → @DrawableRes` (vector drawables `ic_simple_<clave>.xml` en `res/drawable/`, trazo 2.2 en rejilla de 24, puntas redondas, como el set web). Mismas claves: el prompt y el validador no cambian. `DEFAULT_OPTION`, `DEFAULT_SCREEN` y `HELP` también son drawables.
  - `SimpleComponents` y `SimpleScreenContent` dibujan `Icon(painterResource(...), contentDescription = null, tint = color del texto)` donde hoy hay `Text(emoji)`; el texto al lado sigue diciendo la acción.
  - Las palomitas de texto (`"✓ "`) de `AssistantOptions.kt` y `MainActivity.kt` pasan a un ícono `ic_check` + la palabra ("Seleccionada", "Activado").
  - `SimplifyPromptTest` líneas 185–186 comparan emojis: cambiar esas aserciones necesita que un humano autorice el cambio de pruebas (read: `uak allow PAY-046 --tests`) antes de `done`.
  - Prueba nueva que recorre los textos visibles del paquete `presentation` y `ui/simple` y falla si encuentra un carácter en los rangos de emoji (U+1F000–1FAFF, U+2600–27BF, U+FE0F).
  - Compilado y probado en teléfono o emulador: captura de una pantalla del modo Simple con íconos en `.uak-shots/PAY-046/`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.engine.simple.*" --tests "com.aura.mvp.presentation.*"`
- **Next step:** `SimpleIconsTest` con las tres pruebas en rojo; luego los 47 vectores (sacar los trazos del set web y completar los que falten).

## PAY-047 · Android: identidad Halo + Medidor en las pantallas de pagos

- **Type:** feature
- **Priority:** P1
- **Estimate:** 90 min
- **Rubric / Spec:** C4 · `web/DESIGN.md` §Dirección Halo, §Medidor y §Paleta · `docs/design/variaciones-halo.html` variación 2
- **Depends on:** PAY-048
- **Uses contract:** None
- **Reads:** server/app/static/aura/aura.css
- **Paths:** app/src/main/java/com/aura/mvp/presentation/theme/Brand.kt, app/src/main/java/com/aura/mvp/payments/ui/halo/, app/src/main/res/font/, app/src/main/java/com/aura/mvp/payments/ui/PayScreen.kt, app/src/main/java/com/aura/mvp/payments/charge/ChargeScreen.kt, app/src/main/java/com/aura/mvp/payments/order/OrderScreen.kt, app/src/test/java/com/aura/mvp/payments/ui/halo/
- **Freeze-Allowed:** no
- **Tests:** pasosMarcaHechoActualYPendiente, medidorRecortaFraccionEntreCeroYUno, brandContrasteAAA
- **Acceptance:**
  - Una sola tarea a propósito: es la misma identidad aplicada a las tres pantallas de pagos con componentes compartidos; partirla deja pantallas con dos estilos.
  - `res/font/` con Fraunces y Atkinson Hyperlegible (los mismos .woff2/.ttf OFL que trae PAY-048, con su licencia); `Brand.kt` expone `AuraType` (títulos y montos en Fraunces con cifras tabulares, texto en Atkinson) además de los colores, que ya están en Halo.
  - Componentes en `payments/ui/halo/`: `HaloPasos(labels, actual)` (palomita = hecho, reloj = ahora, número = falta; descripción accesible "(hecho)/(ahora)"), `HaloMedidor(fraccion, forma = Circulo|Cuadro)` y `HaloPagado` (anillo que se cierra con palomita; sin animación si el sistema pide menos movimiento).
  - `PayScreen` (pagar): saludo por nombre, pasos Escanear · Respaldo · Listo, botón Pagar abajo en la zona del pulgar. `ChargeScreen` (cobrar): pasos Monto · Cobro · Pagado, medidor cuadrado con el tiempo que le queda al cobro si la API da `expira`. `OrderScreen`: mismos pasos y anillo de pagado.
  - Sin emojis en estas pantallas; íconos vectoriales (ver PAY-046).
  - Prueba unitaria de contraste: cada par texto/fondo de `AuraBrand` ≥ 7:1 (fórmula WCAG 2.x).
  - Capturas de las tres pantallas en teléfono o emulador en `.uak-shots/PAY-047/`.
- **Verify:** `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.*"`
- **Next step:** pruebas de `HaloPasos` y del contraste de `AuraBrand`; luego los componentes.

## PAY-048 · Web: fuentes servidas desde el propio servidor (sin Google Fonts)

- **Type:** feature
- **Priority:** P1
- **Estimate:** 25 min
- **Rubric / Spec:** C3, C4 · `web/DESIGN.md` §Dirección Halo ("pendiente: servirlas desde `static/aura/fonts/`")
- **Depends on:** None
- **Uses contract:** None
- **Paths:** server/app/static/aura/fonts/, server/app/static/aura/aura.css, server/app/static/negocio/sw.js, server/tests/test_static_fonts.py, web/DESIGN.md
- **Freeze-Allowed:** yes
- **Tests:** test_css_no_usa_google_fonts, test_fuentes_existen_y_pesan_menos_de_200kb, test_licencia_ofl_incluida
- **Acceptance:**
  - Descargar los archivos necesita OK humano (read: `uak decision`): Fraunces (500, 600, 500 itálica) y Atkinson Hyperlegible (400, 700) en `.woff2` con subconjunto latino, más la licencia OFL de cada una, en `server/app/static/aura/fonts/`.
  - `aura.css` usa `@font-face` locales con `font-display: swap` y quita el `@import` de Google Fonts (que bloquea el primer pintado). Las pilas de respaldo (Georgia / system-ui) se quedan.
  - El service worker de `negocio` precarga las fuentes; sube la versión de caché.
  - Probado sin red (DevTools offline) después de una visita: las pantallas siguen en Fraunces/Atkinson. Capturas en `.uak-shots/PAY-048/`.
  - `web/DESIGN.md` deja de decir "pendiente" en tipografía.
- **Verify:** `cd server && python -m pytest -q tests/test_static_fonts.py tests/test_caja.py tests/test_negocio_web.py`
- **Next step:** pedir el OK para descargar las fuentes; mientras, escribir `test_static_fonts.py` en rojo.

## PAY-049 · QA visual del rediseño: capturas en los 4 niveles + design-critic

- **Type:** integration
- **Priority:** P1
- **Estimate:** 40 min
- **Rubric / Spec:** C4 · `web/DESIGN.md` §Sin verificar
- **Depends on:** PAY-045, PAY-048
- **Uses contract:** None
- **Paths:** .uak-shots/PAY-049/, server/tests/e2e/test_rediseno_capturas.py, web/DESIGN.md
- **Freeze-Allowed:** yes
- **Tests:** test_capturas_cinco_pantallas_cuatro_niveles
- **Acceptance:**
  - Instalar Playwright para Python en el venv del servidor (dependencia de pruebas: pedir OK humano antes, read: `uak decision`).
  - Playwright (movimiento reducido) contra el servidor real con datos de demo: `pagar`, `tienda`, `panel`, `caja`, `negocio` en Normal, Letra grande, Alto contraste y Sencilla, en claro y oscuro, a 390 px y 1280 px; estados de la caja (cobrar con QR, esperando, pagado, vencido). Las capturas van a `.uak-shots/PAY-049/`.
  - Comprobado en las capturas: QR ≥ 280 px y sin recorte; ningún texto bajo 20 px; ningún emoji; nada de scroll horizontal (`scrollWidth == innerWidth`).
  - `design-critic` contra `web/DESIGN.md` devuelve `VERDICT: SHIP`; lo que pida se arregla aquí o queda como `followup`.
  - `web/DESIGN.md` §Sin verificar queda al día con lo que sí se probó.
- **Verify:** `cd server && python -m pytest -q tests/e2e/test_rediseno_capturas.py`
- **Next step:** script de Playwright que recorre las pantallas con `?nivel=` y simula los estados con datos de demo.
