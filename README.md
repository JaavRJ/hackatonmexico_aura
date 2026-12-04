<div align="center">
<h1>AURA</h1>
<h3>Asistente de Usabilidad y Rescate Autonomo</h3>
<br>
<p><strong>Herramienta de asistencia para adultos mayores que les permite usar cualquier app de Android<br>con solo pedirlo por voz. AURA entiende lo que necesitan, navega la app por ellos,<br>y los protege de tocar donde no deben.</strong></p>
<br>

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#stack-tecnologico)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#stack-tecnologico)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](#stack-tecnologico)
[![API](https://img.shields.io/badge/Min_SDK-28_(Android_9)-34A853?style=for-the-badge)](#requisitos)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

---

## Tabla de Contenidos

| | Seccion | Descripcion |
|:---|:---|:---|
| 01 | [Que es AURA](#que-es-aura) | Vision general del proyecto y a quien va dirigido |
| 02 | [Arquitectura](#arquitectura) | Estructura del proyecto y decisiones de diseno |
| 03 | [Como Funciona](#como-funciona) | Ciclo de percepcion-accion, FSM y ejemplo paso a paso |
| 04 | [Stack Tecnologico](#stack-tecnologico) | Tecnologias, frameworks y dependencias |
| 05 | [Estructura del Proyecto](#estructura-del-proyecto) | Organizacion de carpetas y archivos |
| 06 | [Modelo de Seguridad](#modelo-de-seguridad) | Capas de proteccion y validacion de acciones |
| 07 | [Catalogo de Acciones](#catalogo-de-acciones) | Primitivas de navegacion y acciones de fast-path |
| 08 | [Requisitos](#requisitos) | Entorno de desarrollo y permisos Android |
| 09 | [Compilar y Ejecutar](#compilar-y-ejecutar) | Guia de instalacion y puesta en marcha |
| 10 | [Roadmap](#roadmap) | Fases de desarrollo (MVP y futuro) |
| 11 | [Contribuir](#contribuir) | Guia de contribucion y lineamientos |

---

## Que es AURA

Para muchos adultos mayores, usar el telefono es una fuente constante de frustracion y riesgo. Pantallas que cambian sin aviso, botones pequenos, menus confusos, y la posibilidad real de tocar algo que no debian — borrar fotos, cerrar sesion, o peor, confirmar un pago no deseado. AURA existe para resolver ese problema.

AURA es un **agente de pantalla inteligente** que se interpone entre el adulto mayor y la complejidad de las apps. El usuario solo tiene que **decir en voz alta lo que necesita** — "buscame las fotos de mi nieta", "prendeme el wifi", "abreme el WhatsApp" — y AURA se encarga de todo: abre la app correcta, toca los botones necesarios, escribe en los campos de texto, y navega hasta cumplir el objetivo.

Lo que lo diferencia de otros asistentes: **AURA bloquea fisicamente la pantalla** mientras trabaja. Un borde visual indica que el agente esta activo, y ningun toque del usuario puede interferir ni causar dano accidental. Cuando termina, desbloquea y confirma con voz: *"Listo, aqui estan tus fotos."*

Y si en algun punto del camino aparece un boton de "Confirmar compra" o "Eliminar cuenta", AURA se detiene, desbloquea, y pregunta antes de continuar. Siempre.

### Principios de Diseno

| Principio | Implementacion |
|:---|:---|
| **Percepcion, no integracion** | AURA no necesita que las apps cooperen. Lee la pantalla tal como esta y decide que hacer. |
| **Un paso a la vez** | El agente nunca planifica una secuencia completa. Percibe, decide un paso, ejecuta, y vuelve a percibir. |
| **Seguridad ante todo** | Cualquier accion sobre elementos de pago, eliminacion o cierre de sesion se detiene y pide confirmacion explicita. |
| **Cero jerga tecnica** | El usuario nunca ve IDs, JSON, nombres de funcion ni mensajes tecnicos. Todo se comunica en lenguaje simple. |
| **Accesibilidad nativa** | Tipografia minima de 20sp, contraste 7:1, targets tactiles de 68dp, soporte completo de TalkBack. |

---

## Arquitectura

AURA es un proyecto **Android nativo unificado** en Kotlin. Las tres capas logicas viven en el mismo proceso, comunicandose por llamadas directas — sin bridges, sin serializacion cross-language, sin segundo runtime.

```
┌─────────────────────────────────────────────────────────────┐
│                  PROYECTO ANDROID NATIVO                     │
│                                                             │
│   ┌───────────────────────────────────────────────────┐     │
│   │       PRESENTACION  (Jetpack Compose)             │     │
│   │                                                   │     │
│   │   FloatingBubble  BottomSheetModal  LockIndicator │     │
│   │   AuraTheme (Material 3, contraste 7:1)           │     │
│   └────────────────────┬──────────────────────────────┘     │
│                        │  StateFlow<AuraState>               │
│   ┌────────────────────▼──────────────────────────────┐     │
│   │       ORQUESTACION  (Kotlin Coroutines)           │     │
│   │                                                   │     │
│   │   LLMGateway    PerceptionActionLoop              │     │
│   │   ActionSandbox  FSMController                    │     │
│   └────────────────────┬──────────────────────────────┘     │
│                        │  Llamadas directas                  │
│   ┌────────────────────▼──────────────────────────────┐     │
│   │       SISTEMA  (APIs Android)                     │     │
│   │                                                   │     │
│   │   AccessibilityService   ScreenCapture            │     │
│   │   TouchLockManager       AppLauncher              │     │
│   └───────────────────────────────────────────────────┘     │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

### Por que esta arquitectura

La decision de colapsar todo en un proyecto nativo Kotlin (en vez de usar un framework cross-platform como Lynx o React Native con bridge JSI) se basa en tres razones:

1. **iOS no es viable para este MVP.** La capacidad central — inyectar toques en apps de terceros — depende de `AccessibilityService`, exclusivo de Android. iOS no permite esto desde apps distribuidas en la App Store. Cross-platform no aporta valor aqui.

2. **El bridge es una fuente de latencia y complejidad.** Cada paso del ciclo de percepcion-accion cruza la frontera nativa. Serializar/deserializar entre Kotlin y un JS runtime en cada paso introduce latencia acumulativa que afecta la experiencia.

3. **Un solo lenguaje, un solo debugger.** Todo es Kotlin, todo se depura en Android Studio, todo corre en el mismo proceso. La superficie de bugs se reduce significativamente.

---

## Como Funciona

### Ciclo de Percepcion-Accion

El corazon de AURA es un ciclo iterativo que percibe la pantalla, decide una accion, la valida, la ejecuta, y vuelve a empezar — hasta alcanzar el objetivo o agotar los limites de seguridad.

```mermaid
flowchart TD
    A["Usuario da instruccion por voz"] --> B["STT convierte voz a texto"]
    B --> C{"Es fast-path?"}
    
    C -- "Si: abrir app, toggle wifi..." --> D["Ejecutar accion directa"]
    C -- "No: requiere navegacion" --> E["Iniciar ciclo de Percepcion-Accion"]
    
    E --> F["perceive( ): leer arbol de accesibilidad"]
    F --> G{"Arbol utilizable?"}
    
    G -- "No" --> H["Fallback: screenshot + modelo multimodal"]
    G -- "Si" --> I["Serializar arbol a estructura compacta"]
    H --> I
    
    I --> J{"Objetivo alcanzado?"}
    J -- "Si" --> K["Desbloquear pantalla, TTS de confirmacion"]
    
    J -- "No" --> L{"Bucle detectado?"}
    L -- "Si" --> M["Abortar, pedir aclaracion al usuario"]
    
    L -- "No" --> N["LLM decide siguiente paso"]
    N --> O["ActionSandbox valida la accion"]
    
    O --> P{"Accion sensible?"}
    P -- "Si: pago, eliminacion..." --> Q["Pedir confirmacion explicita"]
    P -- "No" --> R["Ejecutar: tap / type / scroll / back"]
    
    Q -- "Usuario confirma" --> R
    Q -- "Usuario cancela" --> M
    R --> F
    
    style A fill:#1a1a2e,stroke:#00d4ff,color:#e0e0e0
    style K fill:#0d3b0d,stroke:#34A853,color:#e0e0e0
    style Q fill:#3b2e0d,stroke:#FBBC04,color:#e0e0e0
    style M fill:#3b0d0d,stroke:#EA4335,color:#e0e0e0
```

### Maquina de Estados Finita (FSM)

AURA opera bajo una FSM de 6 estados. El estado `AGENT_ACTIVE_LOCKED` puede auto-transicionar sobre si mismo multiples veces (un paso del ciclo por transicion) y puede salir hacia `CONFIRMATION_REQUIRED` en cualquier momento si el `ActionSandbox` detecta un elemento sensible.

```mermaid
stateDiagram-v2
    [*] --> IDLE
    
    IDLE --> LISTENING : Tap en FloatingBubble / PTT
    
    LISTENING --> PROCESSING_INTENT : Usuario termina de hablar
    
    PROCESSING_INTENT --> CONFIRMATION_REQUIRED : Fast-path critico o accion bloqueada
    PROCESSING_INTENT --> AGENT_ACTIVE_LOCKED : Fast-path seguro o inicio de navegacion
    PROCESSING_INTENT --> LISTENING : Intencion ambigua
    
    CONFIRMATION_REQUIRED --> AGENT_ACTIVE_LOCKED : Usuario confirma
    CONFIRMATION_REQUIRED --> IDLE : Usuario cancela
    
    AGENT_ACTIVE_LOCKED --> AGENT_ACTIVE_LOCKED : Siguiente paso del ciclo
    AGENT_ACTIVE_LOCKED --> CONFIRMATION_REQUIRED : ActionSandbox bloquea paso intermedio
    AGENT_ACTIVE_LOCKED --> SUCCESS_UNLOCKED : Objetivo alcanzado
    AGENT_ACTIVE_LOCKED --> LISTENING : Limite de pasos o tiempo agotado
    
    SUCCESS_UNLOCKED --> IDLE : TTS de confirmacion + Snackbar
```

### Ejemplo End-to-End

**Instruccion:** *"Busca las fotos de mi nieta en Google Fotos"*

| Paso | Percepcion | Decision del LLM | Accion |
|:---:|:---|:---|:---|
| 1 | Google Fotos no esta en primer plano | Necesito abrir la app | `diagnose_and_launch_app("Google Fotos")` |
| 2 | Pantalla principal de Fotos visible | Necesito ir a la busqueda | `tap_element(icono_busqueda)` |
| 3 | Campo de texto activo | Necesito escribir la consulta | `type_text("mi nieta")` |
| 4 | Resultados de busqueda visibles | El objetivo se cumplio | `goal_reached("Encontre las fotos")` |

> En cualquier paso, si el arbol muestra un elemento con texto como "Confirmar compra" o "Eliminar cuenta", el `ActionSandbox` detiene el ciclo inmediatamente y pide confirmacion explicita al usuario.

---

## Stack Tecnologico

| Capa | Tecnologia | Proposito |
|:---|:---|:---|
| Presentacion | **Kotlin + Jetpack Compose** (Material 3) | Overlay UI: bubble flotante, modal, indicador de bloqueo |
| Orquestacion | **Kotlin Coroutines** | Ciclo de percepcion-accion, gateway al LLM, FSM |
| Sistema | **Android AccessibilityService** | Lectura del arbol de accesibilidad, inyeccion de toques |
| Captura | **MediaProjection API** | Screenshot como fallback cuando el arbol es insuficiente |
| LLM (principal) | Function calling, contexto largo | Decide el siguiente paso basado en el estado de pantalla |
| LLM (vision) | Modelo multimodal | Fallback: interpreta screenshot cuando el arbol falla |
| Voz | **SpeechRecognizer** + **TextToSpeech** nativos | Entrada por voz y respuestas habladas, sin dependencia de red |

### Dependencias Principales

```
Kotlin 2.0           Jetpack Compose BOM 2025
Material 3            Kotlin Coroutines
kotlinx-serialization OkHttp
Timber                JUnit 5 + MockK
```

---

## Estructura del Proyecto

```
aura-mvp/
│
├── app/src/main/java/com/aura/mvp/
│   │
│   ├── presentation/                  # --- Capa de Presentacion ---
│   │   ├── components/
│   │   │   ├── FloatingBubble.kt      # Bubble flotante 68dp, push-to-talk
│   │   │   ├── BottomSheetModal.kt    # Transcripcion, confirmaciones, progreso
│   │   │   └── UILockIndicator.kt     # Borde visual durante ejecucion
│   │   ├── theme/
│   │   │   ├── AuraTheme.kt           # Material 3, contraste 7:1
│   │   │   ├── Color.kt               # Paleta accesible (navy + cyan)
│   │   │   └── Type.kt                # Tipografia >= 20sp
│   │   ├── viewmodel/
│   │   │   └── AuraViewModel.kt       # Expone StateFlow<AuraState>
│   │   └── MainActivity.kt
│   │
│   ├── orchestration/                 # --- Capa de Orquestacion ---
│   │   ├── agent/
│   │   │   ├── LLMGateway.kt          # Prompt engineering, function calling
│   │   │   ├── PerceptionActionLoop.kt # Ciclo principal del agente
│   │   │   ├── ActionSandbox.kt        # Validacion de seguridad por paso
│   │   │   └── ToolSchemas.kt          # Definicion de acciones (sealed class)
│   │   └── fsm/
│   │       ├── AuraState.kt            # Sealed class: 6 estados
│   │       └── FSMController.kt        # Unica fuente de verdad del estado
│   │
│   ├── system/                        # --- Capa de Sistema ---
│   │   ├── accessibility/
│   │   │   ├── AuraAccessibilityService.kt  # Inspeccion + inyeccion de toques
│   │   │   ├── ScreenTreeSerializer.kt      # Arbol -> estructura compacta
│   │   │   └── ScreenModels.kt              # ScreenNode + ScreenState data classes
│   │   ├── vision/
│   │   │   └── ScreenCapture.kt             # Fallback: screenshot
│   │   ├── window/
│   │   │   └── TouchLockManager.kt          # Bloqueo tactil real
│   │   └── intents/
│   │       └── AppLauncher.kt               # Lanzamiento de apps por nombre
│   │
│   ├── config/
│   │   └── RemoteConfig.kt            # Limites y listas configurables remotamente
│   │
│   └── AuraApplication.kt
│
├── app/src/main/res/
│   └── xml/
│       └── accessibility_service_config.xml
│
├── app/build.gradle.kts
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/libs.versions.toml
└── gradle.properties
```

---

## Modelo de Seguridad

AURA implementa seguridad en multiples capas. El principio fundamental: **nunca ejecutar una accion irreversible sin confirmacion explicita del usuario**, sin importar lo que el LLM decida.

```mermaid
flowchart LR
    subgraph Capa1["Capa 1: Catalogo Cerrado"]
        A["Solo 7 acciones primitivas permitidas"]
    end
    
    subgraph Capa2["Capa 2: ActionSandbox"]
        B["Lista de bloqueo por contenido del elemento"]
        C["Patrones: pago, eliminacion, cierre de sesion"]
    end
    
    subgraph Capa3["Capa 3: Limites Duros"]
        D["Maximo 10 pasos por tarea"]
        E["Timeout de 45 segundos"]
    end
    
    subgraph Capa4["Capa 4: Verificacion Post-Accion"]
        F["Verificar goal_reached contra estado real"]
        G["No confiar ciegamente en el LLM"]
    end
    
    subgraph Capa5["Capa 5: Fallback de Vision"]
        H["Confirmacion obligatoria si no hay verificacion post-toque"]
    end
    
    Capa1 --> Capa2 --> Capa3 --> Capa4 --> Capa5
```

### Acciones que siempre requieren confirmacion

El `ActionSandbox` mantiene una lista de bloqueo configurable remotamente. Si el texto o `content-description` de un elemento contiene alguno de estos patrones, la accion se detiene sin excepcion:

| Categoria | Patrones de ejemplo |
|:---|:---|
| Pagos | *"confirmar compra", "pagar", "enviar dinero", "transferir"* |
| Eliminacion | *"eliminar cuenta", "borrar", "eliminar permanentemente"* |
| Sesion | *"cerrar sesion", "log out", "sign out"* |
| Permisos | *"permitir acceso", "compartir ubicacion"* |

> Esta lista se actualiza remotamente sin necesidad de republicar la app en Google Play.

### Bloqueo Tactil

Durante el estado `AGENT_ACTIVE_LOCKED`, un overlay transparente de `TYPE_APPLICATION_OVERLAY` intercepta **todos los toques del usuario**. Esto:

- Previene que el usuario interfiera con la navegacion del agente
- Evita toques accidentales en elementos sensibles
- Muestra un indicador visual (borde de 8dp) para que el usuario sepa que AURA esta trabajando

---

## Catalogo de Acciones

### Primitivas de Navegacion

Usadas por el ciclo de percepcion-accion. El LLM solo puede elegir una de estas por paso:

| Accion | Descripcion | Parametros |
|:---|:---|:---|
| `tap_element` | Toca un elemento de la pantalla | `element_id` o `coordinates {x, y}` |
| `type_text` | Escribe texto en un campo editable | `element_id`, `text` |
| `scroll` | Desplaza la pantalla | `direction`: up, down, left, right |
| `go_back` | Boton/gesto de retroceso del sistema | ninguno |
| `goal_reached` | Indica que el objetivo se cumplio | `summary` (texto para el usuario) |

### Acciones de Fast-Path

Resuelven intenciones de sistema sin entrar al ciclo completo:

| Accion | Descripcion | Parametros |
|:---|:---|:---|
| `diagnose_and_launch_app` | Abre una app o redirige a Play Store | `app_name` |
| `toggle_system_setting` | Alterna wifi, bluetooth o linterna | `setting`, `state` |
| `request_clarification` | Pide mas detalles al usuario via TTS | `message` |

---

## Requisitos

### Para desarrollo

- Android Studio Ladybug (2024.2+) o superior
- JDK 17+
- Dispositivo fisico Android (API 28+) — el emulador no sirve para probar `AccessibilityService` con apps reales
- Conexion a internet (para llamadas al LLM en fase de desarrollo)

### Permisos Android

| Permiso | Proposito | Nota |
|:---|:---|:---|
| `BIND_ACCESSIBILITY_SERVICE` | Leer el arbol de accesibilidad e inyectar toques | Requiere activacion manual en Ajustes |
| `SYSTEM_ALERT_WINDOW` | Overlay del bubble flotante y bloqueo tactil | Requiere permiso explicito del usuario |
| `RECORD_AUDIO` | Reconocimiento de voz (Push-to-Talk) | Solicitado en runtime |
| `INTERNET` | Comunicacion con el LLM (cuando no es on-device) | Concedido automaticamente |

---

## Compilar y Ejecutar

```bash
# Clonar el repositorio
git clone https://github.com/tu-usuario/aura-mvp.git
cd aura-mvp

# Compilar el proyecto
./gradlew assembleDebug

# Instalar en dispositivo conectado
./gradlew installDebug
```

Despues de instalar:

1. Abrir **Ajustes > Accesibilidad** y activar **AURA**
2. Conceder permiso de **overlay** (mostrar sobre otras apps)
3. Conceder permiso de **microfono**
4. El bubble flotante aparecera en pantalla — toca para dar una instruccion

---

## Restricciones de Plataforma

### Por que Android y no iOS

Esta no es una decision de alcance de producto, es una **restriccion real de plataforma**:

| Aspecto | Android | iOS |
|:---|:---|:---|
| Inyectar toques en apps de terceros | `AccessibilityService` lo permite | **No permitido** desde apps de App Store |
| Leer el arbol de UI de otra app | `AccessibilityNodeInfo` disponible | Sandboxing impide acceso |
| Alternativa viable | --- | `App Intents` requiere que cada app coopere |

> Si en algun momento se quiere iOS, no sera "portar el mismo agente". Requerira un catalogo de `App Intents` por cada app relevante — un modelo completamente diferente.

---

## Roadmap

### Fase 1 — MVP (actual)

- [x] Especificacion funcional y tecnica completa
- [ ] Spike tecnico: `ScreenTreeSerializer` + ciclo minimo
- [ ] Capa nativa: AccessibilityService, captura, bloqueo tactil
- [ ] Capa de orquestacion: LLM gateway, ciclo percepcion-accion, FSM
- [ ] Capa de presentacion: bubble, modal, indicador de bloqueo
- [ ] Onboarding y configuracion remota
- [ ] Testing contra 8+ apps no usadas en desarrollo
- [ ] Prueba de campo con adultos mayores

### Fase 2 — Motor con modos (en curso, rama `feat/modos-aura`)

Detalle completo en [docs/PLAN_MODOS_AURA.md](docs/PLAN_MODOS_AURA.md).

- [x] Spikes: Gemma 4 E2B local (LiteRT-LM) y Face Landmarker con camara en primer plano (medidos en POCO X5 Pro)
- [x] Cadena de compilacion: AGP 8.13.2, Gradle 8.14.7, Kotlin 2.4.21
- [ ] Arquitectura: `AuraEngine` + `InteractionMode` + `ModelRouter` (Normal sigue igual)
- [ ] Gemma 4 en el telefono con respaldo en la nube
- [ ] Rutinas aprendidas: repetir tareas resueltas sin releer toda la pantalla
- [ ] Modo Simple: interfaz generativa con tarjetas grandes (grados Ligero, Tarjetas y Guiado)
- [ ] Respuestas sugeridas en chats
- [ ] Modo Neuro-Switch: 3 micro-gestos faciales calibrados por persona
- [ ] Selector de modo y pruebas con usuarios

### Fase 3 — Futuro

- Gesto/opcion de auxilio con llamada o ubicacion a un contacto
- Aviso a un familiar ante acciones sensibles
- Escudo Anti-Fraude (deteccion de patrones de estafa)
- Protocolo de Emergencia
- Recordatorios de medicacion
- Modo Cuidador (monitoreo remoto por familiar)
- Deteccion de tono de frustacion
- Selector de niveles de asistencia
- Soporte multilenguaje

---

## Metricas de Validacion

El exito del MVP se mide con datos, no con opiniones:

| Metrica | Descripcion |
|:---|:---|
| **Tasa de exito end-to-end** | Tareas completadas vs. abandonadas, segmentado por fast-path y navegacion general |
| **Pasos promedio por tarea** | Distribucion y causas cuando se agota el limite |
| **Precision del ActionSandbox** | Falsos positivos y negativos en bloqueo de acciones sensibles |
| **Latencia por paso** | Tiempo percibido entre cada accion del agente |
| **Reduccion de errores** | Comparacion directa con grupo control sin AURA |

---

## Contribuir

1. Hacer fork del repositorio
2. Crear una rama para tu feature: `git checkout -b feature/mi-feature`
3. Hacer commit de tus cambios: `git commit -m "Agrega mi feature"`
4. Hacer push a la rama: `git push origin feature/mi-feature`
5. Abrir un Pull Request

### Lineamientos

- Todo el codigo en **Kotlin** (no Java)
- Seguir las convenciones de [Kotlin Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html)
- Cero jerga tecnica en cualquier texto visible al usuario final
- Tests unitarios para logica de negocio (`FSMController`, `ActionSandbox`, `ScreenTreeSerializer`)
- Tipografia minima de 20sp y contraste 7:1 en cualquier componente de UI

---

## Licencia

Este proyecto esta bajo la licencia MIT. Ver el archivo [LICENSE](LICENSE) para mas detalles.

---

<div align="center">

**AURA** — Porque la tecnologia deberia proteger, no complicar.

*Construido con Kotlin, Jetpack Compose, y la conviccion de que los adultos mayores merecen una experiencia digital segura.*

</div>
