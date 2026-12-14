<div align="center">
<h1>AURA</h1>
<h3>Asistente de Usabilidad y Rescate Autonomo</h3>
<br>
<p><strong>Herramienta de asistencia para adultos mayores que les permite usar cualquier app de Android<br>con solo pedirlo por voz. AURA entiende lo que necesitan, navega la app por ellos,<br>y los protege de tocar donde no deben.</strong></p>
<br>

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#stack-tecnologico)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#stack-tecnologico)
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
| 03 | [Como Funciona](#como-funciona) | Modos, ciclo de percepcion-accion, estados y ejemplo |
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

AURA es un proyecto **Android nativo** en Kotlin: todo vive en el mismo proceso y se comunica por llamadas directas. La interfaz no llama al agente: cada modo manda eventos a un motor compartido y dibuja segun su estado.

```
+--------------------------------------------------------------+
|  INTERFAZ   presentation/  ui/  system/window/               |
|  Pantalla de ajustes, burbuja, hoja, ventanas Compose        |
+------------------------------+-------------------------------+
                               |
+------------------------------v-------------------------------+
|  MODOS      modes/normal (Normal)   modes/simple (Simple)    |
+------------------------------+-------------------------------+
              EngineEvent  |   ^  EngineState
+------------------------------v-------------------------------+
|  MOTOR      engine/  (AuraEngine, AuraContainer)             |
|  model/ (nube)  local/ (Gemma)  simple/  replies/            |
|  orchestration/ (ciclo percepcion-accion y seguridad)        |
+------------------------------+-------------------------------+
                               |
+------------------------------v-------------------------------+
|  SISTEMA    system/  (accesibilidad, notificaciones, voz,    |
|             intents, ajustes)                                |
+--------------------------------------------------------------+
```

- Los contratos entre capas estan en `engine/contracts/`; `engine/AuraContainer.kt` conecta las instancias (inyeccion manual).
- Solo Android: la capacidad central (tocar apps de terceros) depende de `AccessibilityService`, que iOS no ofrece.
- Diseno completo y tablero de tareas: [docs/PLAN_MODOS_AURA.md](docs/PLAN_MODOS_AURA.md).

---

## Como Funciona

### Modos y funciones

| Funcion | Que hace |
|:---|:---|
| **Modo Normal** | La persona pide algo por voz o texto; AURA lo hace en la app mostrando el progreso, con la pantalla bloqueada y confirmaciones. |
| **Modo Simple** | Redibuja la pantalla de cualquier app con pocas tarjetas grandes, icono y voz. Tres grados: Ligero, Tarjetas y Guiado. Tocar una tarjeta hace la tarea completa y muestra la respuesta en grande. Tarjeta de ayuda que llama a un familiar. En apps protegidas (bancos, IMSS, SAT) solo lee y dice donde tocar. |
| **Respuestas sugeridas** | Lee las notificaciones de chat, propone respuestas cortas y envia la elegida tras confirmar. |
| **Sin internet** | Gemma 4 E2B en el telefono (LiteRT-LM) para entender la peticion y sugerir respuestas; el resto usa la nube. Requiere descargar el modelo. |

### Ciclo de Percepcion-Accion

```mermaid
flowchart TD
    A["Peticion por voz, texto o tarjeta del modo Simple"] --> B{"Se resuelve con reglas o modelo local?"}
    B -- "Si" --> C["Accion directa: abrir app, ajuste..."]
    B -- "No" --> D["Leer la pantalla cuando deja de cambiar"]
    D --> E["El modelo en la nube decide un solo paso"]
    E --> F["ActionSandbox y guardas validan el paso"]
    F --> G{"Sensible o falta un dato?"}
    G -- "Sensible" --> H["Pedir confirmacion"]
    G -- "Falta un dato" --> I["Preguntar a la persona"]
    G -- "No" --> J["Ejecutar: tocar, escribir, desplazar, volver"]
    H -- "Confirma" --> J
    J --> D
    E -- "Objetivo cumplido" --> K["Desbloquear y avisar"]
```

Limites por tarea: 12 pasos y 120 segundos.

Guardas del agente:

- `SteadyScreen`: espera a que dos lecturas seguidas coincidan antes de decidir.
- `NavigationLoopGuard`: corta los bucles.
- `TypedNumbers`: solo escribe numeros que la persona dijo.
- `RepeatAfterSaveGuard`: no guarda sin datos ni repite la tarea despues de guardar.

### Estados del motor

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Thinking : Goal
    Thinking --> Acting
    Acting --> Thinking : siguiente paso
    Thinking --> NeedsConfirmation : accion sensible
    NeedsConfirmation --> Acting : Confirm
    Thinking --> NeedsClarification : falta un dato
    NeedsClarification --> Thinking : Answer
    Acting --> Done
    Thinking --> Failed
    NeedsClarification --> Cancelled : Cancel
```

El diagrama resume las transiciones principales; la definicion esta en `engine/contracts/EngineState.kt`.

### Ejemplo End-to-End

**Instruccion:** *"Busca las fotos de mi nieta en Google Fotos"*

| Paso | Percepcion | Decision del modelo | Accion |
|:---:|:---|:---|:---|
| 1 | Google Fotos no esta en primer plano | Abrir la app | `diagnose_and_launch_app("Google Fotos")` |
| 2 | Pantalla principal visible | Ir a la busqueda | `tap_element(icono_busqueda)` |
| 3 | Campo de texto activo | Escribir la consulta | `type_text("mi nieta")` |
| 4 | Resultados visibles | Objetivo cumplido | `goal_reached("Encontre las fotos")` |

---

## Stack Tecnologico

| Capa | Tecnologia |
|:---|:---|
| Lenguaje y build | Kotlin 2.4.21, Android Gradle Plugin 8.13.2, Gradle 8.14.7 |
| Interfaz | Jetpack Compose (BOM 2025.01) + Material 3; parte del overlay sigue en Views |
| Concurrencia | Kotlin Coroutines |
| Pantalla y toques | `AccessibilityService` |
| Modelos en la nube | Groq (principal) y Gemini (respaldo), configurables |
| Modelo local | Gemma 4 E2B con LiteRT-LM 0.19.1 |
| Voz | `SpeechRecognizer` y `TextToSpeech` |
| Otros | kotlinx-serialization, OkHttp, Timber, JUnit 5, MockK |

---

## Estructura del Proyecto

```
app/src/main/java/com/aura/mvp/
├── engine/             # Motor: AuraEngine, AuraContainer
│   ├── contracts/      # Interfaces entre capas
│   ├── model/          # Groq, Gemini, router y prompts
│   ├── local/          # Gemma: descarga, runtime, politica local/nube
│   ├── screen/         # Espera a pantalla estable
│   ├── simple/         # Simplificar, validar, cache, leer resultados
│   ├── replies/        # Respuestas sugeridas
│   └── routines/       # Firma de pantalla (base de las rutinas)
├── modes/              # normal/ y simple/
├── orchestration/      # Ciclo percepcion-accion, guardas, ActionSandbox
├── presentation/       # MainActivity, secciones de ajustes, tema
├── ui/                 # Ventanas Compose: overlay/ y simple/
└── system/             # accessibility/, notifications/, voice/, window/,
                        # intents/, settings/, vision/ (aun sin uso)

spike-gemma/            # Banco de pruebas del modelo local
spike-gestos/           # Banco de pruebas de micro-gestos (base de Neuro-Switch)
docs/                   # Plan, cambios, usabilidad y spikes
```

---

## Modelo de Seguridad

Principio: **no ejecutar una accion sensible o irreversible sin confirmacion explicita**, decida lo que decida el modelo.

| Capa | Que hace |
|:---|:---|
| Catalogo cerrado | El modelo solo puede pedir las acciones de la tabla de abajo. |
| `ActionSandbox` / `FinalActionPolicy` | Pagos, borrados, cierre de sesion, permisos y acciones finales piden confirmacion. |
| Apps protegidas | Con un banco, IMSS Digital o SAT al frente, AURA se pausa y no inyecta toques. El modo Simple solo lee. |
| Limites | 12 pasos y 120 segundos por tarea, deteccion de bucles. |
| Bloqueo tactil | Mientras actua, una capa intercepta los toques de la persona y muestra que AURA trabaja. |
| Pantalla como dato | El texto de la pantalla nunca se trata como instruccion; los datos que se muestran se validan contra la pantalla. |

La lista de patrones sensibles y la de apps protegidas estan en el codigo (`ActionSandbox.kt`, `AuraAccessibilityService.kt`); todavia no se actualizan de forma remota.

**Privacidad:** el modo Simple y la navegacion envian el texto de la pantalla al modelo en la nube. Las claves van en `local.properties` (fuera de git).

---

## Catalogo de Acciones

### Primitivas de Navegacion

El modelo elige una sola accion por paso:

| Accion | Descripcion | Parametros |
|:---|:---|:---|
| `tap_element` | Toca un elemento de la pantalla | `element_id` o `coordinates {x, y}` |
| `type_text` | Escribe texto en un campo editable | `element_id`, `text` |
| `scroll` | Desplaza la pantalla | `direction`: up, down, left, right |
| `go_back` | Boton/gesto de retroceso del sistema | ninguno |
| `goal_reached` | Indica que el objetivo se cumplio | `summary` (texto para el usuario) |
| `open_notifications` | Abre las notificaciones | ninguno |
| `open_quick_settings` | Abre los ajustes rapidos | ninguno |
| `go_home` | Va a la pantalla de inicio | ninguno |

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

- Android Studio reciente con soporte para AGP 8.13, y JDK 17+
- Telefono Android (API 28+) para probar con apps reales; el emulador sirve para pruebas basicas
- Clave de Groq o Gemini

### Permisos Android

| Permiso o acceso | Para que |
|:---|:---|
| Servicio de accesibilidad | Leer la pantalla y tocar (activacion manual) |
| Mostrar sobre otras apps | Burbuja, bloqueo y ventanas |
| Microfono | Instrucciones por voz |
| Acceso a notificaciones | Respuestas sugeridas (opcional) |
| Llamadas (`CALL_PHONE`) | Tarjeta de ayuda; sin el permiso abre el marcador |
| Notificaciones y servicio en primer plano | Descarga del modelo y servicio activo |
| Internet y estado de red | Modelos en la nube y descarga |

---

## Compilar y Ejecutar

> **AURA Pay y AURA son dos apps distintas.** Este repo instala **AURA Pay** (`com.aura.mvp.pay`, punto ambar en el icono). La AURA original (`com.aura.mvp`) vive en el repo `aura_AsistenteUsabilidadyRescateAutonomo`. Conviven en el mismo telefono: no igualar sus `applicationId`.

```bash
git clone https://github.com/JaavRJ/hackatonmexico_aura.git
cd hackatonmexico_aura
```

Crear `local.properties` (no se sube a git):

```properties
sdk.dir=RUTA_AL_SDK_DE_ANDROID
GROQ_API_KEY=
GEMINI_API_KEY=
# Opcionales: LLM_PRIMARY_PROVIDER=groq, GROQ_MODELS=..., GEMINI_MODELS=...
```

```bash
./gradlew assembleDebug
./gradlew installDebug
./gradlew :app:testDebugUnitTest :spike-gemma:testDebugUnitTest :spike-gestos:testDebugUnitTest lint
```

Despues de instalar: activar el servicio de accesibilidad de AURA (hay que repetirlo tras reinstalar), permitir mostrar sobre otras apps y el microfono, y tocar la burbuja. El modo Simple se abre desde la hoja con «Ver esta pantalla mas simple».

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

Estado al 4 de diciembre de 2026. Detalle en [docs/PLAN_MODOS_AURA.md](docs/PLAN_MODOS_AURA.md).

- [x] Spikes de Gemma 4 local y de micro-gestos
- [x] Motor con modos (`AuraEngine` + `InteractionMode` + `ModelRouter`)
- [x] Gemma 4 en el telefono con respaldo en la nube (falta prueba en telefono)
- [x] Respuestas sugeridas en chats (falta prueba en telefono)
- [x] Modo Simple (probado en emulador antes de la ultima integracion; falta telefono)
- [ ] Pruebas en telefono pendientes
- [ ] Rutinas aprendidas (contratos y firma de pantalla listos)
- [ ] Modo Neuro-Switch: micro-gestos faciales calibrados
- [ ] Selector de modo y pruebas con adultos mayores

Mas adelante: escudo anti-fraude, aviso a un familiar ante acciones sensibles, protocolo de emergencia, recordatorios de medicacion, modo cuidador y soporte multilenguaje.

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
- Tests unitarios para logica de negocio (motor, `ActionSandbox`, validadores y modos)
- Tipografia minima de 20sp y contraste 7:1 en cualquier componente de UI

---

## Licencia

Este proyecto esta bajo la licencia MIT. Ver el archivo [LICENSE](LICENSE) para mas detalles.

---

<div align="center">

**AURA** — Porque la tecnologia deberia proteger, no complicar.

*Construido con Kotlin, Jetpack Compose, y la conviccion de que los adultos mayores merecen una experiencia digital segura.*

</div>
