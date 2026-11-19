# Plan: AURA con modos (Simple y Neuro-Switch), Gemma 4 local y rutinas aprendidas

Fecha: 18 de noviembre de 2026.
Rama: `feat/modos-aura` (sale de `fix/resultados-interfaz`, commit `ce8a24c`).
Origen: *Proyecto 2: Definición de propuestas con Design Thinking* (AURA Lab, IHC 6BM2).

## 1. Objetivo

Convertir AURA en un **motor de accesibilidad con modos**. El motor (leer pantalla → decidir → validar → ejecutar) es el mismo; lo que cambia por persona es cómo se presenta la pantalla y cómo se dan las instrucciones.

| Modo | Persona | Entrada | Qué ve | Estado hoy |
| --- | --- | --- | --- | --- |
| Normal | Cualquiera | Voz o texto | La app tal cual | Existe |
| Simple | Don Roberto | Toca tarjetas grandes o voz | Interfaz nueva generada desde la pantalla | Nuevo |
| Neuro-Switch | Ricardo | 3 micro-gestos faciales | 3 tarjetas con acciones completas | Nuevo |

Además, en este upgrade:

- **Gemma 4 local** como modelo en el teléfono, con la nube como respaldo.
- **Rutinas aprendidas** ("skills"): repetir una tarea ya resuelta sin volver a razonar toda la pantalla.
- **Respuestas sugeridas** (idea 2 de Dylan): proponer 3 respuestas completas a un mensaje recibido.
- Un cambio de arquitectura para que todo lo anterior encaje (sección 7).

Fuera de alcance: ECO (es hardware y un proyecto aparte), detector de fraude, aviso a familiar y gesto de auxilio. Quedan anotados en el Roadmap.

## 2. Cómo funciona hoy (lo que se reutiliza)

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

AURA lee la pantalla de la app abierta, un modelo decide qué es lo importante y AURA dibuja **una pantalla nueva propia**: pocas tarjetas grandes, lenguaje cotidiano, alto contraste y siempre el mismo diseño, sin importar la app. Al tocar una tarjeta, AURA hace los toques reales en la app original. Ejemplo del PDF: la app del banco con 40+ elementos se convierte en «Tu saldo $4,820», «Pagar un servicio», «Enviar dinero (te pido confirmar)», «Hablar con el banco».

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
   Cada opción apunta a un nodo real (`nodo`) o a un objetivo de varios pasos (`objetivo`) que se resuelve con el ciclo normal o con una rutina aprendida.
2. **Validación antes de dibujar**: se descarta toda opción cuyo `nodo` no exista en el snapshot actual o no sea clicable; los `datos` deben aparecer textualmente en la pantalla (evita que el modelo invente un saldo).
3. **Catálogo fijo de componentes Compose** (`presentation/simple/`): `DatoGrande`, `TarjetaAccion`, `TarjetaSensible`, `PreguntaGuiada`, `BarraAtajos`. Mismos tamaños (mín. 72 dp), tipografía y colores en todas las apps.
4. **Overlay a pantalla completa** con `ComposeView` en `TYPE_ACCESSIBILITY_OVERLAY` (requiere `ViewTreeLifecycleOwner` y `SavedStateRegistryOwner` propios del servicio).
5. **Caché por pantalla**: clave = paquete + firma estructural de la pantalla (ids de recurso y clases, sin textos variables). Si la firma ya se simplificó, se dibuja al instante y se refrescan solo los `datos`.
6. **Ejecución**: tocar tarjeta → oculta el overlay → `TapElement` o ciclo multi-paso → al estabilizarse la pantalla, se genera la siguiente pantalla simple. Lo sensible pasa por `ActionSandbox` como hoy.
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

- **Gemma 4 E2B** (variante «efectiva» de ~2B pensada para móvil) como modelo local predeterminado; **E4B** opcional en teléfonos con ≥ 8 GB de RAM.
- Runtime: **LiteRT-LM** (sucesor de MediaPipe LLM Inference) con el modelo en formato `.litertlm`, aceleración GPU y respaldo CPU.
- Descarga del modelo la primera vez (no va dentro del APK; pesa del orden de 1.5–3 GB según cuantización), con pantalla de progreso y opción «solo con Wi-Fi».

> **Por verificar en la Fase 0** (la búsqueda web se interrumpió durante la redacción): nombre exacto del artefacto en Hugging Face / Kaggle, tamaño, RAM mínima, soporte de *function calling* o salida JSON restringida en LiteRT-LM, y licencia de uso de Gemma 4.

### Qué hace el modelo local y qué la nube (`ModelRouter`)

| Tarea | Local (Gemma 4) | Nube (Gemini/Groq) |
| --- | --- | --- |
| Clasificar la intención (`classifyIntent`) | Sí | Respaldo |
| Respuestas sugeridas | Sí | Respaldo |
| Simplificar una pantalla (Simple / 3 opciones) | Sí, con pantallas ≤ 60 nodos | Pantallas grandes o si la validación falla |
| Navegación multi-paso en apps desconocidas | Primer intento | Si el local se equivoca 2 veces o no hay rutina |
| Sin conexión | Todo lo anterior | — |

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
| 0. Spikes (1 semana) | Gemma 4 E2B con LiteRT-LM en un teléfono real: latencia, RAM, JSON válido. Face Landmarker + CameraX en servicio de primer plano sobre otra app. | Tabla de mediciones en `docs/`; decisión E2B/E4B y umbrales iniciales de gestos. |
| 1. Arquitectura | `AuraEngine`, `EngineState`, `InteractionMode`, `ModelRouter`, `LanguageModel`; `NormalMode` envuelve el comportamiento actual. Pantalla estable por eventos. | El modo Normal se comporta igual que hoy; pruebas actuales en verde; pruebas nuevas del motor con fakes. |
| 2. Gemma local | `GemmaLocalModel`, descarga del modelo, preferencia local/nube, enrutamiento de `classifyIntent`. | «Abre WhatsApp» y clasificación de intención funcionan en modo avión. |
| 3. Rutinas | `RoutineRecorder`, `RoutineRunner`, almacenamiento, rutinas semilla, caída al ciclo normal, pantalla de gestión. | Segunda ejecución de «mándale a X por WhatsApp» sin llamadas al modelo en pasos coincidentes; prueba con pantalla cambiada que cae al ciclo y se recupera. |
| 4. Modo Simple | Contrato `present_simple_screen`, validación, catálogo Compose, overlay completo, caché, grados Ligero/Tarjetas/Guiado, voz. | Banco/IMSS/WhatsApp de prueba muestran 3–5 tarjetas válidas; ninguna tarjeta apunta a un nodo inexistente; lo sensible pide confirmación. |
| 5. Respuestas sugeridas | Detección de chat, 3 respuestas, integración en los tres modos. | En un chat con mensaje entrante aparecen 3 respuestas y el envío respeta la confirmación. |
| 6. Neuro-Switch | Servicio de cámara, calibración, clasificador con sostén y refractario, overlay de 3 tarjetas, confirmación por gesto, pausa. | Responder un WhatsApp con 1 gesto (+1 de confirmación); falsos positivos < 1 por 5 min en reposo durante la prueba. |
| 7. Selector de modo y validación | Onboarding «¿Cómo quieres usar AURA?», cambio de modo en Configuración, pruebas con usuarios (siguientes pasos del PDF). | Pruebas con 2–3 adultos mayores (Simple) y una persona con discapacidad motriz o simulación (Neuro-Switch); hallazgos en `docs/`. |

**Estado de la Fase 0 (18 nov 2026):** código integrado en `feat/modos-aura` (`868c736`) tras una ronda de revisión por rama. Módulos `:spike-gemma` y `:spike-gestos` compilan; 29 y 26 pruebas en verde; `:app` sigue en verde (43). Hallazgos en `docs/spikes/FASE0_GEMMA.md` y `docs/spikes/FASE0_GESTOS.md`. **Pendiente:** correr ambos spikes en un teléfono real y llenar sus tablas de resultados. **Decisión para la Fase 1/2:** LiteRT-LM 0.19.1 exige Kotlin ≥ 2.3 (trae 2.4); el proyecto usa 2.0.21. Recomendación: subir Kotlin, el plugin de Compose y AGP en una tarea aparte antes de integrar Gemma en `:app`, en lugar de extender `-Xskip-metadata-version-check`. Requisito previo: el equipo usa Android Studio 2023.1 (Hedgehog), que solo soporta hasta AGP 8.2; por eso el proyecto bajó de AGP 8.7.3 a 8.2.2 y necesita `android.suppressUnsupportedCompileSdk=35`. Kotlin 2.4 exige AGP ≥ 8.5.2. Ruta propuesta: actualizar Android Studio a la estable actual → AGP 8.13.x + Gradle 8.13 + Kotlin 2.4 (plugin de Compose igual) → quitar el `suppressUnsupportedCompileSdk`. AGP 9 (Kotlin integrado, DSL nuevo) queda como migración aparte.

**Hecho (18 nov 2026, `86bdbdd`):** AGP 8.13.2, Gradle 8.14.7 y Kotlin 2.4.21, coroutines 1.11.0; sin `suppressUnsupportedCompileSdk` ni `-Xskip-metadata-version-check`. Revisión aprobada sin hallazgos; 43 + 26 + 29 pruebas en verde. En Android Studio 2026.2 el *Gradle JDK* debe ser 17 o 21 (Gradle 8.14 no corre con JDK 25).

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

## 10. Dependencias nuevas (a confirmar versiones en Fase 0)

- `com.google.ai.edge.litertlm` (LiteRT-LM para Android) o el runtime equivalente que publique Google para Gemma 4.
- `com.google.mediapipe:tasks-vision` (Face Landmarker) + modelo `face_landmarker.task` en `assets/`.
- `androidx.camera:camera-camera2`, `camera-lifecycle`.
- `androidx.room` (rutinas y caché de pantallas).
- Permisos: `CAMERA`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CAMERA`, `POST_NOTIFICATIONS`.

## 11. Métricas

- Tiempo para completar «revisar saldo», «sacar cita» y «responder mensaje» con y sin el modo correspondiente.
- Toques/gestos por tarea (Neuro-Switch: meta 1 decisión = 1 gesto).
- Porcentaje de pasos resueltos por rutina vs. por modelo; latencia por paso local vs. nube.
- Tarjetas descartadas por validación (modelo apuntando a nodos inexistentes).
- Falsos positivos de gestos por minuto en reposo.
