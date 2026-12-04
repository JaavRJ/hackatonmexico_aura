# AURA: corrección de resultados y renovación de interfaz

Fecha: 8 de octubre de 2026.
Rama de origen: `correccion_bugs`.
Rama de trabajo: `fix/resultados-interfaz`.
Base de trabajo: `dfcb7e4`; comparación con su padre `8b4a894`.

## Objetivo y alcance

Corregir causas identificables de la degradación del agente, revisar el proyecto globalmente y mejorar la interfaz para personas mayores. Se conservan la navegación por accesibilidad, los comandos locales, el asistente flotante y la salida de voz. Los cambios están en una rama derivada de la rama existente.

El diagnóstico se basa en código y en la comparación de commits. Sin claves de los proveedores ni un teléfono conectado no se puede medir la tasa real de éxito ni atribuir toda la diferencia a un modelo concreto. Las pruebas automáticas reproducen fallos de protocolo y lógica; la prueba de campo sigue siendo necesaria.

## Diagnóstico de la regresión

| Hallazgo | Consecuencia | Corrección |
| --- | --- | --- |
| El último commit serializa varias ventanas y asigna IDs globales; al ejecutar, el índice se busca desde cero en cada raíz. | `n42` puede seleccionar un control distinto, especialmente con diálogos o teclado. | Cada nodo conserva `windowId` y la ruta de hijos. La ejecución resuelve esa identidad y comprueba texto, descripción, recurso, clase, capacidades y posición actuales. |
| La percepción incluía teclado, ventanas del sistema y otras aplicaciones. | El modelo puede interpretar un campo ajeno como buscador o compositor. | Exclusión de teclado y overlays propios; selección de ventanas del paquete en primer plano; barras del sistema sin foco se excluyen. |
| El contexto reciente recomienda escribir en el primer campo editable antes de comprobar el chat. | Puede redactar en otro destinatario o confundir búsqueda y mensaje. | El contexto del destinatario tiene prioridad; los campos se describen sin inventar su finalidad. |
| La escritura redirige un nodo incorrecto al primer editable y usa el portapapeles como respaldo. | Escribe en campos diferentes al solicitado y sobrescribe el portapapeles. | Solo se escribe en el campo editable identificado, habilitado y aún coincidente. Si cambió, se vuelve a percibir. |
| Una respuesta libre se convierte en aclaración antes de probar otro modelo. | Un proveedor que responde sin herramienta interrumpe la tarea aunque otro pueda resolverla. | Una sola herramienta obligatoria, parámetros comprobados y fallback después de validar la acción. |
| Hay valores predeterminados permisivos para argumentos faltantes. | Una herramienta mal formada puede activar Wi-Fi o desplazar hacia abajo sin haberlo pedido. | Rechazo de parámetros faltantes, booleanos inválidos, IDs vacíos, direcciones desconocidas, JSON incompleto y múltiples herramientas. |
| El presupuesto de salida es de 300 tokens incluso para modelos con razonamiento. | Respuestas truncadas sin acción utilizable. | Presupuesto de 2048 tokens y parámetro de salida correspondiente a cada proveedor. |
| Las excepciones de cancelación se absorben dentro del fallback y la llamada HTTP es bloqueante. | Cancelar puede dejar peticiones en curso y lanzar otras llamadas. | OkHttp asíncrono ligado a la cancelación de la corrutina; cierre del cuerpo HTTP; cancelación propagada. |
| Tres retrocesos acumulados o tres desplazamientos siempre se consideran bucle. | Tareas válidas en listas largas se interrumpen con preguntas sobre contactos aunque no sean chats. | Detección por paquete, huella de pantalla y acción repetida. Se permite avanzar por pantallas diferentes. |
| El historial afirma que cada retroceso descarta un chat incorrecto. | Sesga todas las tareas hacia una búsqueda de contactos. | Historial factual de lo ejecutado. |

También se encontró que `AppLauncher` usa subcadenas para alias: `x` podía coincidir con `Excel`, y `face` con palabras ajenas. Ahora los alias requieren palabras completas y las coincidencias parciales de aplicaciones instaladas deben ser únicas.

## Comportamiento del agente

- Groq vuelve a ser el proveedor preferido, como en el commit anterior, cuando su clave está configurada. Gemini permanece disponible como respaldo o proveedor preferido configurable.
- Los modelos y el orden se configuran desde `local.properties`: `LLM_PRIMARY_PROVIDER`, `GROQ_MODELS` y `GEMINI_MODELS`. Se incluye `local.properties.example` sin credenciales.
- Los errores HTTP 429 permiten un único reintento acotado después de probar las alternativas; se respeta `Retry-After` numérico de hasta 10 segundos. Los errores de configuración no se reintentan.
- Dentro de Groq se prioriza `openai/gpt-oss-120b`; permanecen `openai/gpt-oss-20b` y `qwen/qwen3.8-27b` como respaldo. No se afirma una mejora medida del modelo: este orden requiere evaluación con las tareas reales del equipo.
- No se hizo un rollback completo: se conservaron TTS, protección frente a callbacks de sesiones viejas y soporte multimodelo.
- Cada tarea tiene un máximo de 12 decisiones y 120 segundos. El agotamiento pide una instrucción más concreta; una ejecución fallida no se anuncia como éxito.
- La finalización necesita una pantalla legible y no puede seguir inmediatamente a una acción fallida. Abrir ajustes de Wi-Fi/Bluetooth no prueba que el estado cambió: después de esa acción se busca evidencia del interruptor correspondiente.
- `ActionSandbox`, antes sin uso en el ciclo real, ahora valida los toques y la escritura. Se rechazan controles inexistentes, deshabilitados o no editables. Las acciones finales (enviar, comprar, llamar, etc.) pasan por `FinalActionPolicy` y `ConfirmationGate`: se muestra una pregunta breve, se pide Confirmar o Cancelar y se vuelve a comprobar que la pantalla no cambió antes de continuar. Unificar este ciclo con la FSM sigue pendiente (ver tabla de pendientes).
- Un toque por coordenadas de respaldo solo usa el nodo vivo previamente comprobado. Si Android no acepta el gesto, se restaura el bloqueo táctil.
- El árbol conserva contenedores desplazables, estados enfocado/marcado/habilitado, un límite de 100 nodos y un límite de profundidad de recorrido. Los nodos raíz se liberan después de cada captura.
- Se añadió la declaración de visibilidad del servicio de reconocimiento de voz y se restauró la tolerancia de 3.5 segundos de silencio del motor, además del autoenvío de 4.5 segundos existente. Ante errores de permisos/audio o falta de motor se ofrece escritura.
- El arranque retrasado del agente queda registrado y se cancela al cerrar el asistente; se evita enviar dos veces durante la transición. El desbloqueo se ejecuta en `finally` y se cancela el ámbito del servicio al destruirlo.
- La suspensión al salir de una app sensible ahora comprueba el fin del periodo de espera mediante un temporizador, sin depender de que llegue otro evento de cambio de ventana.

## Interfaz

La pantalla inicial de laboratorio se reemplazó por una pantalla de uso cotidiano:

- Identidad visual azul profundo y verde, tarjetas redondeadas y jerarquía clara.
- Tema claro y oscuro siguiendo la preferencia del sistema.
- Botón principal «Hablar con AURA», ejemplos de peticiones y alternativa de escritura.
- Dos tarjetas de configuración con estado real y acceso directo a los permisos necesarios.
- Solicitud de micrófono desde la actividad y apertura fiable del asistente a través del servicio, incluso si todavía no existía el overlay.
- Pantalla desplazable, respeto de zonas del sistema, texto mayor y controles principales de al menos 64–68 dp.
- Diagnóstico de lectura disponible únicamente en compilaciones debug. Se retiró la ejecución manual de decisiones desde la pantalla inicial, que además evitaba las validaciones del flujo real.
- Los errores tienen un aviso de color distinto y carecen de la marca de éxito; no se presentan como tareas completadas.
- El botón flotante admite `performClick` y una etiqueta accesible para TalkBack además del arrastre.
- El asistente flotante usa una paleta coherente, etiquetas sin corchetes, botones de cierre/escritura mayores y un contenedor desplazable para pantallas pequeñas o teclado visible.

La interfaz Compose `ConserjeBottomSheet` no es la que abre el botón flotante: el flujo real usa vistas Android en `ConserjeOverlayService`. La renovación del overlay se aplicó a esas vistas.

## Compilación y validación

Se completó el Gradle Wrapper (`gradlew`, `gradlew.bat` y su JAR). Se eliminó la ruta fija `C:/Users/javis/.gradle`, se ajustó AGP a 8.7.3 para SDK 35 y se retiró una dependencia GenAI sin uso: el agente consume HTTP mediante OkHttp. Lint detectó dos errores heredados de permisos: se retiró la solicitud de `BIND_ACCESSIBILITY_SERVICE` como permiso de aplicación (se mantiene como protección del servicio) y se sustituyó `QUERY_ALL_PACKAGES` por consultas de actividades de lanzador, además de voz/TTS. Se habilitó JUnit Platform; antes las dependencias JUnit 5 no tenían la configuración del ejecutor.

Requisitos: JDK 17, Android SDK con plataforma 35 y herramientas de compilación 34.0.0. Configurar `sdk.dir` en `local.properties` o `ANDROID_HOME`. No se necesitan claves para compilar ni para ejecutar las pruebas unitarias.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Pruebas de regresión: validación de herramientas, fallback ante respuestas libres/errores HTTP/truncamiento, cancelación de peticiones, contexto del destinatario, bucles frente a desplazamientos válidos, instrucciones compuestas, controles sensibles/deshabilitados, alias ambiguos, identidad de ventanas y evidencia de ajustes.

**Resultado de validación:** `BUILD SUCCESSFUL`. APK debug generado en `app/build/outputs/apk/debug/app-debug.apk`; 28 pruebas, 0 fallos y 0 errores. Android Lint: 0 errores y 41 advertencias; no se desactivaron reglas ni se añadió un baseline para ocultar errores. Las advertencias incluyen versiones más recientes, cadenas pendientes de externalizar, recursos/atributos heredados, referencias estáticas a servicios y una advertencia del analizador sobre el FAB anónimo pese a implementar `performClick`. La comprobación visual/TalkBack sigue pendiente en dispositivo.

En este equipo se prepararon JDK 17 y SDK temporalmente bajo `/tmp/aura-toolchain`, porque originalmente solo había JDK 25, no había SDK y el wrapper estaba incompleto. La validación se ejecutó así:

```sh
JAVA_HOME=/tmp/aura-toolchain/jdk/Contents/Home \
ANDROID_HOME=/tmp/aura-toolchain/android-sdk \
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon --console plain
```

Esas rutas son locales y temporales; cada integrante debe configurar su propio JDK/SDK. Los informes están en `app/build/reports/tests/testDebugUnitTest/index.html` y `app/build/reports/lint-results-debug.html`. `git diff --check` pasó sin errores.

No hubo un dispositivo/emulador conectado (`adb devices` vacío), ni claves locales configuradas. No se realizaron envíos reales, compras ni llamadas a los proveedores durante las pruebas.

## Análisis global: siguientes mejoras prioritarias

| Prioridad | Mejora | Motivo y criterio de aceptación |
| --- | --- | --- |
| Alta | Medir contra `8b4a894` y esta rama con un conjunto fijo de tareas. | Ejecutar cada tarea varias veces en el mismo teléfono y estado inicial; registrar éxito observado, pasos, tiempo, proveedor y errores. No confundir compilación con eficacia real. |
| Alta | Verificación de objetivos específica por tarea. | La finalización sigue dependiendo del modelo en navegación general. Para mensajes verificar destinatario, texto nuevo y compositor vacío; para reproducción verificar estado; nunca reintentar el envío sin evidencia. |
| Alta | Esperar cambios estables de pantalla y la finalización de gestos. | Las pausas actuales no prueban que terminó una animación o red. `dispatchGesture` aceptado no significa completado. Añadir señales/eventos y pruebas de cancelación durante gestos. |
| Alta | Unificar el ciclo real con FSM y confirmación suspendida. | La FSM existe, pero el overlay ejecuta directamente `SingleStepExecutor`. Hace falta guardar acción y snapshot pendientes, confirmar y volver a validar antes de continuar. |
| Alta | Privacidad y credenciales fuera del APK. | BuildConfig incluye claves del cliente y algunos logs aún contienen textos de usuarios/pantallas. Para distribución usar un backend con autorización, ocultar contenido sensible y definir consentimiento/retención. |
| Media | Robustecer extracción semántica para cada fabricante. | Priorizar encabezados, campos y botones frente a listas extensas; conservar relaciones padre-hijo; probar ventanas, diálogos y WebViews en Android 9–15 y MIUI/HyperOS. El límite de 100 nodos sigue siendo un compromiso. |
| Media | Integrar captura/visión únicamente si el árbol no basta. | `ScreenCapture` existe pero no hay una ruta de decisión multimodal conectada. No anunciar rescate visual hasta implementarlo y probarlo. |
| Media | Ciclo de vida del servicio flotante. | Revisar reinicios/revocación de permisos y restricciones de ejecución en segundo plano; el servicio actual no implementa una notificación de primer plano persistente. |
| Media | Revisar voz con personas mayores. | Medir pausas naturales, acumulación de frases, tiempos de TTS y autoenvío. Algunos motores ignoran las opciones de silencio; probar ruido, interrupciones y cambios entre voz/texto. |
| Media | Evaluar accesibilidad visual y TalkBack en dispositivo. | Comprobar tamaños de fuente grandes, contraste de cada combinación, foco, orientación y teclado; la nueva composición necesita validación visual real. |
| Baja | Limpiar componentes heredados y centralizar configuración. | Unificar colores del overlay con Compose, retirar UI no usada, externalizar cadenas y consolidar máximos de pasos/tiempo/modelos para evitar divergencias. |

## Prueba manual sugerida

1. Instalación limpia: permisos inicialmente desactivados, activar ayuda y botón flotante; aceptar/denegar micrófono y comprobar escritura.
2. Probar «Abre WhatsApp» y «Enciende la linterna» sin conexión: deben seguir el camino local.
3. Probar «Abre WhatsApp y busca a …», desde AURA y desde otra app, con contactos de prueba y nombres similares; comprobar que no escribe en un destinatario distinto.
4. Buscar contenido en YouTube/Google Fotos y recorrer una lista de más de tres pantallas: no debe interrumpir avances reales.
5. Abrir diálogos y teclado mientras navega: los IDs de otras ventanas no deben seleccionar otros controles.
6. Cancelar mientras consulta el modelo y cerrar el asistente justo después de enviar la instrucción: ninguna nueva tarea debe arrancar tras el cierre.
7. Solicitar Wi-Fi/Bluetooth en ambos estados: solo confirmar finalización si existe evidencia del estado requerido.
8. Revisar una acción sensible: debe detenerse y devolver el control, sin ejecutarla automáticamente.
9. Salir de una app bancaria y esperar ocho segundos: la suspensión debe finalizar sin necesitar navegar nuevamente.
10. Probar interfaz en modo claro/oscuro, pantalla pequeña, orientación horizontal, letra ampliada y teclado visible.

## Referencias verificadas

- [Compatibilidad de AGP 8.7 con API 35, Gradle y JDK](https://developer.android.com/build/releases/agp-8-7-0-release-notes).
- [SpeechRecognizer: visibilidad del servicio y ciclo de vida](https://developer.android.com/reference/android/speech/SpeechRecognizer).
- [Groq: herramientas y argumentos estructurados](https://console.groq.com/docs/tool-use/overview).
- [Groq: modelos retirados y reemplazos](https://console.groq.com/docs/deprecations). Los Llama mencionados en comentarios antiguos no son una opción predeterminada adecuada para cuentas estándar en esta fecha.
- [Gemini: modelos publicados](https://ai.google.dev/gemini-api/docs/models) y [compatibilidad HTTP](https://ai.google.dev/gemini-api/docs/openai). Los nombres Gemini del último commit sí aparecen en el catálogo; no se los trató como modelos inexistentes.

## Actualización de la cadena de compilación

Versiones (antes → después), verificadas en fuentes oficiales el 2026-11-18:

| Componente | Antes | Después | Fuente |
|---|---|---|---|
| AGP | 8.2.2 | 8.13.2 (última 8.13.x estable) | [Google Maven](https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/maven-metadata.xml); requisitos en [notas de AGP](https://developer.android.com/build/releases/gradle-plugin) |
| Gradle | 8.11.1 | 8.14.7 (última 8.x; AGP 8.13 pide mínimo 8.13) | [services.gradle.org](https://services.gradle.org/versions/all), con `distributionSha256Sum` oficial |
| Kotlin | 2.0.21 | 2.4.21 (última 2.4.x estable; AGP 8.5.2 a 9.3.1, Gradle 7.6.3 a 9.7.0) | [Kotlin Gradle](https://kotlinlang.org/docs/gradle-configure-project.html), [soporte AGP](https://developer.android.com/build/kotlin-support) |
| kotlinx-coroutines | 1.9.0 | 1.11.0 (la que exige LiteRT-LM 0.19.1) | metadatos de `litertlm-android` |

Se quitó: `android.suppressUnsupportedCompileSdk=35` (AGP 8.13 soporta hasta API 36), `-Xskip-metadata-version-check` en `:spike-gemma`, y los bloques `kotlinOptions { jvmTarget }`, reemplazados por `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_11) } }` en los tres módulos (el target sigue siendo 11).

JDK de Gradle: Gradle 8.14 corre con JDK 17 a 24; el soporte de JDK 25 llega con Gradle 9.1 ([compatibilidad](https://docs.gradle.org/current/userguide/compatibility.html)). El JBR 25 de Android Studio 2026.2 por defecto **no sirve** para este proyecto. En Android Studio: Settings > Build, Execution, Deployment > Build Tools > Gradle > «Gradle JDK» y elegir un JDK 17 o 21 (por ejemplo `jbr-17`, o un JDK instalado). En línea de comandos, usar JDK 17 o 21 en `JAVA_HOME`. No se versiona ninguna ruta local de JDK.

## Fase 1: motor separado de la presentación (2 dic 2026)

- El overlay ya no llama al ejecutor: `NormalMode` envía `EngineEvent` (`Goal`, `Answer`, `Confirm`, `Cancel`) a `AuraEngine` (`DefaultAuraEngine`) y dibuja según `EngineState`. `AuraContainer` arma las instancias (inyección manual).
- Modelos: `LLMGateway` es una fachada sobre `ModelRouter` (Gemini y Groq como `LanguageModel`, mismo fallback y mismas peticiones HTTP).
- Esperas: el ejecutor espera a que la pantalla deje de cambiar (`ScreenStabilizer`) en lugar de pausas fijas de 250–800 ms.
- La confirmación de acción sensible y el banner de resultado se dibujan con Compose (`ComposeOverlayHost`) con los mismos textos, colores y tamaños; el resto sigue en Views hasta las Fases 4 y 6.
- Detalle y diferencias aceptadas: `docs/PLAN_MODOS_AURA.md` §12.2.1 y §12.2.2.

## Integración de las dos versiones del modo Simple (4 dic 2026)

`origin/main` (PR #1 a #5) y los arreglos locales de `feat/modos-aura` habían rehecho el modo Simple en paralelo. Se integraron con **main como base**.

- **De main:** cada tarjeta es una tarea del motor; resultado en grande con voz; ayuda familiar; apps protegidas en solo lectura; guardas `SteadyScreen`, `TypedNumbers` y `RepeatAfterSaveGuard`.
- **Conservado de la rama:** presupuesto único de 20 s con un reintento y motivo de fallo en el log (`SimpleScreenProducer`); se aceptan 2 opciones; limpieza de datos (etiquetas repetidas, símbolos, listas de integrantes) y de la pregunta guiada; recorte del prompt; `ScreenPackagePicker`; cerrar una aclaración pendiente la cancela; el agente no inventa el texto de un mensaje.
- **Descartado:** toque directo con reintento y reubicación de nodos, bloqueo de la app entre pasos, ventana de accesibilidad para gestos y los ajustes de vista de `fix/simple-vista` (texto ajustado, columnas de Ligero, insets). Siguen en el historial (`98d1b06`) si se quieren recuperar.
- **Cambios de comportamiento respecto a ambas:** una pregunta guiada inservible queda vacía y la pregunta se arma con las opciones; toda opción necesita un botón real.
- **Verificado:** 530 pruebas de `:app`, 29 de `:spike-gemma`, 26 de `:spike-gestos` y lint sin errores. **No** se probó en emulador ni en teléfono después de integrar.
