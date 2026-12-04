# Plan: AURA con modos (Simple y Neuro-Switch), Gemma 4 local y rutinas aprendidas

Creado: 18 de noviembre de 2026. Última actualización: 4 de diciembre de 2026.

> **¿Eres del equipo y vienes a trabajar?** Ve directo a la **§16** (cómo arrancar, cómo tomar una tarea y el tablero de tareas libres). Lo demás es contexto y el historial de lo que ya se hizo.
Rama de trabajo: `feat/modos-aura` (sale de `fix/resultados-interfaz`, commit `ce8a24c`); `main` incluye esta integración desde el 4 dic 2026.
Origen: *Proyecto 2: Definición de propuestas con Design Thinking* (AURA Lab, IHC 6BM2).

## 0. Estado actual (4 dic 2026)

| Fase | Estado | Evidencia |
| --- | --- | --- |
| 0. Spikes | **Hecha con pendientes menores** (ver §13) | `docs/spikes/FASE0_*.md`, CSV en `docs/spikes/`, commits `868c736` y `325ed69` |
| Cadena de compilación | **Hecha** | AGP 8.13.2, Gradle 8.14.7, Kotlin 2.4.21 (`86bdbdd`) |
| 1. Arquitectura | **Olas A y B integradas; falta la prueba manual en el teléfono** (§12.4) | Contratos `befc6fc`; merges `a540f51` (A2), `fa2ee9e` (A3), `95349ee` (A1), `2c7a2fd` (B1), B2 (ver §12.2.2); 118 pruebas de `:app` en verde |
| 2. Gemma local | **Olas A y B integradas; falta la prueba en el teléfono** (§14.3) | Contratos `1e9b447`; merges A3 `f1beebc`, A1 `1fa83cc`, A2 `5a168b3`, B2 `e0b6b9d`, B1 `e4f7deb`; 228 pruebas de `:app` en verde |
| 5. Respuestas sugeridas | **Olas A y B integradas, con búsqueda de bugs; instalada en el POCO. Falta la prueba en el teléfono** (§15.4) | Contratos `49329ab`; merges A2 `ef4827d`, A3 `d3e7490`, A1 `2613169`, B2 `63bf035`, B1 `aeb05b5`, arreglos `5339fae`; 334 pruebas de `:app` en verde |
| 3. Rutinas | **Contratos listos; la firma de pantalla de T-31 ya está (la pidió la Fase 4); lo demás, libre** (§16.4) | `engine/contracts/Routines.kt`, falsos en `engine/fakes/RoutineFakes.kt`; 344 pruebas de `:app` en verde |
| 4. Modo Simple | **T-41 a T-45 hechas, rediseñadas con el demo «AURA Simple» (PR #1 a #5 en `main`) e integradas con los arreglos de `feat/modos-aura`; falta la prueba en el teléfono** (§16.5, «Resultado», «Rediseño» e «Integración») | `engine/simple/`, `modes/simple/`, `ui/simple/`; 530 pruebas de `:app` en verde, lint sin errores |
| 6. Neuro-Switch | **Desglosada en tareas para el equipo** (§16.6) | Base en `spike-gestos/` (clasificador y calibrador ya probados en JVM) |
| 7. Selector de modo y validación | **Desglosada** (§16.7); va al final | — |
| Pruebas en el teléfono de las Fases 1, 2 y 5 | **Pendientes; son las tareas más urgentes** (§16.3) | — |

Decisiones tomadas con los datos de la Fase 0:

1. **Gemma 4 E2B** es el modelo local por defecto. E4B queda sin medir (en el POCO X5 Pro no hubo espacio para descargarlo completo).
2. **Lo local solo hace tareas cortas** (intención y respuestas sugeridas). **Simplificar pantallas va a la nube** hasta que una versión ajustada del prompt baje de 8 s con ≥ 90 % de JSON válido en el teléfono.
3. **Gestos viables:** ~16 FPS y ~45 ms por cuadro en gama media; el umbral de falsos positivos se confirma con la prueba completa de 5 min (§13).
4. Los dos spikes se quedan en el repo como banco de pruebas; no se integran tal cual en `:app` (su lógica pura sí se reutiliza en las Fases 2 y 6).

Entorno: Android Studio 2026.2 con **Gradle JDK = 17** (`C:\Program Files\Java\jdk-17`); los `jbr-*` de Studio son JDK 25 y Gradle 8.14 no corre con él.

## 1. Objetivo

Convertir AURA en un **motor de accesibilidad con modos**. El motor (leer pantalla → decidir → validar → ejecutar) es el mismo; lo que cambia por persona es cómo se presenta la pantalla y cómo se dan las instrucciones.

| Modo | Persona | Entrada | Qué ve | Estado hoy |
| --- | --- | --- | --- | --- |
| Normal | Cualquiera | Voz o texto | La app tal cual | Existe |
| Simple | Don Roberto | Toca tarjetas grandes o voz | Interfaz nueva generada desde la pantalla | Hecho; falta teléfono |
| Neuro-Switch | Ricardo | 3 micro-gestos faciales | 3 tarjetas con acciones completas | Nuevo |

Además, en este upgrade:

- **Gemma 4 local** como modelo en el teléfono, con la nube como respaldo.
- **Rutinas aprendidas** ("skills"): repetir una tarea ya resuelta sin volver a razonar toda la pantalla.
- **Respuestas sugeridas** (idea 2 de Dylan): proponer 3 respuestas completas a un mensaje recibido.
- Un cambio de arquitectura para que todo lo anterior encaje (sección 8).

Fuera de alcance: ECO (es hardware y un proyecto aparte), detector de fraude, aviso a familiar y gesto de auxilio. Quedan anotados en el Roadmap.

## 2. Cómo funcionaba antes del upgrade (lo que se reutiliza)

> Punto de partida del 18 nov 2026. La Fase 1 ya resolvió los problemas 1 y 4; la arquitectura actual está en §8 y en el README.

- `AuraAccessibilityService` + `ScreenTreeSerializer`: leen la pantalla (máx. ~100 nodos) con identidad estable por `windowId` y ruta.
- `LocalIntentResolver`: comandos locales sin modelo (abrir app, linterna, Wi-Fi…).
- `LLMGateway`: Gemini/Groq por HTTP con *function calling*; `decideNextStep()` devuelve una `AgentAction` (`TapElement`, `TypeText`, `Scroll`, `GoalReached`, …).
- `SingleStepExecutor`: ciclo percepción-acción con `NavigationLoopGuard`, `CompletionEvidence`, `ConfirmationGate` y `FinalActionPolicy`.
- `ActionSandbox`: confirma pagos, borrados y envíos.
- `ConserjeOverlayService` (1 336 líneas): FAB, hoja inferior, banners y confirmaciones con Views.
- `TouchLockManager`: bloquea toques mientras AURA actúa.

Problemas que afectan al upgrade:

1. La interfaz está acoplada al ejecutor: el overlay llama directo a `SingleStepExecutor` y decide qué mostrar. No hay un punto donde "enchufar" otro modo.
2. Todo pasa por un modelo en la nube; la latencia de cada paso es de red.
3. Cada tarea repetida vuelve a leer y razonar todas las pantallas.
4. La FSM (`FSMController`) existe pero el flujo real no la usa.

## 3. Modo Simple: interfaz generativa

### Idea

AURA lee la pantalla de la app abierta, un modelo decide qué es lo importante y AURA dibuja **una pantalla nueva propia**: pocas tarjetas grandes, lenguaje cotidiano, alto contraste y siempre el mismo diseño, sin importar la app. Al tocar una tarjeta, AURA hace **la tarea completa** en la app original y muestra la respuesta en grande y en voz alta.

**Referencia visual y de comportamiento: el demo «AURA Simple»** (artefacto del equipo, 3 dic 2026): encabezado «🏦 Tu banco» con la insignia AURA, globo de voz negro con 🔊 («Estás en tu banco. ¿Qué quieres hacer?»), tarjetas blancas con borde negro grueso e ícono («💰 Ver cuánto dinero tengo», «📤 Mandar dinero (te pido confirmar)»), tarjeta roja «🆘 Pedir ayuda a mi familia» y «Ver la app normal» subrayado abajo. Al tocar «Ver cuánto dinero tengo», AURA navega y muestra «Tienes en tu cuenta $4,250» con «⬅ Regresar». Lo sensible abre una hoja «⚠️ Esto mueve tu dinero». Ejemplo del PDF: la app del banco con 40+ elementos se convierte en «Tu saldo $4,820», «Pagar un servicio», «Enviar dinero (te pido confirmar)», «Hablar con el banco».

El PDF propone que la simplificación se ajuste a la persona en tres grados. Los implementamos como una sola preferencia, «Qué tan simple»:

| Grado | Qué hace | Cuándo sirve |
| --- | --- | --- |
| Ligero | Muestra la app original y encima una barra con 3 atajos grandes generados | Persona que ya se ubica en la app |
| Tarjetas (predeterminado) | Tapa la app con la pantalla generada: datos clave + 3 a 5 tarjetas | Don Roberto |
| Guiado | Una sola pregunta a la vez, por voz y con 2 o 3 botones («¿Quieres ver tu saldo o pagar algo?») | Mayor dificultad cognitiva |

### Diseño técnico

1. **Contrato de salida del modelo** (nueva función/tool `present_simple_screen`):
   ```json
   {
     "titulo": "Mi Banco",
     "datos": [{"etiqueta": "Tu saldo", "valor": "$4,820", "nodo": "n12"}],
     "opciones": [
       {"texto": "Pagar un servicio", "objetivo": "pagar un servicio", "nodo": "n31", "sensible": false},
       {"texto": "Enviar dinero", "objetivo": "transferir dinero", "nodo": "n33", "sensible": true}
     ],
     "pregunta_guiada": "¿Quieres ver tu saldo o pagar algo?"
   }
   ```
   Cada opción necesita un botón real (`nodo`) y lleva la tarea completa (`objetivo`) que resuelve el ciclo normal (más adelante, una rutina aprendida).
2. **Validación antes de dibujar**: se descarta toda opción cuyo `nodo` no exista en el snapshot actual o no sea clicable; los `datos` deben aparecer textualmente en la pantalla (evita que el modelo invente un saldo).
3. **Catálogo fijo de componentes Compose** (`ui/simple/`; la lista vigente está en §16.5, «Rediseño»). Mismos tamaños (mín. 72 dp), tipografía y colores en todas las apps.
4. **Overlay a pantalla completa** con `ComposeView` en `TYPE_ACCESSIBILITY_OVERLAY` (requiere `ViewTreeLifecycleOwner` y `SavedStateRegistryOwner` propios del servicio).
5. **Caché por pantalla**: clave = paquete + firma estructural de la pantalla (ids de recurso y clases, sin textos variables). Si la firma ya se simplificó, se dibuja al instante y se refrescan solo los `datos`.
6. **Ejecución** (cambiada el 3 dic 2026, ver §16.5): tocar tarjeta → (si es sensible, hoja de confirmación en la ventana) → oculta el overlay → el `objetivo` va al motor como `Goal` (el modo Normal dibuja progreso, bloqueo, confirmaciones del motor y aclaraciones) → al terminar, AURA lee la pantalla a la que llegó y muestra la respuesta («Tienes en tu cuenta $4,820») con «Regresar» a las tarjetas. Lo sensible pasa además por `ActionSandbox` dentro del motor, como hoy.
7. **Voz**: cada tarjeta se lee al enfocarla; en grado Guiado, la respuesta por voz se compara con los textos de las opciones antes de llamar al modelo.

Pain points: PR1, PR2, PR3, PR4.

## 4. Modo Neuro-Switch: tres micro-gestos

### Idea

La cámara frontal detecta solo tres gestos (mirar a la izquierda, mirar a la derecha, abrir la boca o levantar las cejas). AURA lee la pantalla, el modelo propone **exactamente tres opciones** y un gesto ejecuta la secuencia completa (abrir chat, escribir, enviar) con la pantalla bloqueada a toques accidentales. La tercera opción siempre es «Más opciones / Pedir ayuda». Lo sensible se confirma con un segundo gesto.

### Diseño técnico

1. **Detección**: CameraX (`ImageAnalysis`, 320×240, ~15 fps) + MediaPipe Tasks Vision **Face Landmarker** con blendshapes (`eyeLookOutLeft/Right`, `eyeLookInLeft/Right`, `jawOpen`, `browInnerUp`). Todo en el teléfono.
2. **Servicio en primer plano con tipo `camera`** (`foregroundServiceType="camera"`, permiso `FOREGROUND_SERVICE_CAMERA`) para poder usar la cámara mientras la app de destino está al frente. Notificación persistente «AURA está mirando tus gestos».
3. **Clasificador calibrado por persona** (`GestureCalibrator`): asistente de calibración que pide cada gesto 3 veces y guarda umbral por blendshape; además, **tiempo mínimo de sostén** (p. ej. 600 ms, configurable) y **periodo refractario** tras cada disparo para evitar falsos positivos.
4. **Contrato del modelo** (`propose_three_options`): tres opciones, cada una con texto corto + objetivo completo («Responder: "Todo bien mamá, descansando"»). La tercera la fija AURA, no el modelo.
5. **Overlay**: tres tarjetas gigantes con el ícono del gesto (◄ mirar izquierda, mirar derecha ►, boca/cejas), alto contraste, sin necesidad de tocar.
6. **Ejecución**: con `TouchLockManager` activo; al terminar, aviso por voz («Listo, mensaje enviado») y vuelta a las tres opciones.
7. **Pausa segura**: un gesto largo (p. ej. ojos cerrados 2 s) pausa la detección; útil para descansar sin disparar nada.

Pain points: PN1, PN2, PN3 (PN4 queda con la opción fija de ayuda, sin llamada automática en esta fase).

## 5. Respuestas sugeridas

Cuando la pantalla es un chat (WhatsApp, Telegram, SMS) y el último mensaje es entrante, el modelo propone 3 respuestas completas con el contexto de los últimos mensajes visibles.

- En **Neuro-Switch** ocupan las tarjetas izquierda y derecha (la tercera sigue siendo «Más opciones»).
- En **Simple** aparecen como tarjetas «Responder: …» junto a «Escribir otra respuesta (por voz)».
- En **Normal** se ofrecen al decir «contéstale».
- El envío siempre pasa por `FinalActionPolicy` (confirmación salvo modo turbo).
- Es la tarea ideal para Gemma 4 local: texto corto, privado y sin red.

## 6. Gemma 4 en el teléfono

### Elección

- **Gemma 4 E2B** como modelo local predeterminado; **E4B** opcional en teléfonos con ≥ 8 GB de RAM, solo si mejora claramente la calidad (sin medir aún).
- Runtime: **LiteRT-LM** `com.google.ai.edge.litertlm:litertlm-android:0.19.1` (Google Maven, Apache-2.0), backend GPU con respaldo CPU.
- Artefacto: `gemma-4-E2B-it.litertlm` (2 588 147 712 bytes) del repo `litert-community/gemma-4-E2B-it-litert-lm` en Hugging Face; licencia Apache-2.0, descarga sin token. Es el mismo archivo que baja Google AI Edge Gallery.
- El modelo no va en el APK: se descarga la primera vez con progreso y opción «solo con Wi-Fi», y se comprueba su tamaño/hash antes de usarlo.
- Android no permite leer la carpeta `Android/data` de otra app (p. ej. la de AI Edge Gallery), así que AURA debe descargar su propia copia.

### Resultados medidos (POCO X5 Pro 5G, 8 GB, Android 14, GPU, 18 nov 2026)

| Tarea | p50 | p90 | JSON válido | Lectura |
| --- | --- | --- | --- | --- |
| Clasificar intención | 4.0 s | 5.9 s | 15/15 (correcta 10/15) | Viable; falla en «mándale a Laura…» |
| 3 respuestas sugeridas | 6.1 s | 7.8 s | 5/5 | Viable |
| Simplificar pantalla (54 nodos) | 39.5 s | 44.8 s | 0/5 | No viable local: elige una etiqueta (`n23`) en vez del botón |

Carga del modelo 14 s, memoria ~1.7 GB, primera palabra ~1 s en tareas cortas. Detalle en `docs/spikes/FASE0_GEMMA.md`.

### Qué hace el modelo local y qué la nube (`ModelRouter`)

| Tarea | Local (Gemma 4) | Nube (Gemini/Groq) |
| --- | --- | --- |
| Clasificar la intención (`classifyIntent`) | Sí (con ejemplos de «mándale a…» en el prompt) | Respaldo |
| Respuestas sugeridas | Sí | Respaldo |
| Simplificar una pantalla (Simple / 3 opciones) | No por ahora (40 s, 0/5 válidos); se reevalúa con prompt ajustado | **Principal**, con caché por pantalla |
| Navegación multi-paso en apps desconocidas | No | **Principal**, o rutina si existe |
| Sin conexión | Intención, respuestas, rutinas y comandos locales | — |

Reglas: salida en JSON validada con el mismo `ActionResponseParser`; si el JSON es inválido o apunta a un nodo inexistente, reintenta una vez y luego sube a la nube. Preferencia del usuario: «Solo en el teléfono» (privacidad total) / «Teléfono y nube» (predeterminado).

### Riesgos

- Teléfonos de gama baja: sin GPU suficiente la latencia sube; se mide en Fase 0 y, si no alcanza, el modo cae a nube.
- Calidad de razonamiento menor que el modelo en nube: por eso el local se encarga de tareas acotadas y la validación de nodos es obligatoria.
- Memoria: cargar el modelo solo mientras AURA está activo y liberarlo al cerrar.

## 7. Rutinas aprendidas ("skills")

### Idea

Cuando una tarea termina con evidencia de éxito (`CompletionEvidence`), AURA guarda la secuencia de pasos como una **rutina**. La próxima vez que se pida algo equivalente, AURA sigue la rutina paso a paso y solo valida cada pantalla, en lugar de mandar la pantalla completa al modelo en cada paso.

Ejemplo: «Mándale a Laura que ya llegué por WhatsApp» se guarda como

```yaml
id: whatsapp.enviar_mensaje
intencion: enviar_mensaje
app: com.whatsapp
parametros: [contacto, mensaje]
pasos:
  - abrir_app: com.whatsapp
  - tocar: {recurso: "com.whatsapp:id/menuitem_search", firma_pantalla: "wa_home"}
  - escribir: {recurso: "search_input", valor: "{contacto}"}
  - tocar: {primer_resultado_que_contenga: "{contacto}"}
  - escribir: {recurso: "entry", valor: "{mensaje}"}
  - tocar: {recurso: "send", final: true}
verificacion: {ultimo_mensaje_saliente: "{mensaje}"}
exitos: 7
fallos: 0
```

### Diseño técnico

1. **Grabación** (`RoutineRecorder`): durante el ciclo normal se guarda, por paso, la acción y un **selector robusto** del nodo (id de recurso, clase, texto/descripción, posición relativa), no el id `n42` efímero, más la firma de la pantalla antes y después.
2. **Generalización**: el modelo (local) convierte los valores concretos en parámetros (`Laura` → `{contacto}`) y asigna una intención canónica. Las rutinas se guardan en Room (o JSON en `filesDir`).
3. **Coincidencia**: `LocalIntentResolver` / Gemma extrae intención + parámetros; si hay una rutina con esa intención y app, se usa.
4. **Reproducción** (`RoutineRunner`): para cada paso se espera la pantalla estable, se comprueba la firma esperada y se resuelve el selector. Si coincide, se ejecuta sin modelo. Si no, **se cae al ciclo normal desde ese punto** (el modelo recibe la pantalla y el objetivo restante) y, si termina bien, la rutina se actualiza.
5. **Seguridad**: los pasos `final: true` y sensibles siguen pasando por `ActionSandbox` / `FinalActionPolicy`. Una rutina con 2 fallos seguidos se desactiva. No se graban rutinas en apps bancarias suspendidas ni campos de contraseña.
6. **Rutinas base**: además de las aprendidas, se escriben a mano 5–8 rutinas semilla (WhatsApp enviar mensaje, llamar, abrir chat; YouTube buscar; Spotify reproducir) para que funcionen desde el primer uso.
7. **Gestión**: pantalla «Cosas que AURA ya sabe hacer» para ver y borrar rutinas.

Beneficios: menos latencia, menos costo, menos datos de pantalla enviados fuera y comportamiento más predecible. Neuro-Switch y Simple se apoyan en esto: una tarjeta = una rutina parametrizada.

## 8. Cambio de arquitectura propuesto

**Separar el motor de la presentación con un contrato de «modos».** Hoy el overlay de 1 336 líneas mezcla UI, voz, confirmaciones y llamadas al ejecutor. Propuesta:

```
            ┌───────────────── InteractionMode ─────────────────┐
 entrada →  │ NormalMode │ SimpleMode │ NeuroSwitchMode          │ → presentación
            └──────────────────────┬─────────────────────────────┘
                                   │ Intent / OptionChosen / Confirm / Cancel
                          ┌────────▼────────┐
                          │   AuraEngine     │  (dueño de la FSM, un solo flujo)
                          │  ├ ScreenReader  │  ← AccessibilityService
                          │  ├ RoutineRunner │  ← rutinas aprendidas
                          │  ├ AgentLoop     │  ← SingleStepExecutor actual
                          │  ├ ModelRouter   │  ← Gemma 4 local / Gemini / Groq
                          │  └ SafetyLayer   │  ← ActionSandbox + FinalActionPolicy
                          └────────┬────────┘
                                   │ StateFlow<EngineState>
                                   ▼
                     los modos observan el estado y dibujan
```

Puntos concretos:

1. **`AuraEngine` como único orquestador** que expone `StateFlow<EngineState>` (Leyendo, Pensando, MostrandoOpciones, Ejecutando, EsperandoConfirmación, Listo, Error) y recibe eventos. Así la FSM existente por fin gobierna el flujo real (pendiente «Alta» de `CONTEXTO_CAMBIOS.md`).
2. **`InteractionMode`** como interfaz: cada modo traduce la entrada de la persona a eventos y el estado a pantalla. Agregar un modo futuro (p. ej. solo voz para baja visión) no toca el motor.
3. **`ModelRouter` + interfaz `LanguageModel`** con implementaciones `GemmaLocalModel`, `GeminiModel`, `GroqModel`. `LLMGateway` se divide en construcción de prompts/tools y transporte.
4. **Overlay en Compose** dividido por responsabilidad (`FabOverlay`, `SheetOverlay`, `SimpleScreenOverlay`, `ThreeCardsOverlay`, `ConfirmOverlay`) en lugar de Views manuales en un archivo.
5. **Pantalla estable por eventos** (`TYPE_WINDOW_CONTENT_CHANGED` + ventana sin cambios 300 ms) en lugar de pausas fijas; lo necesitan las rutinas y la caché de pantallas.
6. **Inyección de dependencias ligera** (un `AuraContainer` manual o Hilt) para poder probar el motor con un `FakeScreenReader` y un `FakeLanguageModel` sin teléfono.

## 9. Fases

| Fase | Contenido | Criterio de terminado |
| --- | --- | --- |
| 0. Spikes (1 semana) ✅ | Gemma 4 E2B con LiteRT-LM en un teléfono real: latencia, RAM, JSON válido. Face Landmarker + CameraX en servicio de primer plano sobre otra app. | Tabla de mediciones en `docs/`; decisión E2B/E4B y umbrales iniciales de gestos. |
| 1. Arquitectura | `AuraEngine`, `EngineState`, `InteractionMode`, `ModelRouter`, `LanguageModel`; `NormalMode` envuelve el comportamiento actual. Pantalla estable por eventos. | El modo Normal se comporta igual que hoy; pruebas actuales en verde; pruebas nuevas del motor con fakes. |
| 2. Gemma local | `GemmaLocalModel`, descarga del modelo, preferencia local/nube, enrutamiento de `classifyIntent`. | «Abre WhatsApp» y clasificación de intención funcionan en modo avión. |
| 3. Rutinas | `RoutineRecorder`, `RoutineRunner`, almacenamiento, rutinas semilla, caída al ciclo normal, pantalla de gestión. | Segunda ejecución de «mándale a X por WhatsApp» sin llamadas al modelo en pasos coincidentes; prueba con pantalla cambiada que cae al ciclo y se recupera. |
| 4. Modo Simple (hecha; falta teléfono) | Contrato `present_simple_screen`, validación, catálogo Compose, overlay completo, caché, grados Ligero/Tarjetas/Guiado, voz. | Banco/IMSS/WhatsApp de prueba muestran 3–5 tarjetas válidas; ninguna tarjeta apunta a un nodo inexistente; lo sensible pide confirmación. |
| 5. Respuestas sugeridas | Detección de chat, 3 respuestas, integración en los tres modos. | En un chat con mensaje entrante aparecen 3 respuestas y el envío respeta la confirmación. |
| 6. Neuro-Switch | Servicio de cámara, calibración, clasificador con sostén y refractario, overlay de 3 tarjetas, confirmación por gesto, pausa. | Responder un WhatsApp con 1 gesto (+1 de confirmación); falsos positivos < 1 por 5 min en reposo durante la prueba. |
| 7. Selector de modo y validación | Onboarding «¿Cómo quieres usar AURA?», cambio de modo en Configuración, pruebas con usuarios (siguientes pasos del PDF). | Pruebas con 2–3 adultos mayores (Simple) y una persona con discapacidad motriz o simulación (Neuro-Switch); hallazgos en `docs/`. |

El estado de cada fase y las decisiones tomadas están en la §0; la Fase 1 lista para ejecutar, en la §12; la Fase 2, en la §14.

Orden recomendado: 0 → 1 → 2 → 3 → 4 → 5 → 6 → 7. Las fases 4 y 6 pueden ir en paralelo una vez terminada la 1 (tocan archivos distintos).

## 9.1 Cómo se ejecuta el plan: harness orquestador → workers → reviewers

El desarrollo no lo hace un solo agente de corrido. Claude actúa como **orquestador** y cada fase se ejecuta así:

```
 Orquestador (Claude, sesión principal)
   │ 1. Divide la fase en tareas con archivos propios y criterio de terminado
   ▼
 Workers (subagentes, uno por tarea, cada uno en su worktree/rama)
   │ 2. Implementan + pruebas unitarias + `gradlew testDebugUnitTest lint`
   ▼
 Reviewers (subagentes independientes, sin el contexto del worker)
   │ 3. Revisan el diff contra el criterio: bugs, seguridad (ActionSandbox),
   │    accesibilidad, contrato del modelo, que no rompa el modo Normal
   ▼
 Orquestador
   4. Aprobado → integra en `feat/modos-aura`. Rechazado → regresa al worker
      con los hallazgos (máx. 2 vueltas; si sigue fallando, decide el usuario).
```

Reglas del harness:

- **Una tarea = un conjunto de archivos.** Dos workers nunca tocan los mismos archivos al mismo tiempo; lo compartido (contratos, `AuraEngine`, `EngineState`) lo define primero el orquestador en la Fase 1.
- **Contrato antes que código:** cada tarea recibe interfaces, ejemplos de entrada/salida y su prueba de aceptación.
- **Reviewers separados por enfoque:** correctitud y pruebas; seguridad y privacidad (acciones sensibles, datos de pantalla enviados fuera); usabilidad y accesibilidad (tamaños, contraste, TalkBack, lenguaje).
- **Nada se marca terminado sin evidencia:** pruebas verdes, lint limpio y, cuando aplique, prueba manual en teléfono anotada en `docs/`.
- **Puertas con el usuario:** al cierre de cada fase el orquestador reporta qué se integró, qué se rechazó y qué falta probar en dispositivo antes de abrir la siguiente.

Reparto sugerido por fase:

| Fase | Workers | Reviewers |
| --- | --- | --- |
| 0 | Spike Gemma 4 · Spike Face Landmarker | Rendimiento y viabilidad |
| 1 | Motor/FSM · `ModelRouter` + `LanguageModel` · Pantalla estable · Overlay Compose | Correctitud · Regresión del modo Normal |
| 2 | `GemmaLocalModel` · Descarga y preferencias | Correctitud · Privacidad |
| 3 | Recorder · Runner · Almacenamiento + rutinas semilla | Correctitud · Seguridad |
| 4 | Contrato + validación · Catálogo Compose · Overlay y caché | Correctitud · Usabilidad/accesibilidad |
| 5 | Detección de chat + sugerencias | Correctitud · Seguridad de envío |
| 6 | Cámara + calibración · Clasificador · Overlay de 3 tarjetas | Falsos positivos · Accesibilidad |
| 7 | Selector de modo y onboarding | Usabilidad |

## 10. Dependencias (versiones probadas en la Fase 0)

| Dependencia | Versión | Fase | Nota |
| --- | --- | --- | --- |
| AGP / Gradle / Kotlin | 8.13.2 / 8.14.7 / 2.4.21 | Hecho | Gradle JDK 17 o 21 |
| `kotlinx-coroutines` | 1.11.0 | Hecho | La exige LiteRT-LM |
| `com.google.ai.edge.litertlm:litertlm-android` | 0.19.1 | 2 | Trae `.so` arm64-v8a y x86_64 |
| `com.google.mediapipe:tasks-vision` + `face_landmarker.task` | 0.10.26.1 | 6 | Existe 1.2.3; probar al integrar |
| `androidx.camera:*` | 1.4.2 | 6 | Existe 1.7.0; probar al integrar |
| `androidx.lifecycle:lifecycle-service` | 2.8.7 | 1 | Para el `ComposeView` del overlay |
| `androidx.room` | por elegir | 3 | Rutinas y caché de pantallas |
- Permisos: `CAMERA`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CAMERA`, `POST_NOTIFICATIONS`.

## 11. Métricas

- Tiempo para completar «revisar saldo», «sacar cita» y «responder mensaje» con y sin el modo correspondiente.
- Toques/gestos por tarea (Neuro-Switch: meta 1 decisión = 1 gesto).
- Porcentaje de pasos resueltos por rutina vs. por modelo; latencia por paso local vs. nube.
- Tarjetas descartadas por validación (modelo apuntando a nodos inexistentes).
- Falsos positivos de gestos por minuto en reposo.

## 12. Fase 1 lista para ejecutar: arquitectura del motor

**Objetivo:** separar el motor de la presentación sin cambiar lo que la persona ve en el modo Normal. Al terminar, el overlay ya no llama a `SingleStepExecutor` directamente: habla con `AuraEngine` mediante eventos y observa su estado. Es la base sobre la que se enchufan los modos Simple y Neuro-Switch.

Punto de partida en el código:

- `ConserjeOverlayService` (1 336 líneas) crea `SingleStepExecutor(LLMGateway())` y le pasa callbacks (`onClarificationNeeded`, `onBeforeActionExecution`, `onStepStatus`, `onComplete`, `onError`, `onConfirmation`).
- `SingleStepExecutor` espera pantallas con pausas fijas (`delay` de 100 a 800 ms en 9 puntos).
- `FSMController` y `AuraState` existen pero el flujo real no los usa.

### 12.1 Paso previo del orquestador: contratos (sin workers)

El orquestador escribe y commitea primero estas interfaces en `app/src/main/java/com/aura/mvp/engine/contracts/`, sin implementación, para que los workers trabajen en paralelo sin chocar:

```kotlin
sealed interface EngineState {           // lo que los modos dibujan
    data object Idle : EngineState
    data class Thinking(val goal: String, val step: Int, val maxSteps: Int) : EngineState
    data class Acting(val description: String, val step: Int) : EngineState
    data class NeedsClarification(val question: String) : EngineState
    data class NeedsConfirmation(val id: String, val question: String) : EngineState
    data class Done(val summary: String, val success: Boolean) : EngineState
    data class Failed(val reason: String) : EngineState
}

sealed interface EngineEvent {           // lo que los modos envían
    data class Goal(val text: String, val forceReview: Boolean = false) : EngineEvent
    data class Answer(val text: String) : EngineEvent
    data class Confirm(val id: String, val approved: Boolean) : EngineEvent
    data object Cancel : EngineEvent
}

interface AuraEngine {
    val state: StateFlow<EngineState>
    fun send(event: EngineEvent)
}

interface InteractionMode {              // Normal hoy; Simple y Neuro-Switch después
    val id: String
    fun attach(engine: AuraEngine, host: OverlayHost)
    fun detach()
}

interface LanguageModel {                // una por proveedor
    val name: String
    val isLocal: Boolean
    suspend fun decideNextStep(request: StepRequest): AgentAction
    suspend fun classifyIntent(transcript: String): IntentType
}

interface ScreenStabilizer {             // reemplaza las pausas fijas
    suspend fun awaitStable(quietMs: Long = 300, timeoutMs: Long = 3_000): Boolean
}
```

También decide `AuraContainer` (inyección manual, sin Hilt) con las instancias compartidas.

**Contratos commiteados (2 dic 2026)** en `engine/contracts/`. Cambios respecto al borrador de arriba, para no perder comportamiento de hoy:

- `Thinking(goal, status)` y `Acting(goal, description)`: el ejecutor actual reporta texto de estado, no número de paso.
- `NeedsClarification(goal, question)`: el overlay guarda la petición original para combinarla con la respuesta.
- `Done(summary, success, action)` y nuevo estado `Cancelled` (hoy el overlay distingue «Acción cancelada.»).
- `Goal(text, turbo)` sin `forceReview`: la revisión previa y la elección de app de mensajería las hace el modo antes de enviar.
- `LanguageModel.decideNextStep` devuelve `AgentAction?` (null = respuesta no interpretable, como hoy).
- Nuevos `GoalRunner` / `GoalListener`: el motor ejecuta a través de ellos (adaptador sobre `SingleStepExecutor`; falso en pruebas).
- `OverlayHost` mínimo (`context`); B2 lo amplía.
- `AuraContainer` se escribe al integrar la Ola A, cuando existan las implementaciones.
- Se agregó `kotlinx-coroutines-test` para las pruebas con reloj virtual.
- `LLMGateway` se queda como fachada con la misma firma (A1) para que `SingleStepExecutor` y el overlay no cambien hasta la Ola B.

### 12.2 Tareas para workers

**Ola A (en paralelo; archivos disjuntos):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **A1. ModelRouter** | `orchestration/agent/LLMGateway.kt` → dividir en `engine/model/GeminiModel.kt`, `GroqModel.kt`, `PromptBuilder.kt`, `ModelRouter.kt`; `LLMGatewayTest.kt` | Implementaciones de `LanguageModel` con el transporte HTTP actual; `ModelRouter` con la política de §6 (de momento solo nube; Gemma se enchufa en la Fase 2) | Mismas peticiones HTTP y fallback que hoy (pruebas existentes de `LLMGatewayTest` y `ActionResponseParserTest` pasan sin cambiar su intención); pruebas nuevas del router con modelos falsos |
| **A2. Pantalla estable** | `system/accessibility/AuraAccessibilityService.kt` (solo exponer eventos), nuevo `engine/screen/AccessibilityScreenStabilizer.kt` | `ScreenStabilizer` basado en `TYPE_WINDOW_CONTENT_CHANGED` / `TYPE_WINDOW_STATE_CHANGED` con ventana de silencio y tiempo máximo | Pruebas con reloj virtual: estable tras 300 ms sin eventos; timeout devuelve `false`; eventos continuos no bloquean más del timeout |
| **A3. Motor** | nuevo `engine/DefaultAuraEngine.kt`, `engine/fsm/*` (reemplaza el uso de `FSMController`/`AuraState`) | `AuraEngine` que envuelve `SingleStepExecutor`: traduce sus callbacks a `EngineState`, suspende en `NeedsConfirmation` hasta recibir `Confirm`, respeta `Cancel` en cualquier estado | Pruebas con `FakeLanguageModel` y un ejecutor falso: secuencia de estados para éxito, aclaración, confirmación aprobada/rechazada, cancelación a mitad de paso, error de red; ninguna tarea arranca después de `Cancel` |

**Ola B (después de integrar A; secuencial porque comparten archivos):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **B1. Ejecutor con pantalla estable** | `orchestration/SingleStepExecutor.kt` | Sustituir las pausas fijas por `ScreenStabilizer.awaitStable()` (con la pausa vieja como mínimo de seguridad donde el gesto lo requiera) | Pruebas de regresión de navegación en verde; ninguna `delay` fija mayor a 150 ms sin justificar en comentario |
| **B2. NormalMode + overlay** | `system/window/ConserjeOverlayService.kt`, nuevo `modes/normal/NormalMode.kt`, nuevo `ui/overlay/OverlayHost.kt` | El overlay deja de crear `SingleStepExecutor`; `NormalMode` envía eventos y dibuja según `EngineState`. `OverlayHost` monta un `ComposeView` en `TYPE_ACCESSIBILITY_OVERLAY` con su propio `LifecycleOwner`/`SavedStateRegistryOwner`; se migran a Compose solo la **confirmación** y el **banner de resultado** | Comportamiento visible idéntico (textos de `AuraTexts`, tamaños, colores, Confirmar verde / Cancelar rojo); el resto de las Views se migra en las Fases 4 y 6 |

### 12.2.1 Resultado de la Ola A (2 dic 2026)

| Tarea | Revisión | Vueltas | Qué quedó |
| --- | --- | --- | --- |
| A2 Pantalla estable | Aprobada | 0 | `AccessibilityScreenStabilizer` + `AuraAccessibilityService.screenChanges` (ignora eventos del propio AURA); 5 pruebas |
| A3 Motor | Aprobada + 1 vuelta de endurecimiento | 1 | `DefaultAuraEngine`, `SingleStepGoalRunner`, `ClarificationContext`; FSM viejo borrado; rechazo de confirmación cancela al runner; 17 pruebas |
| A1 ModelRouter | Rechazada (prueba que JUnit 5 no ejecutaba) → aprobada | 1 | `PromptBuilder`, `OpenAiCompatModel`, `GeminiModel`, `GroqModel`, `ModelRouter`, `IntentClassifier`; `LLMGateway` como fachada; 12 pruebas (incluye MockWebServer) |

Integrado: 77 pruebas de `:app`, 29 de `:spike-gemma` y 26 de `:spike-gestos` en verde; lint 0 errores (44 warnings, sin cambio).

Hallazgos que pasan a la Ola B:

- **B1:** `awaitStable()` puede devolver `false` con video, animaciones o SystemUI continuos: tratarlo como «seguir», no como fallo. Suscribirse a los cambios **antes** de ejecutar el gesto (o usar un `quietMs` suficiente), porque el evento del toque puede llegar antes de la suscripción.
- **B1/B2:** `LLMGateway` sigue siendo la entrada del ejecutor; B1 puede cambiar `SingleStepExecutor` a `LanguageModel` (vía `ModelRouter`).
- **B2:** `Acting.description` arranca con `AuraTexts.WORKING`; el texto por acción llega por `onStatus`. La regla de aclaración ya vive en `ClarificationContext.combine`; quitar la copia del overlay.
- **Regla del harness:** cada reviewer confirma en los XML que el número de pruebas ejecutadas coincide con los `@Test` (JUnit 5 ignora en silencio los que no devuelven `Unit`).

### 12.2.2 Resultado de la Ola B (2 dic 2026)

| Tarea | Revisión | Vueltas | Qué quedó |
| --- | --- | --- | --- |
| B1 Ejecutor con pantalla estable | Aprobada; timeouts bajados por el orquestador | 1 (constantes) | `PostActionSettler` (quietud 250–300 ms; tope 1.2 s por acción, 3 s al abrir app); `ScreenStabilizer.runAndAwaitStable` se suscribe antes del gesto; solo quedan `delay` de 100 ms (pintar TouchLock) y el sondeo de 250 ms; 8 pruebas |
| B2 NormalMode + overlay | Correctitud: aprobada. Regresión/accesibilidad: aprobada | 1 (hallazgos menores) | `AuraContainer`, `NormalMode`, `NormalPresentation`, `NormalSurface`, `ComposeOverlayHost` + `OverlayLifecycleOwner`; confirmación y banner en Compose con valores idénticos; overlay de 1 336 a ~1 100 líneas sin `SingleStepExecutor` ni `LLMGateway`; 33 pruebas |

Integrado: 118 pruebas de `:app`, 29 de `:spike-gemma` y 26 de `:spike-gestos` en verde (por variante); lint 0 errores (44 warnings, sin cambio).

Diferencias de comportamiento aceptadas (revisadas):

- Tras aprobar una confirmación, el bloqueo táctil vuelve de inmediato con «Trabajando en eso…» (antes la pantalla quedaba libre hasta la siguiente acción).
- La respuesta a una aclaración no repite la elección de app de mensajería ni la revisión previa; el `turbo` es el de la petición original.
- Las ventanas Compose usan `TYPE_APPLICATION_OVERLAY`, igual que las Views que reemplazan (el contexto no es el del `AccessibilityService`); el tipo es configurable en `ComposeOverlayHost`.
- Con video o animación continua cada acción espera hasta 1.2 s (antes 0.4–0.5 s fijos); con pantalla quieta, menos que antes.

Qué revisar en el teléfono además de la lista de 10 pasos: medida de la ventana Compose sin parpadeo; TalkBack lee el banner una sola vez y alcanza Confirmar → Cancelar; ripple al pulsar; `fontScale` 1.4 y 2.0; modo oscuro de la tarjeta; tiempos en apps con video.

### 12.3 Revisión e integración

- Cada tarea: 1 worker (Sonnet) en su worktree creado desde `feat/modos-aura` → 1 reviewer (Sonnet) de correctitud. B2 lleva además un reviewer de **regresión y accesibilidad** (TalkBack, tamaños, contraste).
- El orquestador integra A1–A3, corre todo (`:app` + spikes) y luego lanza B1 y B2 en ese orden.
- **Puerta con el usuario al cerrar la fase:** prueba manual en el POCO X5 Pro con la lista de 10 pasos de `docs/CONTEXTO_CAMBIOS.md` («Prueba manual sugerida»). Si algo del modo Normal cambió, la fase no se cierra.

### 12.4 Definición de terminado de la Fase 1

- `ConserjeOverlayService` ya no referencia `SingleStepExecutor` ni `LLMGateway`.
- `FSMController` antiguo eliminado o envuelto; un solo flujo de estados (`EngineState`).
- 43 pruebas actuales de `:app` en verde + pruebas nuevas del motor, router y estabilizador; lint sin errores nuevos.
- Prueba manual de 10 pasos en teléfono sin diferencias visibles respecto a `325ed69`.
- `docs/CONTEXTO_CAMBIOS.md` con una sección corta de la Fase 1.

Estimación: 1 a 1.5 semanas, de ellas la Ola B es la más riesgosa (B2 toca el archivo más grande del proyecto).

## 13. Pendientes abiertos

| Pendiente | Responsable | Bloquea |
| --- | --- | --- |
| Correr el spike de Gemma en **CPU** y anotar en `FASE0_GEMMA.md` | Usuario (teléfono) + orquestador (CSV) | Nada; informa la Fase 2 |
| Medir **E4B** (requiere ~3.7 GB libres; el teléfono tiene ~4.5 GB) | Usuario | Nada; decisión opcional E2B/E4B |
| Prueba completa de **gestos**: 10 intentos por gesto y 5 min de reposo | Usuario | Fase 6 (criterio < 1 falso positivo / 5 min) |
| Probar el **prompt de simplificar pantalla** solo con nodos clicables y respuesta corta | Worker en `:spike-gemma` | Decidir si Simple puede ser local (Fase 4) |
| ~~Regresar E2B a AI Edge Gallery~~ Ya no aplica: el 2 dic 2026 el archivo se movió por adb a AURA y el `mv` entre carpetas de apps (copia + borrado en FUSE) lo truncó a 2.2 GB por falta de espacio. Se renombró a `.part` en `com.aura.mvp/files/models/` para que la descarga reanudable de AURA complete los ~377 MB y verifique el SHA-256. El spike y Gallery quedan sin E2B; para medir las 15 frases, copiar el archivo de AURA a la carpeta del spike (copiar, verificar y solo después borrar; el teléfono tiene ~2.4 GB libres) | Usuario + orquestador | Medición del spike |
| Borrar restos de `.claude/worktrees/` (`upgrade-toolchain`, `a3-motor`, `b1-ejecutor`, `b2-normal-mode`): unos bloqueados por el daemon de Gradle (`gradlew --stop`), otros por «Filename too long» (`git config core.longpaths true` y volver a borrar) | Usuario u orquestador con permiso | Nada |
| ~~Ejemplos de «mándale a…» en el prompt de intención (falló 5/5)~~ Hecho en la Fase 2 (`IntentPrompt`, 8 ejemplos); falta medirlo en el teléfono (T-02) | — | — |
| Ramas viejas ya integradas (`f5/*`, `fase1/*`, `chore/upgrade-toolchain`, `spike/*`) y worktrees en `.claude/worktrees/` | Ver T-00 (§16.3) | Nada, pero confunden al equipo |
| Repetir en emulador las pruebas del Reloj y de la alarma (§16.5, puntos 8 y 9) con el código integrado el 4 dic | Equipo | Dar por buena la integración |
| Decidir si se recuperan los ajustes de vista descartados de `fix/simple-vista` (texto ajustado, columnas de Ligero, márgenes con insets; historial en `98d1b06`) | Equipo | Nada; mejora la Fase 4 |

## 14. Fase 2 lista para ejecutar: Gemma local

**Objetivo:** que AURA entienda peticiones sin internet (o con «Solo en el teléfono») usando Gemma 4 E2B en el teléfono, sin hacer más lento el camino con internet.

Lo que encontró el orquestador en el código (2 dic 2026), y que ajusta el criterio de la §9:

- «Abre WhatsApp» **ya funciona en modo avión**: `LocalIntentResolver` (reglas fijas, 0 ms) lo resuelve dentro de `SingleStepExecutor` antes de llamar a la nube. Lo que falla sin red es todo lo que no coincide con esas reglas («ábreme lo de los videos», «quiero ver mis fotos de ayer», «mándale a Laura que ya voy»): hoy termina en un error de red genérico.
- `classifyIntent` no lo llama nadie (`ModelRouter` y `LLMGateway` lo exponen, pero el ejecutor usa `LocalIntentResolver`). Su salida (`FAST_PATH`/`NAVIGATION`) tampoco alcanza para las Fases 3 y 5, que necesitan app, contacto y mensaje.
- Gemma tarda 4–6 s por intención y 14 s en cargar. Ponerlo delante de la nube cuando hay internet haría más lento el modo Normal sin ganar nada (la nube ya abre apps).

**Criterio de terminado (precisado):** en modo avión, con el modelo descargado:

1. «Abre WhatsApp» sigue en 0 ms por reglas (sin cargar Gemma).
2. Frases que las reglas no entienden y piden abrir una app («ábreme lo de los videos», «quiero ver mis fotos») abren la app correcta usando Gemma en ≤ 8 s con el modelo ya cargado.
3. «Mándale a Laura que ya voy» se clasifica como `SEND_MESSAGE` con contacto y mensaje, y AURA dice con claridad que sin internet todavía no puede enviarlo (las rutinas de la Fase 3 lo resolverán).
4. Sin modelo descargado, el mensaje sin red sugiere descargarlo en lugar del error genérico.
5. Con internet y «Teléfono y nube», el flujo es idéntico al de hoy y Gemma no se carga.

### 14.1 Contratos (commiteados por el orquestador)

En `engine/contracts/`:

- `LocalModel.kt`: `LocalModelSpec.GEMMA_4_E2B` (URL fijada al commit `2e12bfd` de Hugging Face, 2 588 147 712 bytes, SHA-256 `181938…139a63c`), `LocalLlm` (puerto mínimo de `LiteRtLlm`), `IntentKind`/`ParsedIntent`/`IntentParser`, `LocalModelStatus` y `LocalModelManager`.
- **Es el mismo archivo que probamos:** el `.litertlm` que se midió en la Fase 0 salió de AI Edge Gallery (carpeta del commit `6e5c4f1e`), pero su SHA-256, calculado en el teléfono el 2 dic 2026, coincide byte por byte con el del contrato (`181938…139a63c`, 2 588 147 712 bytes). Lo que AURA descargue es exactamente lo que se midió.
- `GoalRoute.kt`: `ModelPreference` (`LOCAL_AND_CLOUD` predeterminado, `LOCAL_ONLY`), `NetworkMonitor`, `GoalRoute` (`Local`, `Cloud`, `Unavailable`) y `GoalRoutePolicy` con la política escrita en su KDoc.
- Falsos compartidos en `app/src/test/.../engine/fakes/LocalModelFakes.kt` (`FakeLocalLlm`, `FakeIntentParser`, `FakeLocalModelManager`, `FakeNetworkMonitor`).

Decisiones de diseño:

- **Gemma solo entra sin internet o con `LOCAL_ONLY`.** Con internet, la política devuelve `Cloud` sin consultarlo.
- **En la Fase 2 Gemma solo ejecuta `OPEN_APP`.** `SEND_MESSAGE`/`SEARCH`/`OTHER` se clasifican (quedan en el log y listos para la Fase 3), pero sin nube se responden con `Unavailable` y un texto claro. No se intenta navegar con Gemma (Fase 0: 40 s y 0/5 válidos en pantallas).
- **El modelo se descarga desde AURA**, no se reutiliza el de AI Edge Gallery (Android no permite leer su carpeta). Servicio en primer plano con notificación, reanudable con `Range` (la URL redirige a una CDN firmada que caduca: cada reanudación vuelve a pedir la URL original), verificación de tamaño y SHA-256, «solo con Wi-Fi» activado por defecto y comprobación de espacio libre (tamaño + 500 MB).
- **Memoria:** el modelo se carga al abrir el overlay solo si no hay internet o la preferencia es `LOCAL_ONLY` (la carga de 14 s coincide con el tiempo en que la persona habla), y se libera al cerrar el overlay y en `onTrimMemory`.
- **GPU con respaldo CPU:** si la carga en GPU lanza, el gestor reintenta en CPU y lo informa en `Ready(backend)`.

### 14.2 Tareas para workers

**Ola A (en paralelo; archivos disjuntos):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **A1. Runtime y Gemma** | `gradle/libs.versions.toml` (solo si falta algo), `app/build.gradle.kts` (añadir `litertlm.android`), nuevos `engine/local/LiteRtLocalLlm.kt`, `engine/local/IntentPrompt.kt`, `engine/local/GemmaIntentParser.kt`; `spike-gemma/.../core/Benchmarks.kt` (mismo prompt + 15 frases) | `LocalLlm` sobre LiteRT-LM (puerto de `LiteRtLlm`: `Mutex`, temperatura 0.2, conversación nueva por llamada, 4 096 tokens). `IntentPrompt` con el prompt de la Fase 0 más ejemplos de «mándale a…», «ábreme lo de…», «quiero ver…» y el parser tolerante (cercas de markdown, texto alrededor). `GemmaIntentParser : IntentParser` que usa `LocalModelManager.ensureLoaded()` + `loadedLlm()`, reintenta una vez si la salida no valida y devuelve null después | Pruebas JVM con `FakeLocalLlm`/`FakeLocalModelManager`: JSON limpio, con cercas, con texto extra, intención fuera del catálogo → reintento → null, modelo no listo → null sin llamar al LLM, `app` vacía con `OPEN_APP` → null, cancelación propagada. El spike compila con las 15 frases para medir en el teléfono |
| **A2. Descarga y gestor** | `AndroidManifest.xml` (servicio `dataSync` y permisos `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `ACCESS_NETWORK_STATE`), nuevos `engine/local/ModelDownloader.kt`, `engine/local/ModelDownloadService.kt`, `engine/local/DefaultLocalModelManager.kt` | Descarga reanudable a `getExternalFilesDir("models")` (privada de la app, sin permisos y accesible por `adb push` para no bajar 2.6 GB en cada prueba) con archivo `.part`, renombrado solo tras verificar SHA-256; estados `Downloading`→`Downloaded`/`Failed`; `ensureLoaded` con `Mutex` (GPU y luego CPU); `release`; al arrancar detecta un archivo ya presente (descargado o copiado con `adb push`), lo verifica una vez y guarda el resultado junto con el tamaño y la fecha de modificación para no recalcular 2.6 GB en cada inicio | Pruebas con `MockWebServer` (cuerpo pequeño y `LocalModelSpec` de prueba): descarga completa, reanudación con `Range`/`206`, servidor que ignora `Range` (`200` → reinicia), hash incorrecto → borra y `Failed(retryable=false)`, sin espacio → `Failed(retryable=true)`, cancelación deja el `.part`. Gestor con `FakeLocalLlm`: GPU falla → CPU; llamadas concurrentes a `ensureLoaded` cargan una sola vez |
| **A3. Política y red** | `system/settings/AssistantPreferences.kt` (`modelPreference`, `wifiOnlyDownload`), nuevos `engine/local/AndroidNetworkMonitor.kt`, `engine/local/DefaultGoalRoutePolicy.kt`; textos nuevos en `AuraTexts` | Política de la KDoc de `GoalRoutePolicy`; recibe `LocalIntentResolver` como función (`(String) -> AgentAction?`) para probarla sin Android | Matriz de pruebas con falsos: reglas ganan siempre y no consultan Gemma; online + `LOCAL_AND_CLOUD` → `Cloud` sin cargar; offline + modelo → `OPEN_APP` → `Local(DiagnoseAndLaunchApp, LOCAL_MODEL)`; `SEND_MESSAGE`/`SEARCH`/`OTHER`/null → `Unavailable` con su texto; offline sin modelo → texto que sugiere descargar; `LOCAL_ONLY` + online se comporta como offline; `onStatus` recibe «Pensando sin internet…» |

`AuraTexts` está en `presentation/AuraTexts.kt`; en la Ola A solo lo toca A3.

### 14.2.1 Resultado de la Ola A (2 dic 2026)

| Tarea | Revisión | Vueltas | Qué quedó |
| --- | --- | --- | --- |
| A1 Runtime y Gemma | Correctitud: cambios (1 bloqueante: `close()` con `runBlocking` → ANR al cerrar el overlay durante la carga de 14 s) | 1 | `LiteRtLocalLlm` con cierre asíncrono; `IntentPrompt` (8 ejemplos, ~335 tokens) y `GemmaIntentParser` con un reintento; `abiFilters arm64-v8a` solo en release (APK release sin firmar 13.7 MB; debug 53.4 MB); spike con 15 frases, 11 fuera del prompt |
| A2 Descarga y gestor | Correctitud y robustez: cambios (bloqueantes: `release`/`deleteModel` en main, borrado durante la carga, `Throwable` en la carga; importante: el hotspot del celular pasaba como Wi-Fi) | 2 | `ModelDownloader` reanudable (Range/206, tope de bytes, SHA-256 cancelable), `DefaultLocalModelManager` (todo asíncrono y serializado, épocas para jobs viejos), `ModelDownloadService` `dataSync` con `onTimeout`; nuevo estado `Verifying` en el contrato; `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` y `FOREGROUND_SERVICE_SPECIAL_USE` para el servicio existente del botón flotante |
| A3 Política y red | Correctitud: aprobada con menores | 1 | `DefaultGoalRoutePolicy` (nunca lanza), `AndroidNetworkMonitor`, `modelPreference` y `wifiOnlyDownload` en `AssistantPreferences`, textos en `AuraTexts` |

Al integrar, el orquestador: el cierre asíncrono de `LiteRtLocalLlm` no cierra un motor que se volvió a cargar; `Timber.DebugTree` solo en debug (los logs pueden incluir lo que dice la persona); `Verifying` cuenta como modelo disponible; `AuraContainer.init(context)` desde `AuraApplication`.

Integrado: 199 pruebas de `:app`, 29 de `:spike-gemma` y 26 de `:spike-gestos` en verde; lint 0 errores; APK debug compila.

Pendiente de la Ola A para el teléfono: cerrar el overlay a mitad de la carga sin ANR; descarga con hotspot medido rechazada con «solo con Wi-Fi»; notificación en Android 14.

`classifyIntent` de `ModelRouter` se deja como está: nadie lo llama y la política ya usa el parser local directamente. Se reevalúa en la Fase 3.

**Integración de la Ola A (orquestador):** `AuraContainer` expone `localModelManager`, `intentParser`, `networkMonitor` y `goalRoutePolicy`; `ModelRouter.classifyIntent` delega en el parser local cuando la política lo permite (mapeo `OPEN_APP` → `FAST_PATH`, lo demás → `NAVIGATION`).

**Ola B (en paralelo; archivos disjuntos tras la integración):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **B1. Ejecutor y overlay** | `orchestration/SingleStepExecutor.kt`, `system/window/ConserjeOverlayService.kt` (solo precarga y liberación) | El ejecutor llama a `GoalRoutePolicy.route()` en lugar de `LocalIntentResolver.resolve()`: `Local` → mismo camino rápido de hoy; `Cloud` → ciclo de hoy; `Unavailable` → `onError(message)`. El overlay llama `ensureLoaded()` en segundo plano al abrirse si no hay internet o la preferencia es `LOCAL_ONLY`, y `release()` al cerrarse y en `onTrimMemory` | Pruebas actuales en verde sin cambiar su intención; pruebas nuevas del ejecutor con una política falsa para los tres caminos; con internet no cambia ningún texto ni tiempo |
| **B2. Configuración** | `presentation/MainActivity.kt` (o un nuevo `presentation/LocalModelSection.kt` que la actividad incluye) | Sección «Usar AURA sin internet»: estado del modelo en palabras simples, botón «Descargar (2.6 GB)» con aviso de espacio y casilla «Solo con Wi-Fi», barra de progreso, Cancelar, «Borrar modelo» con confirmación; selector «Teléfono y nube» / «Solo en el teléfono» (el segundo, deshabilitado hasta que el modelo esté descargado, con la razón visible) | Reviewer de accesibilidad: TalkBack lee estado y progreso (`liveRegion` educado, sin repetir cada 1 %), objetivos táctiles ≥ 48 dp, `fontScale` 2.0 sin cortes, contraste AA; textos sin tecnicismos («modelo» → «ayudante sin internet») |

### 14.2.2 Resultado de la Ola B (2 dic 2026)

| Tarea | Revisión | Vueltas | Qué quedó |
| --- | --- | --- | --- |
| B1 Ejecutor y overlay | Correctitud y regresión: aprobada con menores | 1 (cambio de diseño del orquestador) | `SingleStepExecutor` consulta `GoalRoutePolicy` después de las comprobaciones de servicio y suspensión (`Local` = camino rápido de siempre, `Cloud` = ciclo de siempre, `Unavailable` = `onError`); política por defecto idéntica a la de antes. Overlay: precarga en `showBottomSheet` solo sin internet o con `LOCAL_ONLY` (con internet no crea el gestor); liberación tras **5 min sin uso** (`IdleReleaseTimer`), en `onTrimMemory` y al destruir el overlay; nunca mientras el motor está ocupado o el modelo cargando |
| B2 Configuración | Correctitud y accesibilidad: cambios (sin salida tras un fallo no reintentable; `LOCAL_ONLY` colgado si el ayudante desaparece; ayuda de «Teléfono y nube» engañosa) | 1 | Sección «Usar AURA sin internet» en la pantalla principal: estado en palabras simples, descarga con aviso de espacio y «Solo con Wi-Fi», cancelar, «Descargar de nuevo», borrar con confirmación, selector «Teléfono y nube» / «Solo en el teléfono» que vuelve solo a la nube si el ayudante desaparece; región viva cada 10 %, `selectableGroup`, botones destructivos en color de error, diálogos que sobreviven a la rotación |

Cambio de diseño en B1: la primera versión liberaba el modelo al terminar cada petición, así que sin internet cada petición pagaba ~14 s de carga. Ahora se libera tras 5 minutos sin uso.

Integrado: 228 pruebas de `:app`, 29 de `:spike-gemma` y 26 de `:spike-gestos` en verde; lint 0 errores; APK debug compila.

Qué revisar en el teléfono además del criterio de §14 y la medición del spike: cerrar el overlay durante la carga sin ANR; segunda petición sin internet sin volver a cargar; «Solo con Wi-Fi» rechaza el hotspot del celular; notificación de descarga en Android 14 y «Comprobando el archivo…»; TalkBack y `fontScale` 2.0 en la sección nueva; que el mensaje `Unavailable` se lea en voz alta como los demás errores.

Para copiar al teléfono el archivo que ya está ahí, en lugar de descargarlo:

```
adb shell mkdir -p /sdcard/Android/data/com.aura.mvp/files/models
adb shell cp /sdcard/Android/data/com.aura.spike.gemma/files/gemma-4-E2B-it.litertlm /sdcard/Android/data/com.aura.mvp/files/models/
```

AURA lo verifica una vez al arrancar («Comprobando el archivo…», 10–30 s).

### 14.3 Revisión e integración

- Cada tarea: 1 worker (Sonnet) en su worktree creado a mano desde `feat/modos-aura` → 1 reviewer (Sonnet) de correctitud. A2 lleva además un reviewer de **robustez de la descarga** (reanudación, espacio, hash, servicio en primer plano en Android 14) y B2 uno de **accesibilidad**.
- Máximo 2 vueltas de corrección por tarea.
- **En desarrollo** se copia al teléfono el archivo que ya está ahí (`adb shell cp` desde la carpeta del spike a `/sdcard/Android/data/com.aura.mvp/files/models/`) en lugar de descargarlo.
- **Puerta con el usuario al cerrar la fase:** en el POCO X5 Pro, descargar el modelo por Wi-Fi una vez (para probar la descarga real), activar modo avión y probar los 5 puntos del criterio; correr el benchmark de intención del spike con las 15 frases (meta: ≥ 13/15 correctas, ≥ 14/15 JSON válido, p90 ≤ 8 s).

### 14.4 Riesgos de la Fase 2

- **Tamaño del APK:** `litertlm-android` agrega librerías nativas. Si el APK crece demasiado se limita a `arm64-v8a` con `abiFilters` (el POCO y los teléfonos de la población objetivo lo son).
- **Memoria:** 1.7 GB más el overlay en un teléfono de 4–6 GB puede provocar que Android cierre AURA. Mitigación: cargar solo sin internet o con `LOCAL_ONLY`, liberar al cerrar el overlay y en `onTrimMemory`.
- **Descarga de 2.6 GB:** puede cortarse o llenar el teléfono. Mitigación: reanudación, comprobación de espacio, Wi-Fi por defecto y verificación de hash antes de usar el archivo.
- **Calidad de la intención:** si el benchmark queda por debajo de la meta, la política solo usa Gemma para `OPEN_APP` y se documenta el resultado; no se bloquea la Fase 3.

Estimación: 1 semana. A2 es la tarea más riesgosa (servicio en primer plano y descarga grande).

## 15. Fase 5 lista para ejecutar: respuestas sugeridas desde cualquier app

**Objetivo (pedido del usuario, 2 dic 2026):** si la persona está en otra app (Instagram, YouTube…) y le llega un mensaje de WhatsApp, AURA le muestra encima una tarjeta con quién escribió, el mensaje y **3 respuestas sugeridas**; elige una, confirma y se envía sin salir de donde estaba. Es la primera fase con un resultado visible del trabajo de la Fase 2.

**Cambio respecto a la §5:** la §5 suponía leer la pantalla del chat. Ahora la fuente es la **notificación**: un `NotificationListenerService` lee el `MessagingStyle` (contacto y últimos mensajes) y el envío usa la acción «Responder» de la propia notificación (`RemoteInput`). Ventajas: funciona desde cualquier app, no navega pantallas (no depende del diseño de WhatsApp ni del modelo en la nube) y funciona sin internet para generar las respuestas con Gemma. La sugerencia dentro del propio chat («contéstale» en Normal, tarjetas de Simple y Neuro-Switch) queda para las Fases 4 y 6, que reutilizan los mismos contratos.

**Diseño visual (maqueta aprobada en la sesión):** tarjeta arriba con borde `onSurfaceVariant` y esquinas de 16–20 dp (igual que la confirmación); inicial del contacto en un círculo `secondary`; nombre y app; el mensaje en una burbuja `surfaceVariant`; «Responder:» y 3 botones grandes `primaryContainer` con borde `primary` (≥ 68 dp, 20 sp); abajo «Con mi voz» (borde `primary`, ícono de micrófono) y «Ahora no». Al elegir: confirmación «¿Le envío esto a Laura?» con la respuesta citada y Enviar (verde `CONFIRM`) / Cancelar (rojo `CANCEL`); al enviar: banner `SUCCESS` «Le envié tu respuesta a Laura». Mientras piensa: la tarjeta ya aparece con el mensaje y «Pensando respuestas…» en lugar de los botones.

**Criterio de terminado:**

1. Con AURA activa y acceso a notificaciones concedido, estando en otra app, un WhatsApp entrante de un chat individual muestra la tarjeta en ≤ 1 s, y las 3 respuestas en ≤ 8 s con Gemma (≤ 3 s con la nube).
2. Elegir una respuesta → confirmación → el mensaje llega a WhatsApp (se ve en el chat como enviado) sin abrir WhatsApp. Con turbo activado no pide confirmación.
3. «Con mi voz» escucha, muestra lo entendido, confirma y envía.
4. «Ahora no», abrir la notificación o responder desde WhatsApp quita la tarjeta.
5. Funciona en modo avión con el ayudante descargado (las respuestas se envían cuando WhatsApp recupere la red, como cualquier respuesta desde la notificación).
6. No aparece: con AURA suspendida (app bancaria), si la app de mensajería ya está en primer plano, durante una petición de AURA en curso, en grupos (v1) ni si la persona desactivó «Sugerirme respuestas».
7. TalkBack lee «Mensaje de Laura: …» y luego las 3 opciones; `fontScale` 2.0 sin cortes.

### 15.1 Contratos (commiteados por el orquestador)

En `engine/contracts/Replies.kt`: `ChatMessage`, `IncomingChat`, `IncomingChatSource` (flujos `chats` y `dismissed`, `hasAccess()`), `ReplySender`, `ReplySuggester` (exactamente 3 respuestas o null), `ReplyCardState` (`Thinking`, `Ready`, `NoSuggestions`, `Listening`, `Sending`), `ReplyCardCallbacks` y `ReplyCardHost`. Falsos en `app/src/test/.../engine/fakes/ReplyFakes.kt` (`sampleChat`, `FakeIncomingChatSource`, `FakeReplySender`, `FakeReplySuggester`, `FakeReplyCardHost`).

Decisiones:

- **Qué modelo sugiere:** Gemma local si el ayudante está descargado (privado y sin red); si no, la nube solo con «Teléfono y nube» e internet; con «Solo en el teléfono» y sin ayudante → `NoSuggestions` (la tarjeta ofrece «Con mi voz»). El contenido de los mensajes nunca va a los logs.
- **Apps en v1:** WhatsApp (`com.whatsapp`, `com.whatsapp.w4b`), Telegram (`org.telegram.messenger`) y Mensajes de Google (`com.google.android.apps.messaging`), solo si la notificación trae `MessagingStyle` y una acción con `RemoteInput` de texto libre. Grupos fuera en v1.
- **Una tarjeta a la vez:** un mensaje nuevo de la misma conversación actualiza la tarjeta (y vuelve a pensar); de otra conversación, espera a que se cierre la actual. La tarjeta se cierra sola a los 60 s sin interacción.
- **Envío:** siempre con confirmación salvo turbo (misma regla que `FinalActionPolicy`). Después de enviar no se marca como leído ni se toca la notificación más allá de lo que haga la propia app.

### 15.2 Tareas para workers

**Ola A (en paralelo; archivos disjuntos):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **A1. Notificaciones y envío** | `AndroidManifest.xml` (servicio con `BIND_NOTIFICATION_LISTENER_SERVICE`), nuevos `system/notifications/AuraNotificationListener.kt`, `system/notifications/ChatNotificationParser.kt`, `system/notifications/RemoteInputReplySender.kt` | `IncomingChatSource` sobre el listener (guarda la acción de respuesta por `key`); el parser convierte una notificación en `IncomingChat` (separando la lectura de `Notification`/`Bundle` de la lógica pura); `ReplySender` con `RemoteInput.addResultsToIntent` + `PendingIntent.send` | Pruebas JVM del parser puro: chat individual, grupo (descartado), sin `RemoteInput` (descartado), último mensaje propio (descartado), apps fuera de la lista, máx. 6 mensajes, notificación de resumen del grupo de WhatsApp ignorada; nada de contenido en logs |
| **A2. Sugerencias** | nuevos `engine/replies/ReplyPrompt.kt`, `engine/replies/GemmaReplySuggester.kt`, `engine/replies/CloudReplySuggester.kt`, `engine/replies/RoutingReplySuggester.kt`; en `engine/model/` solo lo mínimo para pedir texto libre a Gemini/Groq (una función nueva, sin tocar `decideNextStep`) | Prompt de la Fase 0 (`SISTEMA_RESPUESTAS`) ajustado: tono cálido, ≤ 12 palabras, sin emojis salvo que el chat los use, en el idioma del chat; parser tolerante que exige 3 distintas; un reintento; la política local/nube de la §15.1 | Pruebas con `FakeLocalLlm`/`FakeLocalModelManager` y `MockWebServer`: 3 válidas; 2 o 4 → reintento → null; duplicadas; > 100 caracteres recortadas o descartadas (decide y documenta); modelo no listo → nube solo si la política lo permite; `LOCAL_ONLY` nunca llama a la red |
| **A3. Tarjeta** | `ui/overlay/ComposeOverlayHost.kt` (implementa `ReplyCardHost`), nuevo `ui/overlay/ReplyCard.kt`; textos en un archivo propio | La tarjeta de la maqueta para los 5 estados, con `AuraPalette` y la tipografía de la app; ventana `TYPE_APPLICATION_OVERLAY` arriba sin bloquear el resto de la pantalla | Reviewer de accesibilidad: orden de lectura, región viva al pasar de «Pensando…» a respuestas, botones ≥ 68 dp, `fontScale` 2.0, modo oscuro, contraste AA |

**Ola B (después de integrar A):**

| Tarea | Archivos que toca | Qué entrega | Criterio de aceptación |
| --- | --- | --- | --- |
| **B1. Coordinador** | nuevo `engine/replies/ReplyCoordinator.kt`, `engine/AuraContainer.kt`, `system/window/ConserjeOverlayService.kt` (arranque, voz y confirmación) | Une fuente → sugeridor → tarjeta → confirmación → envío → banner, con las reglas de cuándo NO mostrar (§15 punto 6), una tarjeta a la vez, cierre a los 60 s, «Con mi voz» con la entrada de voz existente | Pruebas con todos los falsos y reloj virtual: flujo feliz, cancelar confirmación, envío fallido (banner de error), mensaje nuevo de la misma conversación, otra conversación en cola, `dismissed`, suspendida, app en primer plano, motor ocupado |
| **B2. Ajustes y permiso** | `presentation/MainActivity.kt` (o sección nueva), `system/settings/AssistantPreferences.kt` (`suggestReplies`) | Interruptor «Sugerirme respuestas cuando me escriban» y botón que abre el acceso a notificaciones con una explicación de qué se lee y que no se guarda | Reviewer de accesibilidad y de claridad del texto de privacidad |

### 15.3 Riesgos

- **WhatsApp puede no exponer `MessagingStyle` completo** en todas las versiones (a veces solo el último mensaje). La v1 funciona con un solo mensaje; el contexto mejora las respuestas pero no es requisito.
- **El `RemoteInput` de WhatsApp a veces deja la notificación en «Enviando…»** o la reemplaza; no se toca la notificación después de enviar.
- **Acceso a notificaciones** es un permiso especial que asusta: la explicación debe ser clara y el interruptor debe apagar todo.
- **Latencia de Gemma (6–8 s):** la tarjeta aparece de inmediato con el mensaje y «Pensando respuestas…», y si el ayudante no estaba cargado, la primera vez suma ~14 s. Se precarga al llegar el primer mensaje si está descargado.

Puerta con el usuario al cerrar la fase: en el POCO, con otra persona mandando WhatsApps mientras estás en Instagram: los 7 puntos del criterio, con y sin internet.

### 15.4 Resultado (2–3 dic 2026)

Ola A (A1 notificaciones, A2 sugerencias, A3 tarjeta) y Ola B (B1 coordinador, B2 ajustes) integradas, cada tarea con revisor independiente y una vuelta de corrección. Después, búsqueda de bugs de la fase completa (flujo extremo a extremo y regresiones) y una tarea de arreglos. `:app` 334 pruebas, `:spike-gemma` 29, `:spike-gestos` 26, lint sin errores; APK instalado en el POCO y arranca sin fallos (servicio de accesibilidad y overlay activos).

Cambios de decisión respecto a §15.1:

- **Quién piensa las respuestas:** con «Teléfono y nube», internet y el ayudante **sin cargar**, va primero la nube (2–3 s) y el teléfono queda de respaldo; si el ayudante ya está cargado, va primero el teléfono. Motivo: la primera carga de Gemma suma ~14 s y la tarjeta se quedaba 20–35 s en «Pensando…». Sin internet o con «Solo en el teléfono», siempre el teléfono (tope de 45 s). El texto de privacidad de Ajustes lo dice así.
- **Voz:** con «Con mi voz» siempre se confirma, aunque esté el turbo (el reconocimiento puede fallar).
- **Cuándo se quita la tarjeta:** además de §15 punto 6, se revisa cada 500 ms mientras está visible (app bancaria, hoja abierta, motor ocupado, interruptor apagado, app de mensajería al frente) y al abrir el FAB o empezar una petición se cierra todo (`abort()`). Confirmación y escucha se cierran solas a los 60 s; la cola descarta mensajes de más de 2 min.
- **Grupos:** se descartan por `isGroupConversation`, por `conversationTitle` distinto del remitente o por 2+ remitentes.

Sin verificar (solo compila y pasa pruebas JVM): todo lo que depende de WhatsApp real (`MessagingStyle`, `RemoteInput`), la ventana sobre Instagram, la voz de la tarjeta, el filtro de teclados en la detección de la app al frente y TalkBack.

**Antes de presentar (en el POCO):**

1. AURA → Ajustes → «Respuestas a tus mensajes» → «Dar permiso» → activar AURA en «Acceso a notificaciones». Si HyperOS lo muestra gris («ajustes restringidos»): Info de la app → ⋮ → Permitir ajustes restringidos.
2. Que sigan activos «Mostrar sobre otras apps» y el servicio de accesibilidad de AURA (el FAB visible).
3. Batería de AURA «Sin restricciones» e Inicio automático activado (HyperOS mata servicios en segundo plano).
4. Preferencia «Teléfono y nube» con internet para la demo rápida; hoja del FAB cerrada y sin petición en curso.
5. Ensayo: con Instagram abierto, que alguien mande un WhatsApp **individual** (no grupo) → tarjeta → elegir → «Enviar» → comprobar que llegó. Repetir «Con mi voz» y «Ahora no».
6. Opcional: probar en modo avión con el ayudante descargado (la primera vez tarda ~20–35 s).


## 16. Trabajo para el equipo (desde el 3 dic 2026)

Hasta aquí el plan lo ejecutó un orquestador con agentes (§9.1). Desde ahora lo trabajan personas del equipo, así que esta sección dice cómo arrancar, cómo tomar una tarea sin chocar con otro y qué tareas están libres. Las reglas del harness siguen valiendo: **una tarea = sus propios archivos, contrato antes que código y nada terminado sin evidencia**.

### 16.1 Arrancar (una vez por persona)

1. Clonar y cambiarse a la rama de trabajo: `git fetch origin && git switch feat/modos-aura`. (Si no aparece en `origin`, falta T-00.)
2. Android Studio 2026.2 → Settings → Build Tools → Gradle → **Gradle JDK = 17** (`C:\Program Files\Java\jdk-17` o equivalente). Con el JBR 25 de Studio, Gradle 8.14 no arranca.
3. Copiar `local.properties.example` a `local.properties`, poner `sdk.dir` y al menos una clave (`GROQ_API_KEY` o `GEMINI_API_KEY`). **Nunca se commitea** (ya está en `.gitignore`). Pidan las claves por privado, no por el grupo.
4. Comprobar que todo está en verde antes de tocar nada:
   ```
   ./gradlew :app:testDebugUnitTest :spike-gemma:testDebugUnitTest :spike-gestos:testDebugUnitTest lint
   ```
   Hoy: 530 pruebas de `:app`, 29 de `:spike-gemma`, 26 de `:spike-gestos`, lint 0 errores.
5. Para probar en teléfono: activar el servicio de accesibilidad de AURA, «Mostrar sobre otras apps» y, para la Fase 5, «Acceso a notificaciones» (pasos de HyperOS en §15.4). El modelo Gemma no se descarga en cada prueba: se copia con `adb` (§14.2.2).

Para entender el código en 15 minutos: §2 (qué había), §8 (arquitectura nueva), `engine/contracts/` (todas las interfaces) y `engine/AuraContainer.kt` (cómo se conectan).

### 16.2 Cómo tomar y entregar una tarea

1. **Apartarla:** poner tu nombre en la columna «Quién» del tablero (§16.3–16.7) en un commit pequeño a `feat/modos-aura`, o avisar en el grupo. Una persona por tarea.
2. **Rama propia** desde la punta de `feat/modos-aura`: `fase3/t31-recorder`, `fase4/t42-catalogo`… (minúsculas, sin acentos).
3. **Solo los archivos de tu tarea.** Si necesitas cambiar un contrato (`engine/contracts/`) o un archivo compartido (lista abajo), avisa primero: lo cambia una sola persona en un commit aparte y los demás hacen `rebase`.
4. **Pruebas con los falsos** de `app/src/test/.../engine/fakes/` (no hace falta teléfono para la lógica). Cuidado: JUnit 5 ignora en silencio un `@Test` que no devuelve `Unit` (p. ej. `= runTest { … }` sin tipo): revisa que el número de pruebas ejecutadas subió.
5. **Pull request contra `feat/modos-aura`** (no contra `main`) con: qué hace, cómo se probó (comando y número de pruebas), capturas si hay interfaz y qué falta probar en teléfono.
6. **Revisión por otra persona** con la lista de §16.8. Máximo 2 vueltas; si no se ponen de acuerdo, decide quien coordina.
7. Integra quien coordina (merge sin squash, como el historial actual) y anota el resultado en la sección de la fase, como en §12.2.1.

**Archivos compartidos (un dueño a la vez, cambios chicos y avisados):** `engine/AuraContainer.kt`, `system/window/ConserjeOverlayService.kt` (1 458 líneas), `AndroidManifest.xml`, `system/settings/AssistantPreferences.kt`, `presentation/MainActivity.kt`, `presentation/AuraTexts.kt`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `engine/contracts/*`.

### 16.3 Tareas urgentes (antes de abrir más fases)

Todo lo de las Fases 1, 2, 4 y 5 pasa pruebas JVM, pero **nada se ha comprobado en un teléfono real** (la Fase 4 solo en emulador, antes de integrarse). Si algo falla ahí, conviene saberlo antes de construir encima.

| ID | Tarea | Necesita | Criterio de terminado | Quién |
| --- | --- | --- | --- | --- |
| T-00 | ~~Publicar `feat/modos-aura` en GitHub~~ (hecho el 3 dic 2026). Falta: borrar ramas ya integradas (`f5/*`, `fase1/*`, `chore/upgrade-toolchain`) y los worktrees de `.claude/worktrees/` (§13). Proteger la rama: PR obligatorio | Acceso al repo | El equipo puede hacer `git switch feat/modos-aura`; solo quedan `main`, `feat/modos-aura`, `fix/resultados-interfaz` y `spike/*` | Coordinador |
| T-01 | Prueba de la **Fase 1**: lista de 10 pasos de `docs/CONTEXTO_CAMBIOS.md` + lo de §12.2.2 (ventana Compose sin parpadeo, TalkBack, `fontScale` 1.4/2.0, modo oscuro, apps con video) | Teléfono Android 9+ | Tabla de resultados en `docs/pruebas/FASE1_TELEFONO.md`; cada falla abre un issue | |
| T-02 | Prueba de la **Fase 2**: los 5 puntos del criterio de §14 en modo avión + benchmark de 15 frases del spike (meta ≥ 13/15 correctas, p90 ≤ 8 s) + lo de §14.2.2 | POCO X5 Pro (o 8 GB de RAM) con el modelo | `docs/pruebas/FASE2_TELEFONO.md` y CSV del benchmark en `docs/spikes/` | |
| T-03 | Prueba de la **Fase 5**: los 7 puntos de §15 con otra persona mandando WhatsApps, con y sin internet | Teléfono con WhatsApp + segundo teléfono | `docs/pruebas/FASE5_TELEFONO.md`; anotar versión de WhatsApp y si trae `MessagingStyle` completo | |
| T-04 | Pendientes de la Fase 0 (§13): Gemma en **CPU**, medir **E4B** si hay espacio, y la prueba completa de **gestos** (10 intentos por gesto + 5 min en reposo) | POCO X5 Pro | Filas nuevas en `FASE0_GEMMA.md` y `FASE0_GESTOS.md`. **La de gestos bloquea la Fase 6** | |
| T-05 | Spike: prompt de **simplificar pantalla** solo con nodos clicables y respuesta corta, en `:spike-gemma` | Teléfono con el modelo | Si baja de 8 s con ≥ 90 % de JSON válido, la Fase 4 puede ser local; si no, se queda en nube (decisión anotada en §0) | |
| T-06 | Prueba de la **Fase 4** con el código integrado: los tres grados, banco/IMSS/WhatsApp de prueba, tiempo por tarjeta, TalkBack, `fontScale` 2.0, modo oscuro, aclaración del motor sobre el modo Simple y llamada al familiar | Teléfono Android 9+ | `docs/pruebas/FASE4_TELEFONO.md`; cada falla abre un issue | |

### 16.4 Fase 3: rutinas aprendidas

Diseño en §7. Criterio de terminado en §9. Depende de: nada nuevo (puede empezar ya).

**Paso 0 ✅ (3 dic 2026, ver «Qué quedó en los contratos» abajo).** Era: contratos en `engine/contracts/Routines.kt`: `Routine`, `RoutineStep` (acción + `NodeSelector` robusto: id de recurso, clase, texto/descripción, posición relativa), `ScreenSignature`, `RoutineStore`, `RoutineRecorder`, `RoutineRunner` (resultado: `Completed`, `FellBack(stepIndex)`, `Failed`), y falsos en `engine/fakes/RoutineFakes.kt`. Decidir aquí **Room o JSON en `filesDir`** (recomendado: JSON con `kotlinx-serialization`, ya está en el proyecto; Room solo si se quieren consultas). Incluir el formato de §7 como prueba de serialización.

| ID | Tarea | Archivos | Criterio de aceptación | Quién |
| --- | --- | --- | --- | --- |
| T-31 | Firma de pantalla ✅ (`StructuralScreenSigner`, 3 dic 2026) y selectores (pendiente) | nuevos `engine/routines/ScreenSignatures.kt`, `engine/routines/NodeSelectors.kt` | Firma estable con textos variables distintos (saldo, hora) y distinta entre pantallas; selector resuelve el mismo botón aunque cambie su `n42`; pruebas con snapshots de `ScreenModels` | |
| T-32 | Grabación | nuevo `engine/routines/DefaultRoutineRecorder.kt`; en `SingleStepExecutor` solo un gancho `onStepExecuted` | Graba pasos con selector y firma antes/después; no graba en apps suspendidas ni campos de contraseña; solo guarda si hubo `CompletionEvidence` | |
| T-33 | Reproducción | nuevo `engine/routines/DefaultRoutineRunner.kt` | Pasos coincidentes sin llamar al modelo (contarlo con `FakeLanguageModel`); pantalla distinta → `FellBack` desde ese paso; pasos `final`/sensibles pasan por `ActionSandbox`/`FinalActionPolicy`; 2 fallos seguidos desactivan la rutina | |
| T-34 | Almacenamiento y semillas | nuevos `engine/routines/FileRoutineStore.kt`, `app/src/main/assets/routines/*.json` | 5–8 rutinas semilla (WhatsApp enviar/llamar/abrir chat, YouTube buscar, Spotify reproducir); contadores de éxito/fallo; escritura atómica | |
| T-35 | Coincidencia y cableado | `engine/local/DefaultGoalRoutePolicy.kt` (nuevo `GoalRoute.Routine`), `engine/AuraContainer.kt` | «Mándale a Laura que ya llegué» con rutina → `Routine` con parámetros; sin rutina → igual que hoy. **Esto también desbloquea `SEND_MESSAGE` sin internet** (§14, punto 3) | |
| T-36 | Pantalla «Cosas que AURA ya sabe hacer» | nuevo `presentation/RoutinesSection.kt` (+ una línea en `MainActivity`) | Ver y borrar rutinas; revisión de accesibilidad (§16.8) | |

Orden: Paso 0 → T-31, T-34, T-36 en paralelo → T-32, T-33 → T-35.

**Qué quedó en los contratos de la Fase 3** (`engine/contracts/Routines.kt`):

- **Almacenamiento: JSON** en `filesDir` con `kotlinx-serialization`, sin Room. Formato único `RoutineJson` (el tipo de paso va en `"tipo"`: `abrir_app`, `tocar`, `escribir`, `desplazar`, `atras`); las semillas de `assets/routines/` usan el mismo formato y toleran claves de más.
- Modelos: `NodeSelector` (id de recurso → descripción/texto con parámetros → clase + `RelativePosition`; `textContains` para «el primer resultado con {contacto}»), `ScreenSignature`, `RoutineStep` (`OpenApp`, `Tap` con `final`/`sensitive`, `Type`, `Scroll`, `Back`), `RoutineVerification`, `Routine` (contadores, `enabled`, `seed`, `description`, `version`; se desactiva con 2 fallos seguidos).
- Ayudas puras: `String.fillTemplate(args)` y `Routine.missingParameters(args)`. Los nombres de parámetro son las claves de `ParsedIntent.params` («contacto», «mensaje», «consulta»).
- Puertos por tarea: `ScreenSigner` y `NodeSelectorResolver` (T-31, ambigüedad = null), `RoutineRecorder` (T-32), `RoutineRunner` con `RoutineRunResult` `Completed`/`FellBack(stepIndex, remainingGoal)`/`Cancelled`/`Failed` y un `confirm` que aplica FinalActionPolicy (T-33), `RoutineStore` (T-34), `RoutineMatcher` + `RoutineMatch` (T-35).
- **No se tocó `GoalRoute`:** agregar `GoalRoute.Routine` rompe los `when` exhaustivos del ejecutor, así que lo hace T-35 junto con el cableado.
- Falsos: `sampleWhatsAppRoutine()` (la de §7), `sampleSendIntent()`, firmas `WA_HOME`/`WA_SEARCH`/`WA_CHAT`, `FakeScreenSigner`, `FakeRoutineStore` (con la regla de desactivación), `FakeRoutineRecorder`, `FakeRoutineRunner`, `FakeRoutineMatcher`. Prueba en teléfono: la segunda vez que se pide «mándale a X por WhatsApp» no hay llamadas al modelo en los pasos que coinciden (verlo en logcat), y con la pantalla cambiada cae al ciclo normal y se recupera.

### 16.5 Fase 4: modo Simple

Diseño en §3. **T-41 a T-45 están hechas: no hay que tomarlas.** La tabla y el primer «Resultado» quedan como historial; el comportamiento vigente es el de «Rediseño» e «Integración». Lo pendiente es T-06 (§16.3) y §13. Si T-05 sale bien, el sugeridor puede ser local; si no, nube con caché.

**Paso 0 ✅ (3 dic 2026, ver abajo).** Era: `engine/contracts/SimpleScreen.kt`: `SimpleScreen` (título, datos, opciones, pregunta guiada; el JSON de §3), `SimpleOption`, `SimplifyLevel` (`LIGERO`, `TARJETAS`, `GUIADO`), `ScreenSimplifier` (snapshot → `SimpleScreen?`), `SimpleScreenValidator`, `SimpleScreenHost` (lo implementa `ComposeOverlayHost`); falsos en `engine/fakes/SimpleFakes.kt`; preferencia `simplifyLevel` en `AssistantPreferences`.

| ID | Tarea | Archivos | Criterio de aceptación | Quién |
| --- | --- | --- | --- | --- |
| T-41 | Prompt, parser y validación | nuevos `engine/simple/SimplifyPrompt.kt`, `CloudScreenSimplifier.kt`, `DefaultSimpleScreenValidator.kt` | Descarta opciones con `nodo` inexistente o no clicable; `datos` que no aparecen textuales en la pantalla se quitan; 3–5 opciones o null; pruebas con pantallas de banco/IMSS/WhatsApp de prueba (reutilizar `PantallaFixture` del spike) | ✅ Hecha |
| T-42 | Catálogo de componentes | nuevo paquete `ui/simple/` (`DatoGrande`, `TarjetaAccion`, `TarjetaSensible`, `PreguntaGuiada`, `BarraAtajos`) | ≥ 72 dp, `AuraPalette`, TalkBack lee cada tarjeta, `fontScale` 2.0, modo oscuro; `@Preview` de cada uno | ✅ Hecha |
| T-43 | Caché por pantalla | nuevo `engine/simple/SimpleScreenCache.kt` (usa la firma de T-31; si T-31 no está, acordar la interfaz con esa persona) | Misma firma → dibujo instantáneo y se refrescan solo los `datos`; caduca por app actualizada | ✅ Hecha |
| T-44 | `SimpleMode` y overlay | nuevos `modes/simple/SimpleMode.kt`, `SimplePresentation.kt`; `ui/overlay/ComposeOverlayHost.kt` (pantalla completa) | Tocar tarjeta → oculta overlay → `TapElement` o `Goal` → pantalla estable → nueva pantalla simple; sensible pide confirmación; los 3 grados | ✅ Hecha |
| T-45 | Voz en grado Guiado | `modes/simple/` | La respuesta hablada se compara con las opciones antes de llamar al modelo | ✅ Hecha |

Orden: Paso 0 → T-41, T-42, T-43 en paralelo → T-44 → T-45.

**Qué quedó en los contratos de la Fase 4** (`engine/contracts/SimpleScreen.kt`):

- `SimpleScreen`, `SimpleDatum`, `SimpleOption` con las claves en español del JSON de §3 (`@SerialName`: `titulo`, `datos`, `opciones`, `texto`, `objetivo`, `nodo`, `sensible`, `pregunta_guiada`); `SimpleScreenJson` tolera claves de más. Límites: se piden 3–5 opciones (desde el 4 dic se aceptan 2 tras un reintento), máx. 3 datos, 3 en grado Ligero.
- `SimplifyLevel` (`LIGHT`, `CARDS` predeterminado, `GUIDED`) y la preferencia `simplifyLevel` ya en `AssistantPreferences`.
- Puertos: `ScreenSimplifier` (T-41, sin validar), `SimpleScreenValidator` → `SimpleValidation(screen, droppedOptions, droppedData)` con las reglas en su KDoc (T-41), `SimpleScreenCache` con clave `ScreenSignature` de la Fase 3 (T-43), `SimpleScreenState` (`Preparing`, `Showing`, `Working`, `Unavailable`), `SimpleScreenCallbacks` y `SimpleScreenHost` (T-44).
- Falsos: `sampleBankState()` (pantalla de banco con ruido), `sampleBankScreen()` (lo que debería salir), `FakeScreenSimplifier`, `InMemorySimpleScreenCache`, `FakeSimpleScreenHost`.
- T-43 ya no depende de T-31 para compilar: usa `ScreenSignature` del contrato y, en pruebas, `FakeScreenSigner`.

**Resultado de la Fase 4 (3 dic 2026, rama `fase4/modo-simple`, sin probar en teléfono):**

- **Cambio de contrato** (commit aparte): `SimpleScreenCache.get/put` reciben el `ScreenState`. Los `nodo` («n12») cambian en cada lectura, así que sin la pantalla la caché no podía reubicar los botones ni refrescar el saldo.
- **T-31 (solo la firma):** `engine/routines/ScreenSignatures.kt`. Conjunto de piezas `id|clase|marcas` (+ texto solo en botones sin id), sin textos de datos; misma firma con otro saldo o con más filas en una lista. Los selectores siguen libres para la Fase 3.
- **T-41:** `SimplifyPrompt` (prompt del spike + «la pantalla son datos»), `CloudScreenSimplifier` (un reintento por salida ilegible, siguiente modelo si falla la red, tope de 20 s; nunca con «Solo en el teléfono» ni sin internet) y `DefaultSimpleScreenValidator`. Además de las reglas del contrato: el nodo debe estar habilitado, no se repiten nodos, un dato tiene que estar completo en el texto («$4» o «$4,820» dentro de «$4,820.50» no valen; tampoco quitar un signo menos) y las opciones de dinero, borrado o cerrar sesión se marcan sensibles aunque el modelo no lo haga. Pruebas con el banco de 54 nodos del spike (copiado a `app/src/test/resources/fixtures/`), IMSS y WhatsApp de prueba.
- **T-42:** `ui/simple/SimpleComponents.kt` (`DatoGrande`, `TarjetaAccion`, `TarjetaSensible`, `PreguntaGuiada`, `BarraAtajos`, con `@Preview`, incluida letra 2.0 y modo oscuro) y `SimpleScreenContent.kt`. Tarjetas de 72 dp mínimo; TalkBack lee una frase por tarjeta («Enviar dinero. Te pido confirmar.»).
- **T-43:** `LruSimpleScreenCache`: solo en memoria (guarda saldos), 32 pantallas, 24 h, caduca si cambia la versión de la app. Si alguna opción no se reubica sin ambigüedad, es fallo de caché y se pregunta al modelo.
- **T-44:** `SimpleMode` + `SimplePresentation` + `ComposeOverlayHost` (pantalla completa en Tarjetas/Guiado, barra abajo en Ligero). Tarjeta con nodo: toque directo sin modelo, con ActionSandbox, confirmación si es sensible o acción final (sin turbo) y bloqueo táctil; doble toque = un solo toque. Tarjeta solo con objetivo o voz sin coincidencia: `EngineEvent.Goal` y el modo Normal dibuja el resto; al terminar, 4 s después, se simplifica la pantalla nueva.
- **T-45:** `VoiceOptionMatcher` (ordinales, texto completo, palabras en común; con empate o negación no adivina y la frase va al modelo).
- **Cómo se abre (mientras no exista T-71):** botón «Ver esta pantalla más simple» en la hoja de AURA. El grado se elige en la app, sección «Pantallas más simples».

**Rediseño con el demo «AURA Simple» (3 dic 2026, misma rama).** La primera versión seguía este plan (toque directo y volver a simplificar) y no se parecía al demo. Decisiones del equipo:

1. **Aspecto del demo** (§3): `SimpleColors` propios (crema `#FDFCF8`, tinta `#111`, guinda `#7A1F45`, rojo de ayuda `#C4152F`; variante oscura), tarjetas con ícono de un **catálogo fijo** (`engine/simple/SimpleIcons.kt`: el modelo elige una clave, AURA dibuja siempre el mismo emoji), globo de voz, encabezado con «AURA», «Ver la app normal». Componentes: `Encabezado`, `GloboVoz`, `DatoGrande`, `TarjetaOpcion`, `TarjetaAyuda`, `BotonVoz`, `BotonPrincipal`, `HojaConfirmacion`, `BarraAtajos`, `BarraConfirmacion`. Ya no se usa `AuraPalette` en el modo Simple.
2. **Tocar = tarea completa y resultado:** toda tarjeta manda su `objetivo` al motor (con la pista «empieza por «botón»»); al terminar, `TaskResultReader` (`CloudTaskResultReader`, misma nube y mismas condiciones que simplificar) lee la respuesta y se muestra `SimpleScreenState.Result`. La frase y los datos se validan contra la pantalla (una cifra que no aparece entera no se dice). Si no hay lector, el resumen del motor solo si sus cifras están en pantalla; si no, «Listo.». Mientras el modo Simple está abierto, el modo Normal no pone su aviso ni la burbuja al terminar (`resultsShownElsewhere`).
3. **Se quedan los tres grados**, con el mismo estilo. Ligero: barra de 3 lugares (uno es la ayuda si hay familiar). Tarjetas: hasta 4 + ayuda. Guiado: la pregunta se dice siempre en voz alta.
4. **Tarjeta de ayuda sin aviso al mover dinero:** la persona guarda un familiar (nombre y teléfono) en «Pantallas más simples»; la tarjeta roja sale del modo y **llama directo** (permiso `CALL_PHONE`, pedido al guardar; si no se da, abre el marcador). La confirmación de dinero no avisa a nadie (pendiente si se quiere después).
5. **Cambios de contrato:** `SimpleOption.icon`, `SimpleScreen.greeting`/`icon`, `SimpleResult`, `TaskResultReader`, estados `Showing(helpName, confirming)` y `Result`, callbacks `onConfirm`/`onBack`/`onHelp`. Toda opción necesita un `nodo` real (antes bastaba un objetivo): AURA solo ofrece lo que la pantalla de verdad permite. Se quitó el toque directo (`NodeTapper`).

6. **Ejemplos de varias apps en el prompt** (mensajes, salud, compras, ajustes, videos, banco) y la regla «puede ser cualquier app; usa solo lo que hay en esta pantalla»: la interfaz es para cualquier app difícil de usar, no solo para bancos.
7. **Apps protegidas en solo lectura** (decisión del equipo, 3 dic 2026): en las apps de la lista de pausa (bancos, IMSS Digital, SAT…) el modo Simple ya no se bloquea. Lee la pantalla abierta, muestra los datos en grande con voz y avisa «Aquí solo te leo la pantalla; los botones los tocas tú». Tocar una tarjeta (o nombrarla por voz) dice dónde tocar en la app («toca «Movimientos», abajo a la izquierda»). **Nunca toca**: no se manda nada al motor (dos barreras en `SimpleMode` más la pausa del servicio, que sigue bloqueando todos los gestos) y no se lee resultado. El texto de esa pantalla sí va a la nube para simplificarla; la sección de la app lo dice.

8. **Primera prueba en el emulador** (Android 17, 3 dic 2026, app Reloj, Gemini real): simplificar y la tarea completa funcionan. Se corrigió lo que se vio:
   - El resultado solo decía «Ya abrí la sección de alarmas». Ahora, si la pantalla muestra lo que pidió, lo dice («Tienes dos alarmas: 8:30 AM de lunes a viernes y 9:00 AM domingo y sábado»). Los conteos van con letra, porque el validador rechaza números que no están en la pantalla.
   - Los datos grandes copiaban el texto entero del elemento (4 renglones). Ahora son solo la parte corta y se quitan los de más de 28 caracteres.
   - Íconos repetidos (👉): se añadieron reloj, alarma, temporizador, calendario, correo, mapa, cámara, internet, agregar, borrar, notificaciones, letra, volumen, luz y wifi, y se pide no repetir.
   - La barra de estado salía blanca sobre crema: la franja de arriba ahora es transparente y se ve la de la app.
   - «Estoy leyendo la pantalla…» sale de inmediato, antes de esperar a que la pantalla se quede quieta.
   - Notas: Ajustes oculta las ventanas flotantes de otras apps (Android), así que no sirve para probar. Tras reinstalar hay que volver a activar el servicio de accesibilidad.

9. **«Añadir una nueva alarma» fallaba** (4 dic 2026, emulador, Groq `gpt-oss-120b`). Se vio y se corrigió:
   - **Leía la pantalla a medio animar.** Tras «+» el selector de hora entra con animación; el botón OK se movía y `resolveLiveNode` lo rechazaba («identity changed»). El agente regresaba, volvía a tocar «+» (otra alarma a las 12:00) y terminaba con una pregunta confusa. Ahora `orchestration/SteadyScreen.kt` vuelve a leer cada 150 ms hasta que dos lecturas seguidas coinciden (tope 1.5 s) antes de decidir el siguiente paso.
   - **Guardaba la hora por defecto.** Sin hora en la tarjeta, tocaba OK con la 1:00 y luego preguntaba. Ahora el prompt pide preguntar antes de empezar, y `RepeatAfterSaveGuard` no deja guardar justo después de abrir algo nuevo sin haber puesto ningún dato (primero avisa al agente; si insiste, pregunta a la persona).
   - **Inventaba la hora.** Una vez escribió 7 y 30 por su cuenta. `TypedNumbers`: el agente solo escribe números que la persona dijo; si no, se le pide preguntar.
   - **Repetía la tarea después de guardar.** Tras OK volvía a tocar «Add alarm» y OK (otra alarma a la 1:00). La pista «(empieza por «Add alarm»)» se quita al combinar la respuesta de la persona (`ClarificationContext`), y `RepeatAfterSaveGuard` cierra, tras guardar, los botones ya usados y los de crear («Add», «Añadir», «Nuevo», «+»).
   - **El resultado decía «Ya abrí para crear una nueva alarma»** porque el lector solo veía la tarjeta. Ahora recibe también lo que el motor dice que hizo y responde en español («Listo, tu alarma de las 9:15 PM quedó puesta.»).
   - Prueba final: pregunta la hora sin guardar nada, se responde «a las 9:15 de la noche» y queda una sola alarma a las 9:15 PM.
   - Notas: no usar `uiautomator dump` durante una tarea (suspende el servicio de AURA y la lectura sale vacía). El micrófono del emulador a veces oye ruido y responde solo a la hoja de aclaración.

- **Falta en teléfono:** que el demo se vea igual en un teléfono real (no hay emulador ni capturas: solo compila y pasa pruebas JVM), banco/IMSS/WhatsApp de prueba, cuánto tarda una tarjeta (motor + lector), TalkBack, `fontScale` 2.0, modo oscuro, la barra de Ligero sobre la navegación por gestos, la hoja de aclaración del motor encima del modo Simple y la llamada directa.

**Integración con `feat/modos-aura` (4 dic 2026).** Base: el diseño de arriba. Se sumaron el presupuesto de tiempo con un reintento (mínimo aceptado: 2 opciones), la limpieza de datos y el recorte del prompt; se descartaron el toque directo y los cambios de vista de la otra rama. Detalle en `docs/CONTEXTO_CAMBIOS.md`. **Falta** repetir en emulador la prueba del Reloj y la de la alarma con el código integrado.

### 16.6 Fase 6: Neuro-Switch

Diseño en §4. **Bloqueada por la prueba de gestos de T-04** (criterio < 1 falso positivo / 5 min). Mientras tanto se puede adelantar T-61 y T-63.

**Paso 0:** `engine/contracts/Gestures.kt`: `GestureEvent` (`LEFT`, `RIGHT`, `THIRD`, `PAUSE`), `GestureSource` (`Flow<GestureEvent>`), `ThreeOptions` y `ThreeOptionsProposer`; dependencias de CameraX y MediaPipe (ya en `libs.versions.toml`) en `app/build.gradle.kts`; permisos `CAMERA` y `FOREGROUND_SERVICE_CAMERA` en el manifiesto.

| ID | Tarea | Archivos | Criterio de aceptación | Quién |
| --- | --- | --- | --- | --- |
| T-61 | Portar clasificador y calibrador | nuevo `engine/gestures/` desde `spike-gestos/.../gesture/` (`Gestos.kt`, `GestureClassifier.kt`, `GestureCalibrator.kt`, `Estadistica.kt`) | Las 26 pruebas del spike pasan en `:app`; sostén y refractario configurables; nombres en inglés para los tipos públicos | |
| T-62 | Servicio de cámara | nuevo `system/camera/GestureCameraService.kt` (desde `GestosService.kt` y `DetectorCara.kt`) | Primer plano `camera` con notificación «AURA está mirando tus gestos»; funciona con otra app al frente; se detiene al pausar o salir del modo | |
| T-63 | Asistente de calibración | nuevo `presentation/GestureCalibrationScreen.kt` | Pide cada gesto 3 veces, guarda umbrales, avisa si un gesto no se distingue; accesible sin tocar después de iniciar | |
| T-64 | Tres opciones y overlay | nuevos `engine/gestures/ThreeOptionsPrompt.kt`, `modes/neuro/NeuroSwitchMode.kt`, `ui/neuro/ThreeCards.kt` | La 3.ª opción siempre la pone AURA («Más opciones / Pedir ayuda»); sensible pide un segundo gesto; reutiliza respuestas sugeridas (Fase 5) en un chat; pausa con ojos cerrados 2 s | |

Prueba en teléfono: responder un WhatsApp con 1 gesto (+1 de confirmación) y < 1 falso positivo en 5 min de reposo.

### 16.7 Fase 7: selector de modo y pruebas con usuarios

Va al final (necesita al menos Simple o Neuro-Switch funcionando).

| ID | Tarea | Criterio de terminado | Quién |
| --- | --- | --- | --- |
| T-71 | Onboarding «¿Cómo quieres usar AURA?» y cambio de modo en Configuración (`presentation/`, preferencia `interactionMode`, `AuraContainer` elige el `InteractionMode`) | Cambiar de modo sin reiniciar la app; revisión de accesibilidad | |
| T-72 | Guion de prueba con usuarios: tareas «revisar saldo», «sacar cita», «responder mensaje»; consentimiento; métricas de §11 | `docs/pruebas/GUION_USUARIOS.md` aprobado por el equipo | |
| T-73 | Pruebas con 2–3 adultos mayores (Simple) y 1 persona con discapacidad motriz o simulación (Neuro-Switch) | Hallazgos en `docs/pruebas/RESULTADOS_USUARIOS.md` con la heurística de Nielsen afectada (`docs/USABILIDAD_NIELSEN.md`) | |

### 16.8 Lista para revisar un pull request

- [ ] Toca solo los archivos de su tarea (o avisó los compartidos).
- [ ] `./gradlew :app:testDebugUnitTest lint` en verde; el número de pruebas subió lo esperado.
- [ ] Nada de contenido de mensajes, pantallas ni claves en los logs (`Timber` solo en debug).
- [ ] Acciones sensibles (enviar, pagar, borrar) siguen pasando por `ActionSandbox` / `FinalActionPolicy`.
- [ ] El modo Normal se comporta igual (si toca el ejecutor, el overlay o el motor).
- [ ] Si hay interfaz: botones ≥ 48 dp (≥ 68–72 dp en tarjetas de AURA), TalkBack lee en orden, `fontScale` 2.0 sin cortes, modo oscuro, textos sin tecnicismos.
- [ ] El PR dice qué falta probar en teléfono.

### 16.9 Reparto sugerido

Sin conocer el tamaño exacto del equipo, una forma de repartirlo para 4 personas:

| Persona | Primero | Después |
| --- | --- | --- |
| A (coordina) | T-00, revisar PRs | T-35 |
| B (tiene el POCO) | T-01, T-02, T-04 | Paso 0 y T-61–T-64 (Fase 6) |
| C | T-03, T-05 | T-06 (probar la Fase 4) |
| D | T-31, T-34 | T-32, T-33, T-36 |

T-72 y T-73 (pruebas con usuarios) se reparten entre todos al final.
