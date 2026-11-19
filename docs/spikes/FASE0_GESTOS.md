# Fase 0: spike de detección de micro-gestos (Neuro-Switch)

Módulo: `:spike-gestos` (`applicationId com.aura.spike.gestos`). App independiente; no toca `:app`.
Objetivo: demostrar y medir que MediaPipe Face Landmarker + CameraX detectan tres micro-gestos con fiabilidad, desde un servicio en primer plano, con otra app (p. ej. WhatsApp) al frente. Ver `docs/PLAN_MODOS_AURA.md`, secciones 4 y 9.

Estado: **código compilado y probado con pruebas unitarias; NO medido en teléfono** (no había dispositivo). La tabla de resultados (sección 7) está vacía a propósito.

## 1. Hallazgos verificados (con fuente)

| Tema | Hallazgo | Fuente |
| --- | --- | --- |
| Dependencia MediaPipe | `com.google.mediapipe:tasks-vision`. La guía oficial usa `latest.release`. El metadato del repositorio Maven de Google lista `1.2.3` como última (nov 2026). **El spike fija `0.10.26.1`** (línea 0.10.x estable, probada con AGP 8.2.2) y no la 1.x, que no se probó. | [Guía Android](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker/android); metadatos: `dl.google.com/dl/android/maven2/com/google/mediapipe/tasks-vision/maven-metadata.xml` |
| Modelo | `https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task` (3,76 MB; es un zip con detector, landmarks y `face_blendshapes.tflite`). SHA-256 del archivo incluido: `64184e22...c9ff`. | [Guía Face Landmarker](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker) |
| Modo LIVE_STREAM | `RunningMode.LIVE_STREAM`, `setOutputFaceBlendshapes(true)`, `setNumFaces(1)`, `setResultListener` obligatorio; `detectAsync(MPImage, timestampMs)` con marca de tiempo en ms. La tarea descarta cuadros cuando está ocupada. *(Que las marcas deban ser estrictamente crecientes es **inferido**: no está documentado para LIVE_STREAM en las páginas consultadas; el spike las fuerza crecientes por prudencia.)* | [Guía Android](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker/android) |
| Blendshapes | 52 coeficientes por cara. La página oficial solo cita como ejemplo `browDownLeft/Right`, `browInnerUp`, `jawOpen`, `eyeBlinkRight`. | [Guía Face Landmarker](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker) |
| Izquierda/derecha | Los `*Left`/`*Right` describen **la cara del sujeto**, no la del espectador. «Una imagen reflejada horizontalmente invierte estos resultados.» | Misma guía |
| CameraX | La versión estable más reciente según la página de releases es 1.7.0 (nov 2026); no pude confirmar su compatibilidad con compileSdk 35/AGP 8.2.2, y el mismo texto menciona que `camera-compose` exige compileSdk 37 y AGP 9.2. **El spike usa `1.4.2`** (existe en Maven de Google; serie con compileSdk 35). `ImageProxy.toBitmap()` y `ResolutionSelector` están disponibles desde 1.3. | [Releases CameraX](https://developer.android.com/jetpack/androidx/releases/camera) |
| Tipo `camera` | Manifiesto: `android:foregroundServiceType="camera"` y permiso `FOREGROUND_SERVICE_CAMERA` (además de `FOREGROUND_SERVICE`). Requisito en ejecución: permiso `CAMERA` concedido **antes** de `startForeground()`. Si falta el tipo: `MissingForegroundServiceTypeException`; si falta el permiso del tipo: `SecurityException`. | [Tipos de FGS](https://developer.android.com/develop/background-work/services/fgs/service-types), [Android 14: tipos requeridos](https://developer.android.com/about/versions/14/changes/fgs-types-required) |
| Regla while-in-use | Con target 14+, crear un FGS de tipo `camera` con la app en segundo plano lanza `SecurityException` (la app «no tiene ahora» el permiso). Hay que llamar `startForegroundService()` mientras hay una actividad visible, salvo excepciones (inicio por interacción con notificación, widget, componente del sistema, etc.). `checkSelfPermission` devuelve GRANTED aun en segundo plano, así que no sirve para detectarlo. | [Restricciones de inicio desde segundo plano](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) |
| Excepciones relevantes | Con `SYSTEM_ALERT_WINDOW` (target 15+ además debe haber una ventana overlay visible) se puede iniciar un FGS desde segundo plano; **esa excepción es para la restricción de inicio, no se confirmó que exima la regla while-in-use de cámara**: no depender de ello. | Misma página |
| Logcat de diagnóstico | Si el FGS se inició desde segundo plano y no tiene cámara: `Foreground service started from background can not have location/camera/microphone access: service ...`. | Misma página |
| Notificaciones | Android 13+: `POST_NOTIFICATIONS` es permiso de ejecución; **no es necesario para iniciar un FGS**, pero el FGS debe incluir notificación. Si se deniega, el FGS corre y aparece en el Administrador de tareas pero no en el cajón de notificaciones (el botón Detener de la notificación quedaría inaccesible). Notificación con prioridad ≥ `PRIORITY_LOW`. | [Permiso de notificaciones](https://developer.android.com/develop/ui/views/notifications/notification-permission), [Lanzar un FGS](https://developer.android.com/develop/background-work/services/fgs/launch) |
| Play Store | Con target 14+ hay que declarar el tipo de FGS en Play Console (Política > Contenido de la app). No aplica al spike, sí a la fase 6. | [Tipos de FGS](https://developer.android.com/develop/background-work/services/fgs/service-types) |

### No confirmado (hay que verificar en teléfono)

- Que los blendshapes de mirada del cuadro **sin reflejar** de la cámara frontal correspondan a izquierda/derecha del sujeto tal como supone `Puntajes` (la doc dice «del sujeto», pero no precisa el comportamiento exacto con la imagen cruda de CameraX). Mitigación incluida: la calibración compara ambas hipótesis y activa `invertirLados` automáticamente; también hay un interruptor manual.
- La lista completa de 52 nombres no está en las páginas oficiales consultadas (el PDF de la tarjeta del modelo no se pudo leer como texto). Los 8 nombres usados siguen la convención ARKit y son los que expone MediaPipe; confirmar con un volcado de `categoryName()` en el primer arranque (el spike registra los puntajes; si un nombre no existe, el puntaje queda en 0 y la calibración lo marcará «no distinguible»).
- Que la cámara siga entregando cuadros tras un largo rato con la pantalla apagada o con otra app en modo exclusivo de cámara (videollamada): se debe probar.
- `SYSTEM_ALERT_WINDOW` y su efecto sobre el arranque en segundo plano: no se usa como atajo; el servicio se inicia con la actividad visible.

## 2. Cómo cumple el spike las restricciones de Android 14/15

| Regla | Dónde se cumple |
| --- | --- |
| Tipo `camera` + permisos | `AndroidManifest.xml`: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CAMERA`, `foregroundServiceType="camera"` |
| Tipo pasado en ejecución | `GestosService.ponerEnPrimerPlano()` usa `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_CAMERA)` |
| `CAMERA` concedido antes de promover | Se verifica `checkSelfPermission` y, si falta, el servicio se detiene; la pantalla pide el permiso antes de habilitar «Iniciar servicio» |
| While-in-use | Los botones de inicio están en la actividad visible (`MainActivity`); el servicio nunca se arranca desde un receptor ni en segundo plano |
| Fallos del sistema | `SecurityException` / `ForegroundServiceStartNotAllowedException` capturadas, escritas a logcat y CSV (`tipo=error`) |
| `POST_NOTIFICATIONS` | Se solicita en la pantalla; el servicio funciona sin él, pero entonces el botón Detener de la notificación no se ve (usar el botón de la app) |
| Notificación persistente | Canal `IMPORTANCE_LOW`, `setOngoing(true)`, botón «Detener» |
| Overlay | `SYSTEM_ALERT_WINDOW` solo para el spike (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_TOUCHABLE`); si no se concede, el servicio corre sin overlay |

## 3. Mapa gesto → blendshapes

Los lados son los **de la persona** (izquierda = su izquierda). Cámara frontal: la imagen cruda de `ImageAnalysis` no está reflejada (la vista previa sí lo estaría); el spike rota el cuadro según `rotationDegrees` y no lo refleja.

| Evento | Puntaje | Blendshapes | Notas |
| --- | --- | --- | --- |
| `IZQUIERDA` | media de | `eyeLookOutLeft`, `eyeLookInRight` | Ojo izquierdo hacia afuera + ojo derecho hacia adentro = mirar a su izquierda |
| `DERECHA` | media de | `eyeLookInLeft`, `eyeLookOutRight` | Simétrico |
| `TERCERO` (boca) | `jawOpen` | `jawOpen` | Opción por defecto |
| `TERCERO` (cejas) | `browInnerUp` | `browInnerUp` | Alternativa; elegir la más separable en la calibración |
| `PAUSA` | mínimo de | `eyeBlinkLeft`, `eyeBlinkRight` | Ambos ≥ 0,60 durante ≥ 2 s; el mínimo evita que un guiño cuente. Se repite para reanudar |

Con los ojos cerrados no se evalúa ningún gesto: los blendshapes de mirada no son fiables con el párpado bajado y así un parpadeo (100 a 400 ms) nunca cuenta.

## 4. Umbrales iniciales (antes de calibrar)

| Parámetro | Valor | Motivo |
| --- | --- | --- |
| Umbral mirada izq./der. | 0,45 | Mirada lateral voluntaria suele dar puntajes altos; 0,45 deja margen sobre el ruido en reposo. **Hipótesis a validar.** |
| Umbral boca (`jawOpen`) | 0,50 | Hipótesis a validar |
| Umbral cejas (`browInnerUp`) | 0,50 | Hipótesis a validar; las cejas varían mucho entre personas |
| Ojos cerrados (pausa) | 0,60 | Hipótesis a validar |
| Sostén mínimo | 600 ms | Del plan; ajustable 300 a 1500 ms |
| Refractario | 1 000 ms | Del plan; ajustable 500 a 3000 ms |
| Pausa | 2 000 ms | Del plan |
| Tolerancia a huecos | 150 ms | No reiniciar el sostén por un cuadro ruidoso |
| Calibración | umbral = (p95 reposo + mediana del pico de cada gesto) / 2; distinguible si la separación es ≥ 0,15 y las 3 repeticiones superan el umbral | Reposo 5 s; cada repetición toma el percentil 75 de sus cuadros |

**Qué mide la latencia.** Es solo la inferencia de MediaPipe: desde que se envía el cuadro con `detectAsync` hasta que llega el resultado al listener. No incluye la captura de la cámara ni la conversión del cuadro previas al envío, ni el tiempo de sostén (600 ms por defecto) ni el refractario; la demora real captura→evento es mayor.

**Qué hace `PAUSA`.** Es un gesto de alternancia: ojos cerrados 2 s pausan la detección y repetirlo la reanuda (el clasificador expone `pausado`). En el CSV se registra como `tipo=pausa`, en la columna `pausas`, y no cuenta como falso positivo en modo reposo.

**Histéresis y huecos.** Tras disparar, el gesto solo se rearma si todos los puntajes bajan de 0,8 × umbral (`histeresisRearme`); huecos (incluido «sin rostro») de más de 150 ms reinician el sostén. La calibración descarta cuadros con ojos cerrados y decide la inversión de lados antes de calcular los umbrales.

**Columnas del CSV.** Texto entrecomillado según RFC 4180. Se añaden `pct_cuadros_con_rostro`, `cuadros_descartados` (enviados a MediaPipe sin resultado; no incluye los que CameraX descarta antes con `KEEP_ONLY_LATEST`) y `pausas`.

Ninguno de estos valores está medido todavía; los definitivos salen de la tabla de la sección 7.

## 5. Cómo probar en el teléfono

1. Compilar el APK: `ANDROID_HOME=<ruta al SDK> ./gradlew :spike-gestos:assembleDebug`. APK en `spike-gestos/build/outputs/apk/debug/`. Instalar: `adb install -r spike-gestos-debug.apk` (se necesita Android 9+; ideal 14 o 15).
2. Abrir «Spike Gestos AURA». Pulsar «Pedir cámara y notificaciones» y aceptar. Pulsar «Permitir overlay» y activarlo.
3. **Calibrar**: pulsar «Calibrar»; luz frontal, sin lentes oscuros. Reposo 5 s y luego, por cada gesto (mirar izquierda, derecha, abrir boca, levantar cejas), 3 repeticiones guiadas. Anotar qué gestos salen «NO distinguible» y si dijo «Lados invertidos».
4. Ajustar sostén y refractario si hace falta; elegir tercer gesto (boca o cejas).
5. **Prueba con otra app al frente**: con la actividad visible pulsar «Iniciar servicio», pasar a WhatsApp (inicio, un chat) y hacer cada gesto 10 veces, con pausas. El overlay muestra último gesto, FPS y latencia. Verificar en logcat (`adb logcat -s AuraSpikeGestos`) los eventos.
6. Probar pausa (ojos cerrados 2 s) y reanudar.
7. **Modo reposo**: «Modo reposo 5 min». Hablar, leer, mirar la pantalla y parpadear con normalidad, sin hacer gestos intencionales. Al terminar el servicio escribe el resumen; los `evento` de ese periodo son falsos positivos.
8. Probar también con la pantalla bloqueada o apagada y con la app en segundo plano ≥ 10 min (batería y temperatura).
9. Recuperar resultados: `adb pull /sdcard/Android/data/com.aura.spike.gestos/files/resultados_gestos.csv`. Columnas: `fecha,tipo,modo,gesto,fps,lat_media_ms,lat_p95_ms,eventos,eventos_por_min,duracion_s,falsos_positivos,pct_cuadros_con_rostro,cuadros_descartados,pausas,notas`; `tipo` = `inicio`, `muestra` (cada 5 s), `evento`, `pausa`, `resumen`, `error`.

## 6. Pruebas automáticas

`./gradlew :spike-gestos:testDebugUnitTest` (JUnit 5, secuencias sintéticas a ~30 fps): disparo tras el sostén, sin disparo con pico corto, mantener no repite, refractario, parpadeo ignorado, parpadeo que reinicia el sostén, pausa y reanudación, sin rostro, lados invertidos, huecos de un cuadro, y calibración (umbral punto medio, gesto indistinguible, repetición floja, lados invertidos, elección del tercero).

## 7. Resultados (por llenar en el teléfono)

| Teléfono / Android | Persona (lentes, luz) | FPS | Latencia media / p95 (ms) | Aciertos izq. | der. | tercero | Falsos positivos en 5 min | Temp. y batería tras 30 min | Notas |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| POCO X5 Pro 5G / Android 14 | Usuario del equipo, interior | ~16.5 (11–20) | ~45 / ~70 (picos de 200–600 ms) | 2 (sin conteo /10) | 1 (sin conteo /10) | 2 boca (sin conteo /10) | 1 en 1 min 46 s (prueba corta; en los primeros 20 s, con rostro detectado 79 %) | no medido | 18 nov 2026. Calibración: derecha 0.47, boca 0.17; izquierda y cejas quedaron en el valor por defecto; sin inversión de lados. Pausa funcionó. CSV: `resultados_gestos.csv` |
|  |  |  |  | /10 | /10 | /10 |  |  |  |

Criterio de la fase 6 (plan sección 9): falsos positivos < 1 por 5 min en reposo.

## 8. Riesgos y mitigaciones

| Riesgo | Mitigación |
| --- | --- |
| Poca luz o contraluz | Mensaje en calibración; medir FPS y tasa de «sin rostro»; en la fase 6 avisar si no hay rostro |
| Lentes (reflejos, montura gruesa) | Probar con y sin lentes; calibración por persona; elegir cejas o boca si la mirada no separa |
| Mirada poco fiable en ELA avanzada (movilidad ocular limitada) | Tercer gesto configurable y umbrales por persona; el gesto «indistinguible» se reporta en calibración |
| Batería y temperatura con cámara continua | 320x240, solo el último cuadro (FPS real por medir); medir en 30 min; opción de pausa; en la fase 6 considerar reducir FPS en reposo |
| Falsos positivos al hablar, comer o bostezar | Sostén 600 ms, refractario 1 s, un gesto debe soltarse antes de repetir, pausa por ojos cerrados; modo reposo mide la tasa |
| Cabeza movida o rostro parcial | Sin rostro reinicia el sostén; considerar rechazar cuadros con la cabeza muy girada |
| Android mata o restringe el servicio | FGS tipo camera con notificación; iniciar siempre con la app visible; probar ahorro de batería de fabricantes |
| Otra app usa la cámara (videollamada) | Se perderá la cámara; manejar `onError` y avisar. No probado |
| Privacidad | Todo en el teléfono; no se guardan imágenes ni se envían datos; el CSV solo guarda números |
| Overlay y permisos sensibles | `SYSTEM_ALERT_WINDOW` solo en el spike; la fase 6 debe decidir overlay vs. Accessibility |
| Dependencia 1.x de MediaPipe y CameraX 1.7 sin probar | Versiones fijadas (0.10.26.1 y 1.4.2); evaluar actualización aparte |
