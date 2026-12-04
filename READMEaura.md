# AURA — MVP

> **Documento historico.** Es la especificacion original del MVP y ya no describe el codigo actual (por ejemplo, no usa Lynx JS ni TypeScript). Para el estado actual ver [README.md](README.md) y [docs/PLAN_MODOS_AURA.md](docs/PLAN_MODOS_AURA.md).

**Asistente de Usabilidad y Rescate Autónomo**

Este documento es la especificación funcional y técnica completa del **MVP (Fase 1)**. Está escrito para que un agente de desarrollo (o un equipo humano) pueda implementar el producto sin ambigüedad.

**Cambio de arquitectura respecto a la v1 de este documento:** el MVP ya no se basa en un catálogo fijo de funciones predefinidas por app. AURA es un **agente general de pantalla**: percibe la interfaz actual (estructura de accesibilidad, con visión como respaldo), decide qué tocar/escribir para acercarse al objetivo, ejecuta, vuelve a percibir, y repite hasta terminar la tarea — sin importar la app, incluso si esa app no tiene ningún método o Intent público para la acción pedida. Esta decisión fue tomada explícitamente por el equipo de producto asumiendo el costo de ingeniería adicional que implica; ver Sección 15 para el detalle de ese trade-off.

---

## 1. Qué es AURA (en una frase)

AURA es un agente de accesibilidad para Android que ve la pantalla del teléfono como la vería una persona, entiende instrucciones en lenguaje natural, y navega cualquier app tocando, escribiendo y desplazándose por sí mismo hasta cumplir el objetivo — todo mientras bloquea físicamente la pantalla para que el usuario no interfiera ni se equivoque durante la ejecución.

**El diferenciador no negociable del MVP:** el bloqueo visible de pantalla (`AGENT_ACTIVE_LOCKED`) durante la ejecución. Sin él, esto es "un agente de UI automation más" (categoría que ya existe en investigación e industria); con él, es un producto de seguridad para adultos mayores. No se recorta bajo ninguna circunstancia.

---

## 2. Alcance del MVP

**Objetivo del MVP:** validar, con un experimento controlado frente a un grupo sin AURA, que el sistema **reduce errores de navegación medibles** en adultos mayores, operando sobre apps reales sin necesitar integración previa con ellas.

**Incluye:**
- Invocación por voz tipo Push-to-Talk.
- Percepción de pantalla vía árbol de accesibilidad (método principal) con respaldo por visión (screenshot + modelo multimodal) cuando el árbol no es utilizable.
- Ciclo de Percepción-Acción con límite de pasos y detección de bucles (Sección 7).
- Catálogo de acciones primitivas de navegación (Sección 9) — no funciones específicas por app.
- Modo de Ejecución Segura con bloqueo táctil real durante todo el ciclo, no solo en la acción final.
- **Android únicamente en esta fase** (ver Sección 15 sobre por qué iOS no es viable con esta arquitectura todavía).

**No incluye (ver Sección 14):** anti-fraude, detección de emergencias, medicación, modo cuidador, multilenguaje, niveles de asistencia configurables, soporte iOS.

---

## 3. Arquitectura del Sistema

```
┌─────────────────────────────────────────────┐
│  CAPA DE PRESENTACIÓN (Lynx JS)              │
│  Floating Bubble · BottomSheet Modal ·       │
│  UI Lock Indicator                           │
└───────────────────┬───────────────────────────┘
                    │ JSI Bridge
┌───────────────────▼───────────────────────────┐
│  CAPA DE ORQUESTACIÓN (TypeScript)           │
│  Agent LLM Gateway · Perception-Action Loop ·│
│  Action Sandbox · FSM Controller             │
└───────────────────┬───────────────────────────┘
                    │ JSI Bridge
┌───────────────────▼───────────────────────────┐
│  CAPA NATIVA (Kotlin/Java)                   │
│  AccessibilityService (percepción + toque) · │
│  Screen Capture (fallback visión) ·          │
│  WindowManager · PackageManager & Intents    │
└─────────────────────────────────────────────┘
```

Diferencia clave frente a la v1: la Capa Nativa ya no solo *ejecuta* acciones fijas — también *reporta el estado de la pantalla* en cada paso, y la Capa de Orquestación ahora sostiene un ciclo (no una sola llamada) hasta que la tarea se completa o se agota el límite de pasos.

**Nota de plataforma:** Lynx JS resuelve la capa visual de forma cross-platform, pero la capacidad de controlar otras apps depende de `AccessibilityService`, una API exclusiva de Android. Esto hace que el proyecto sea Android-first por diseño de plataforma, no por decisión de producto — ver Sección 15.

---

## 4. Stack Tecnológico

| Capa | Tecnología | Notas |
|---|---|---|
| UI Overlay | Lynx JS | Renderizado del overlay, no la app anfitriona |
| Orquestación | TypeScript | Ciclo de Percepción-Acción, se comunica vía JSI |
| Nativo | Kotlin/Java | AccessibilityService, captura de pantalla, WindowManager, Intents |
| LLM (decisión) | Function calling, modelo con soporte de contexto largo (el árbol de accesibilidad de una pantalla puede ser extenso) | Debe poder correr on-device/edge para el path principal (RNF-09) |
| LLM (fallback de visión) | Modelo multimodal, puede requerir servidor/edge controlado | Solo se invoca cuando el árbol de accesibilidad falla — ver Sección 6.2 |
| Voz | SpeechRecognizer nativo (STT) + TTS del sistema | Sin dependencias de red obligatorias para el flujo base |

---

## 5. Estructura de Carpetas Propuesta

```
aura-mvp/
├── presentation/            # Lynx JS
│   ├── components/
│   │   ├── FloatingBubble.tsx
│   │   ├── BottomSheetModal.tsx
│   │   └── UILockIndicator.tsx
│   └── fsm/
│       └── FSMController.ts
├── orchestration/           # TypeScript
│   ├── agent/
│   │   ├── LLMGateway.ts
│   │   ├── PerceptionActionLoop.ts
│   │   ├── ActionSandbox.ts
│   │   └── toolSchemas.ts
│   └── bridge/
│       └── nativeBridge.ts
├── native/                  # Kotlin/Java (Android)
│   ├── accessibility/
│   │   ├── AuraAccessibilityService.kt   # inspección del árbol + inyección de toques
│   │   └── ScreenTreeSerializer.kt       # convierte AccessibilityNodeInfo a JSON para el LLM
│   ├── vision/
│   │   └── ScreenCapture.kt              # fallback: screenshot para el modelo multimodal
│   ├── window/
│   │   └── TouchLockManager.kt
│   └── intents/
│       └── AppLauncher.kt
└── README.md
```

---

## 6. Módulos Detallados

### 6.1 Capa de Presentación (Lynx JS)
Sin cambios respecto a la v1: `FloatingBubble` (68×68dp mínimo), `BottomSheetModal` (transcripción en vivo, tipografía ≥20sp, contraste 7:1), `UILockIndicator` (borde de 8dp).

### 6.2 Capa de Orquestación (TypeScript)

- **`LLMGateway`**: construye el prompt de sistema (Sección 8) y gestiona dos rutas de decisión:
  1. **Ruta rápida (fast-path):** intención de sistema conocida y de bajo riesgo (abrir app instalada, alternar wifi/bluetooth/flashlight) se resuelve con una sola llamada a function calling, sin ciclo de percepción — evita latencia innecesaria cuando no hace falta navegar nada.
  2. **Ruta de navegación (agente general):** cualquier tarea que requiera interactuar dentro de una app (buscar algo, tocar botones, escribir texto en un formulario) entra al `PerceptionActionLoop`.

- **`PerceptionActionLoop`**: el corazón de la nueva arquitectura.
  ```
  loop (máx. N pasos, timeout total T):
      screen_state = perceive()          # árbol de accesibilidad; si falla/vacío → screenshot
      if goal_reached(screen_state):      break
      if loop_detected(screen_state):     abort → request_clarification o CONFIRMATION_REQUIRED
      action = LLM.decide_next_step(goal, screen_state, history)
      ActionSandbox.validate(action)      # ver abajo
      execute(action)                     # tap / type / scroll / back
  ```
  - `perceive()` intenta primero `ScreenTreeSerializer` (árbol de accesibilidad → JSON con texto, `content-description`, `bounds`, `clickable`). Si el árbol viene vacío, con menos de un umbral mínimo de elementos interactivos, o la app está en una lista conocida de apps con accesibilidad rota, cae a `ScreenCapture` (screenshot) y el LLM decide sobre coordenadas en vez de IDs de nodo.
  - `loop_detected`: compara un hash del estado de pantalla contra los últimos K estados; si se repite sin progreso, aborta el ciclo en vez de seguir intentando indefinidamente.
  - Límites duros por defecto (ajustables durante pruebas): **máximo 10 pasos** y **máximo 45 segundos** por tarea. Al superarlos, se cae a `request_clarification("No pude terminar esto, ¿lo intentamos de otra forma?")` en vez de fallar en silencio.

- **`ActionSandbox`**: valida cada paso individual antes de ejecutarlo, no solo la intención inicial. Reglas mínimas del MVP:
  - Rechazar cualquier acción fuera del catálogo de primitivas (Sección 9).
  - **Lista de bloqueo por contenido del elemento:** si el texto/`content-description` del elemento a tocar contiene patrones asociados a pagos, compras, confirmaciones de envío de dinero, eliminación permanente o cierre de sesión, la acción se detiene y fuerza `CONFIRMATION_REQUIRED`, sin excepción, sin importar qué haya decidido el LLM. Esta lista debe poder actualizarse sin republicar la app (config remota), porque el catálogo de apps que AURA tocará es abierto.
  - Si el fallback de visión estuvo activo, exigir confirmación para cualquier acción cuyo elemento objetivo no pueda verificarse contra el árbol de accesibilidad después del toque (evita "tocar a ciegas" en zonas sensibles).

- **`FSMController`**: igual que en v1, única fuente de verdad del estado; ahora también expone al usuario, dentro de `AGENT_ACTIVE_LOCKED`, cuántos pasos lleva la tarea (para que el bloqueo de pantalla no se sienta como un congelamiento — importante para la confianza del usuario mayor).

### 6.3 Capa Nativa (Kotlin/Java)

- **`AuraAccessibilityService`**: además de inyectar toques (como en v1), ahora expone el árbol completo de `AccessibilityNodeInfo` de la pantalla activa en cada ciclo de percepción.
- **`ScreenTreeSerializer`**: convierte ese árbol nativo a una estructura JSON compacta (texto, descripción, posición, si es tocable/editable) — este formato es lo que realmente "ve" el LLM en la ruta principal, nunca la imagen cruda.
- **`ScreenCapture`**: toma un screenshot solo cuando `PerceptionActionLoop` lo solicita como fallback. No corre por defecto (costo de batería/latencia y, en la mayoría de los pasos, es innecesario).
- **`TouchLockManager`** y **`AppLauncher`**: sin cambios respecto a v1.

---

## 7. Máquina de Estados Finita (FSM) — MVP v2

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> LISTENING: tap en Floating Bubble / PTT
    LISTENING --> PROCESSING_INTENT: usuario termina de hablar
    PROCESSING_INTENT --> CONFIRMATION_REQUIRED: fast-path crítico o acción bloqueada por ActionSandbox
    PROCESSING_INTENT --> AGENT_ACTIVE_LOCKED: fast-path no crítico, o inicio de navegación general
    PROCESSING_INTENT --> LISTENING: intención ambigua (request_clarification)
    CONFIRMATION_REQUIRED --> AGENT_ACTIVE_LOCKED: usuario confirma
    CONFIRMATION_REQUIRED --> IDLE: usuario cancela
    AGENT_ACTIVE_LOCKED --> AGENT_ACTIVE_LOCKED: siguiente paso del ciclo percepción-acción
    AGENT_ACTIVE_LOCKED --> CONFIRMATION_REQUIRED: ActionSandbox bloquea un paso intermedio
    AGENT_ACTIVE_LOCKED --> SUCCESS_UNLOCKED: objetivo alcanzado
    AGENT_ACTIVE_LOCKED --> LISTENING: límite de pasos/tiempo alcanzado (request_clarification)
    SUCCESS_UNLOCKED --> IDLE: TTS "Listo" + Snackbar
```

Diferencia clave frente a v1: `AGENT_ACTIVE_LOCKED` ahora es un estado que puede auto-transicionar sobre sí mismo múltiples veces (un paso del ciclo por transición), y puede salir hacia `CONFIRMATION_REQUIRED` a mitad de la tarea si `ActionSandbox` detecta un elemento sensible — no solo al inicio, como en v1.

---

## 8. Especificación del Agente LLM

### System Prompt Base (actualizado)

```json
{
  "role": "system",
  "content": "Eres AURA, el núcleo de razonamiento de un agente de accesibilidad móvil para adultos mayores. Recibes el objetivo del usuario y el estado actual de la pantalla (árbol de elementos o descripción visual). Debes decidir UN SOLO siguiente paso concreto (tocar, escribir, desplazar o volver atrás) que acerque al objetivo — nunca planifiques varios pasos por adelantado, decides de a uno porque la pantalla puede cambiar. Si el objetivo ya se cumplió, indícalo. Si no sabes qué hacer o faltan datos del usuario, usa request_clarification. NUNCA respondas con explicaciones técnicas ni menciones IDs de elementos o JSON al usuario."
}
```

### Reglas de comportamiento del `LLMGateway`

1. Cada llamada del ciclo recibe: objetivo original, estado actual de pantalla, e historial resumido de pasos ya dados (para evitar que el modelo repita o "olvide" el objetivo a mitad de la navegación).
2. Siempre forzar salida en formato function-calling de un único paso — nunca una secuencia completa ni texto libre.
3. Si el LLM indica que el objetivo se cumplió, el `PerceptionActionLoop` debe verificarlo contra el estado real de pantalla antes de cerrar el ciclo (no confiar ciegamente en la afirmación del modelo).

---

## 9. Catálogo de Acciones — MVP v2

### Primitivas de navegación (usadas por el ciclo de Percepción-Acción)

```json
{ "name": "tap_element", "description": "Toca un elemento de la pantalla actual identificado por su ID en el árbol de accesibilidad, o por coordenadas si se usó el fallback de visión.", "parameters": { "type": "object", "properties": { "element_id": { "type": "string" }, "coordinates": { "type": "object", "properties": { "x": {"type": "number"}, "y": {"type": "number"} } } } } }
```
```json
{ "name": "type_text", "description": "Escribe texto en un campo editable identificado.", "parameters": { "type": "object", "properties": { "element_id": { "type": "string" }, "text": { "type": "string" } }, "required": ["element_id", "text"] } }
```
```json
{ "name": "scroll", "description": "Desplaza la pantalla actual.", "parameters": { "type": "object", "properties": { "direction": { "type": "string", "enum": ["up", "down", "left", "right"] } }, "required": ["direction"] } }
```
```json
{ "name": "go_back", "description": "Navega hacia atrás (botón/gesto de retroceso del sistema).", "parameters": { "type": "object", "properties": {} } }
```
```json
{ "name": "goal_reached", "description": "Indica que el objetivo del usuario ya se cumplió en la pantalla actual.", "parameters": { "type": "object", "properties": { "summary": { "type": "string", "description": "Confirmación breve en lenguaje simple, ej. 'Encontré las fotos'" } }, "required": ["summary"] } }
```

### Acciones de fast-path (evitan el ciclo completo cuando no hace falta)

```json
{ "name": "diagnose_and_launch_app", "description": "Verifica si el APK está presente. Si lo está, lanza el intent. Si no, abre Google Play en la ficha exacta.", "parameters": { "type": "object", "properties": { "app_name": { "type": "string" } }, "required": ["app_name"] } }
```
```json
{ "name": "toggle_system_setting", "description": "Alterna estados de hardware del dispositivo.", "parameters": { "type": "object", "properties": { "setting": { "type": "string", "enum": ["wifi", "bluetooth", "flashlight"] }, "state": { "type": "boolean" } }, "required": ["setting", "state"] } }
```
```json
{ "name": "request_clarification", "description": "Reproduce un mensaje TTS pidiendo más detalles. Se usa cuando la intención es ambigua, faltan datos, o se agotó el límite de pasos del ciclo de navegación.", "parameters": { "type": "object", "properties": { "message": { "type": "string" } }, "required": ["message"] } }
```

**Nota:** `semantic_photo_search` de la v1 queda eliminado del catálogo — buscar fotos de una persona/lugar ahora es una tarea de navegación general (abrir Google Photos vía `diagnose_and_launch_app`, luego `tap_element` sobre la barra de búsqueda, `type_text`, `tap_element` sobre el resultado), no una función propia. Esto reduce el catálogo fijo pero traslada la complejidad al ciclo de percepción-acción, que debe estar bien probado antes de confiar en él para tareas reales.

---

## 10. Requerimientos del MVP

### Funcionales
- **RF-01:** Invocación por Push-to-Talk.
- **RF-02 / RF-03:** STT tolerante a pausas y TTS con síntesis de voz empática.
- **RF-06:** Generación de planes de acción paso a paso vía function calling, con re-evaluación tras cada paso.
- **RF-07:** Confirmación previa a ejecución para acciones marcadas como críticas, evaluada tanto al inicio como en cualquier paso intermedio del ciclo.
- **RF-10:** Detección de apps desinstaladas y reinstalación asistida (fast-path).
- **RF-14 (revisado):** Navegación dentro de apps de terceros para cumplir objetivos que no tienen método/Intent público, usando el ciclo de Percepción-Acción.

### No Funcionales
- **RNF-01:** Target táctil mínimo 64×64 dp (ideal 68×68 dp).
- **RNF-02:** Contraste mínimo 7:1.
- **RNF-04:** Cero jerga técnica en cualquier salida hacia el usuario.
- **RNF-09:** El árbol de accesibilidad (ruta principal) debe procesarse on-device/edge siempre que sea viable; el fallback de visión puede requerir servidor — esto debe comunicarse explícitamente en el consentimiento de privacidad, no asumirse como excepción silenciosa.
- **RNF-13 (nuevo):** Ninguna tarea de navegación puede exceder el límite de pasos/tiempo configurado sin caer a `request_clarification`.
- **RNF-14 (nuevo):** Ninguna acción sobre un elemento con patrón de pago/eliminación/cierre de sesión puede ejecutarse sin pasar por `CONFIRMATION_REQUIRED`, en ningún punto del ciclo.
- **Rendimiento:** animaciones de la Capa de Presentación a 60 FPS sin bloquear el hilo principal, incluso en dispositivos de gama baja.

---

## 11. Flujo End-to-End de Ejemplo

**Caso: "Busca las fotos de mi nieta en Google Fotos" (navegación general, sin Intent dedicado)**

1. `IDLE → LISTENING → PROCESSING_INTENT`. El LLM determina que esto requiere navegación (no es fast-path).
2. `PROCESSING_INTENT → AGENT_ACTIVE_LOCKED`. Aura azul activa, `TouchLockManager` bloquea toques del usuario.
3. **Paso 1:** `perceive()` detecta que Google Fotos no está en primer plano → LLM decide `diagnose_and_launch_app({app_name: "Google Fotos"})`.
4. **Paso 2:** `perceive()` lee el árbol de la pantalla principal de Fotos → LLM decide `tap_element` sobre el ícono de búsqueda.
5. **Paso 3:** `perceive()` detecta un campo de texto activo → LLM decide `type_text({text: "mi nieta"})`.
6. **Paso 4:** `perceive()` detecta resultados de búsqueda → LLM decide `goal_reached({summary: "Encontré las fotos"})`. El `PerceptionActionLoop` verifica contra el estado real antes de aceptar.
7. `AGENT_ACTIVE_LOCKED → SUCCESS_UNLOCKED`: aura verde, TTS "Listo, aquí están tus fotos", Snackbar.
8. Retorno a `IDLE`.

**Caso con bloqueo de seguridad a mitad de tarea:**
Si en cualquier paso el árbol de accesibilidad muestra un elemento con texto como "Confirmar compra" o "Eliminar cuenta", `ActionSandbox` detiene el ciclo ahí mismo → `AGENT_ACTIVE_LOCKED → CONFIRMATION_REQUIRED`, sin importar que la tarea original pareciera inofensiva.

---

## 12. Criterios de Aceptación (Definition of Done del MVP)

- [ ] Los 6 estados de la FSM están implementados, incluyendo la auto-transición de `AGENT_ACTIVE_LOCKED` sobre sí mismo y la salida a `CONFIRMATION_REQUIRED` desde un paso intermedio.
- [ ] El `PerceptionActionLoop` respeta el límite de pasos y de tiempo en el 100% de las pruebas, cayendo a `request_clarification` sin colgarse ni fallar en silencio.
- [ ] El fallback de visión se activa correctamente cuando el árbol de accesibilidad viene vacío (probar con al menos una app conocida por accesibilidad pobre) y se desactiva/no se usa en apps con buen árbol (verificar que no se dispare innecesariamente, por costo y latencia).
- [ ] `ActionSandbox` bloquea el 100% de una batería de pruebas con elementos de pago/eliminación/cierre de sesión, en cualquier punto del ciclo, no solo al inicio.
- [ ] Tasa de éxito de navegación medida sobre un conjunto de **al menos 8 apps no usadas durante el desarrollo** (para medir generalización real, no memorización de casos de prueba) — definir el umbral mínimo aceptable con el equipo antes de la prueba de campo.
- [ ] El bloqueo táctil real impide toques del usuario durante todo `AGENT_ACTIVE_LOCKED`, verificado en dispositivo físico de gama baja/media.
- [ ] Cero referencias a nombres de función, IDs de elemento o JSON en cualquier output de voz o texto visible al usuario.
- [ ] Prueba de campo con al menos un adulto mayor real completando una tarea de navegación general (no solo fast-path) sin asistencia externa.

---

## 13. Métricas de Validación

- Tasa de éxito de tareas completadas end-to-end vs. abandonadas/erroradas, segmentada por fast-path vs. navegación general (se espera que la navegación general tenga menor tasa de éxito al inicio — es normal, es el dato que justifica cuánto invertir en mejorarla antes de Fase 2).
- Pasos promedio por tarea completada, y distribución de causas cuando se agota el límite.
- Falsos positivos y falsos negativos del `ActionSandbox` en el bloqueo de acciones sensibles.
- Latencia percibida por paso (crítico para saber si el "Pensando..." se siente razonable o desespera al usuario mayor).
- Reducción de errores de navegación vs. grupo control sin AURA (métrica original del MVP, Sección 2).

---

## 14. Fuera de Alcance del MVP

- Escudo Anti-Fraude, Protocolo de Emergencia, recordatorios de medicación, Modo Cuidador, selector de nivel de asistencia, soporte multilenguaje, detección de tono de frustración — todo esto sigue siendo Fase 2+.
- **Soporte iOS** — ver Sección 15.

---

## 15. Nota de Plataforma: por qué iOS no entra en esta fase

Esta decisión no es de alcance de producto, es una restricción real de plataforma que el equipo debe conocer antes de prometer fechas:

- La capacidad central del MVP — inyectar toques en **cualquier app de terceros sin que esa app coopere** — depende de `AccessibilityService`, una API exclusiva de Android.
- iOS no permite que una app de terceros distribuida en la App Store inyecte toques sintéticos en otra app arbitraria; es una restricción de sandboxing del sistema, no un problema de esfuerzo de desarrollo.
- Lo más cercano en iOS (`App Intents`, y las extensiones de Siri que Apple está ampliando en 2026) requiere que **la app objetivo implemente soporte explícito** — es decir, vuelve al modelo de "funciones predefinidas por app que coopera", el mismo límite que este documento elimina para Android.
- Lynx JS resuelve la UI de forma cross-platform, pero no resuelve esta restricción — no hay framework que la resuelva, es una decisión de Apple.

**Implicación práctica:** si en algún momento se quiere iOS, no va a ser "portar el mismo agente" — va a requerir un catálogo de `App Intents` por cada app relevante (trabajo de integración, no de generalización), y probablemente coexistiendo con una versión reducida de AURA en iOS. No es parte de este MVP y no debe estimarse como trabajo menor cuando llegue el momento.

---

## 16. Notas Prácticas para el Agente de Desarrollo

- **Permisos Android sensibles:** `BIND_ACCESSIBILITY_SERVICE`, `SYSTEM_ALERT_WINDOW`, micrófono. Cada uno requiere onboarding en lenguaje simple — Google Play revisa con especial rigor las apps que declaran `AccessibilityService` para navegación general (no solo lectura), así que la justificación en el listado de la Play Store debe ser explícita sobre el propósito asistivo, con evidencia (ej. video de uso real).
- **Construir y probar el `ScreenTreeSerializer` antes que nada más** — todo el ciclo de percepción-acción depende de que esto produzca datos útiles; es la pieza de mayor riesgo técnico del MVP con esta arquitectura.
- **Mantener una lista curada de apps con accesibilidad conocida como pobre** desde el inicio (config remota, no hardcoded), para poder activar el fallback de visión sin esperar a que falle en producción.
- **El límite de pasos/tiempo y la lista de bloqueo de `ActionSandbox` deben ser configurables remotamente**, no constantes de compilación — se van a ajustar mucho durante las pruebas de campo.
- **Dispositivo de prueba:** priorizar gama baja/media real sobre emulador.
- **Este alcance es más ambicioso que el original y el equipo debe tratarlo como tal en la planeación de tiempo:** no se está automatizando 4 funciones, se está construyendo (y probando contra generalización real) un agente de navegación. Vale la pena timeboxear una prueba de spike técnico sobre el `ScreenTreeSerializer` + ciclo básico antes de comprometer una fecha de MVP completo.
