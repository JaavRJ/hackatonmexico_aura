# Fase 0 · Spike de Gemma 4 en el teléfono

Rama `spike/gemma` · módulo `:spike-gemma` (`com.aura.spike.gemma`) · Fecha de la investigación: 2026-11-18.

Objetivo: decidir con datos si Gemma 4 (E2B y, en gama alta, E4B) corre en el teléfono para las tareas locales de AURA
(sección 6 del plan). **Este documento tiene la investigación verificada y el procedimiento. Las mediciones en
teléfono real están pendientes**: no hubo dispositivo al escribirlo, y la tabla de resultados está vacía a propósito.

## 1. Hallazgos verificados (con fuente)

| Tema | Hallazgo | Fuente |
| --- | --- | --- |
| Variantes | Familia Gemma 4: **E2B** y **E4B** (móvil/borde) y 26B A4B y 31B (GPU de consumo/estación). LiteRT-LM soporta hoy solo E2B y E4B; las grandes "próximamente". | [LiteRT-LM · Gemma 4](https://developers.google.com/edge/litert-lm/models/gemma-4) |
| Tamaño de parámetros | E2B: 2.3 B efectivos (5.1 B con embeddings). E4B: 4.5 B efectivos (8 B con embeddings). Contexto 128 K. Entrada texto, imagen y audio; salida texto. | [gemma.ai · model card](https://gemma.ai/models/gemma-4/model-card/) (la URL oficial `ai.google.dev/gemma/docs/core/model_card_4` redirige ahí) |
| Formato Android | **`.litertlm`** (LiteRT-LM). Ver artefactos abajo. | [Hugging Face E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm), [E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| Artefacto E2B | `gemma-4-E2B-it.litertlm`, 2 588 147 712 bytes (≈ 2.58 GB). Repo `litert-community/gemma-4-E2B-it-litert-lm`. (Los archivos `-gpu`/`-web` son para Web; `_Qualcomm_QCS8275` es NPU de IoT; hay también variantes `Google_Tensor_G5/G6`, `intel_*`: **no** usar para Android genérico.) | API de Hugging Face del repo (lista de archivos y tamaños) |
| Artefacto E4B | `gemma-4-E4B-it.litertlm`, ≈ 3.65 GB (3 654 MB). Repo `litert-community/gemma-4-E4B-it-litert-lm`. | [Hugging Face E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| Cuantización | No la declara la documentación oficial. Dato indirecto: el E4B en `.litertlm` pesa ≈ 3.66 GB con un decodificador de 2.24 GB y 0.67 GB de embeddings, lo que no es compatible con pesos de 16 bits para 4.5 B parámetros efectivos (sería > 8 GB), es decir, está cuantizado. El esquema exacto (p. ej. int4/int8) **no está confirmado**. | [Hugging Face E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| Runtime y dependencia | LiteRT-LM para Android: `com.google.ai.edge.litertlm:litertlm-android`. Publicado en **Google Maven**; última versión **0.19.1** (índice `maven-metadata.xml`, actualizado 2026-11-05). minSdk del AAR: 24. Dependencias transitivas: gson 2.14.0, kotlin-reflect 2.4.0, kotlinx-coroutines-android 1.11.0. Licencia del artefacto: Apache-2.0. La guía oficial usa `latest.release`; aquí se fija **0.19.1**. | [Guía Android](https://developers.google.com/edge/litert-lm/android), [Maven](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litertlm/litertlm-android/maven-metadata.xml) |
| API Kotlin | `Engine(EngineConfig(modelPath, backend, cacheDir...))` → `engine.initialize()` (puede tardar ~10 s, fuera del hilo principal) → `createConversation(ConversationConfig(systemInstruction, samplerConfig, tools...))` → `sendMessage` / `sendMessageAsync` (Flow). Marcada "Stable" para Kotlin. | [Guía Android](https://developers.google.com/edge/litert-lm/android), [README](https://github.com/google-ai-edge/LiteRT-LM) |
| GPU | `Backend.GPU()`; el manifiesto debe declarar `<uses-native-library android:name="libvndksupport.so" android:required="false"/>` y `libOpenCL.so` (ya incluido en el spike). | [Guía Android](https://developers.google.com/edge/litert-lm/android) |
| NPU | `Backend.NPU(nativeLibraryDir = ...)` existe en la API. Para Gemma 4 E2B la única NPU documentada es **Qualcomm QCS8275 (IoT)** con un archivo propio; no hay documentación de NPU para teléfonos. | [HF E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| Rendimiento de referencia (Samsung S26 Ultra, contexto 2048) | **E2B** CPU: prefill 557 tok/s, decodificación 47 tok/s, TTFT 1.8 s, memoria CPU 1 733 MB. **E2B** GPU: 3 808 / 52 tok/s, TTFT 0.3 s, 676 MB. **E4B** CPU: 195 / 18 tok/s, TTFT 5.3 s, 3 283 MB. **E4B** GPU: 1 293 / 22 tok/s, TTFT 0.8 s, 710 MB. Son cifras de Google en un teléfono de gama muy alta: no extrapolan a gama media. | [LiteRT-LM · Gemma 4](https://developers.google.com/edge/litert-lm/models/gemma-4) |
| Decodificación especulativa (MTP) | Hasta 2.2× en GPU móvil; en CPU hasta 1.5×. Los archivos descargados antes del 2026-05-05 hay que bajarlos de nuevo para usarla. | [LiteRT-LM · Gemma 4](https://developers.google.com/edge/litert-lm/models/gemma-4) |
| Function calling | La API de Kotlin soporta herramientas: `ToolSet` con `@Tool`/`@ToolParam` o `OpenApiTool`, con llamada automática o manual (`automaticToolCalling = false`, `Message.toolCalls`, `Message.tool(...)`). La model card dice que Gemma 4 tiene "soporte nativo de uso estructurado de herramientas". | [Guía Android](https://developers.google.com/edge/litert-lm/android), [gemma.ai](https://gemma.ai/models/gemma-4/model-card/) |
| Salida JSON restringida | El README de LiteRT-LM (notas v0.19.0) menciona "Accelerated Logit Masking" para decodificación restringida en GPU. Inspeccionando el AAR 0.19.1 existe `ResponseFormat.json(schema)` / `ResponseFormat.regex(...)` y `ConversationConfig.enableResponseFormat`, **pero la guía oficial no los documenta**. | [README](https://github.com/google-ai-edge/LiteRT-LM), inspección del AAR 0.19.1 |
| Licencia | **Apache-2.0** (etiqueta `license:apache-2.0` en los repos de Hugging Face; la model card también). | [HF E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| Descarga con términos | Los repos `litert-community/gemma-4-E2B-it-litert-lm` y `...E4B...` **no están restringidos** (`gated: false` en la API de HF; el E4B lo dice en su tarjeta): no se pide aceptar términos ni token para descargar. | API de Hugging Face; [HF E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |
| Recomendación de Google para producción | En Android con AICore, Gemma 4 se ofrece también como Gemini Nano a través de Android AI Core; la tarjeta lo marca como camino recomendado para producción. | [HF E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |

## 2. Lo que NO se pudo confirmar

| Pendiente | Estado |
| --- | --- |
| RAM mínima del teléfono y versión mínima de Android recomendadas para Gemma 4 | Google **no publica** un mínimo. Solo hay: minSdk 24 del AAR, memoria máxima medida (676–1 733 MB E2B; 710–3 283 MB E4B) en un S26 Ultra, y el dato de que el peso en memoria "puede ser tan bajo como 0.8 GB" con embeddings mapeados. Los umbrales del plan (≥ 8 GB para E4B) son hipótesis a validar con el spike. |
| Cuantización exacta de los `.litertlm` | No documentada (ver arriba). |
| Salida JSON restringida en Android | API presente en 0.19.1 pero sin documentación ni prueba en dispositivo. El spike **no** la usa: mide el JSON "espontáneo" guiado solo por el prompt. Probarla es el siguiente paso si la validez < 90 %. |
| Función de `tools` con Gemma 4 E2B en la práctica | Documentada para la API; no medida aquí. El spike usa JSON en el prompt, no `tools`, para medir primero el caso más simple. |
| GPU/NPU en teléfonos que no sean S26 Ultra | Sin datos. El spike lo mide (selector CPU/GPU). NPU de teléfono (Snapdragon/Tensor): no hay ruta documentada para E2B/E4B. |
| MediaPipe LLM Inference (`tasks-genai`) como alternativa | No se comprobó que soporte Gemma 4 en Android; el único archivo `.task` visible es `gemma-4-E2B-it-web.task`, para Web. No hace falta: existe artefacto Android oficial de LiteRT-LM. |
| Cifras reales en teléfonos de gama media/baja | Pendiente de la tabla de la sección 5. |
| La URL `gemma.ai` de la model card | `ai.google.dev/gemma/docs/core/model_card_4` redirige a `gemma.ai/models/gemma-4/model-card/`; no se pudo verificar de forma independiente que ese dominio sea de Google. Los parámetros y el contexto se citan con esa reserva. |

## 3. Decisión de implementación del spike

- Se usa **LiteRT-LM `litertlm-android:0.19.1`** (sí hay artefacto Android, no hace falta MediaPipe).
- **Problema de versión de Kotlin:** esa librería y sus dependencias (`kotlin-stdlib`/`kotlin-reflect` 2.4.0, coroutines 1.11.0)
  traen metadatos de Kotlin 2.4, y el proyecto usa Kotlin 2.0.21. El módulo `:spike-gemma` compila añadiendo
  `-Xskip-metadata-version-check` en **su** `build.gradle.kts` (sin tocar versiones globales). Compila, empaqueta
  (`liblitertlm_jni.so` para arm64-v8a y x86_64) y pasa las pruebas, pero **no se ejecutó en un dispositivo**, así que es un riesgo hasta correrlo.
- **Para integrarlo en `:app` (Fase 2):** lo más sano es subir Kotlin (y por tanto el plugin de Compose y quizá KSP/AGP) a ≥ 2.2–2.4 en una
  tarea separada, o mantener `-Xskip-metadata-version-check` en `:app`. Además, las clases del AAR vienen en **bytecode Java 21**
  (class file 65): AGP 8.2.2 / D8 lo dexó sin errores, pero `lintDebug` avisa de que su lector no las procesa ("Unsupported class file major version 65").
- El APK de depuración pesa unas decenas de MB por las libs nativas del runtime (≈ 22 MB solo `arm64-v8a`). No incluye el modelo.
- Backend por defecto: GPU, con CPU de respaldo manual (selector en pantalla). `maxNumTokens = 4096` para que quepa el prompt de ~50 nodos.
- Métricas: el tiempo al primer token se mide en el primer fragmento del `Flow`; **tokens/s es una estimación** (4 caracteres ≈ 1 token entre el primer
  fragmento y el final), porque el runtime solo da tokens exactos activando `BenchmarkInfo`, que no se usó para no depender de banderas experimentales.
  La columna se llama `tokens_por_s_est`.

## 4. Cómo correr el spike en un teléfono

Requisitos: teléfono Android 9+ (API 28) con depuración USB, `adb`, ~4 GB libres (E2B) o ~5 GB (E4B). Sin cuentas ni tokens.

1. **Obtener el modelo** (no está en el repo ni en el APK). Los repos no están restringidos, no hace falta token:
   - E2B (≈ 2.6 GB): <https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm>
   - E4B (≈ 3.7 GB): <https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm>
   - O con la CLI: `hf download litert-community/gemma-4-E2B-it-litert-lm gemma-4-E2B-it.litertlm --local-dir modelos`

   Descarga siempre el archivo **sin sufijo** (`gemma-4-E2B-it.litertlm`), no `-gpu`, `-web` ni los de Qualcomm/Tensor/Intel.
2. **Compilar e instalar** (desde la raíz del repo, con `ANDROID_HOME` definido y sin tocar `local.properties`):
   ```bash
   ./gradlew :spike-gemma:installDebug
   ```
   Abre la app una vez ("AURA Spike Gemma") para que Android cree su carpeta de archivos.
3. **Copiar el modelo** a la ruta que muestra la app:
   ```bash
   adb shell mkdir -p /sdcard/Android/data/com.aura.spike.gemma/files
   adb push modelos/gemma-4-E2B-it.litertlm /sdcard/Android/data/com.aura.spike.gemma/files/
   ```
   Si el `push` falla por permisos en esa carpeta (Android 13+ en algunos fabricantes), copia primero a `/data/local/tmp/` y de ahí con
   `adb shell cp /data/local/tmp/gemma-4-E2B-it.litertlm /sdcard/Android/data/com.aura.spike.gemma/files/`.
4. **Correr:** abre la app, pulsa la variante (E2B/E4B), vuelve a abrirla si "Existe" dice NO, elige backend (GPU primero; repite luego con CPU),
   **Cargar modelo** (anota el tiempo) y **Correr todos** (3 benchmarks × N=5; `clasificar_intencion` son 3 frases × 5 = 15 ejecuciones).
   Cierra otras apps pesadas y deja el teléfono cargando y sin modo ahorro de batería para no medir throttling.
5. **Recoger resultados:**
   ```bash
   adb pull /sdcard/Android/data/com.aura.spike.gemma/files/resultados_gemma.csv .
   adb logcat -d -s AuraSpikeGemma > logcat_gemma.txt
   ```
   El CSV se reescribe al terminar cada corrida con **todas** las filas acumuladas; "Limpiar" las borra. Cambia de backend o variante entre corridas y renombra el CSV antes.
6. **Registrar** el resumen en la tabla de la sección 5 (p50/p90 de latencia, validez, PSS, tiempo de carga) y adjunta el CSV a `docs/spikes/`.

**Diferencias con el plan:** el validador es más estricto que la sección 3 del plan: cualquier opción inválida invalida toda la respuesta (el plan solo descarta esa opción), exige `nodo` en cada opción y en cada dato, y rechaza nodos repetidos. Sirve para medir la calidad del modelo; en producción se podrá filtrar opción por opción. Además, `pss_mb` es una muestra tomada al terminar cada ejecución, no el pico de memoria.

Qué mide cada fila del CSV: `carga_ms`, `primer_token_ms`, `latencia_total_ms`, `tokens_por_s_est`, `pss_mb` (PSS total del proceso, incluye memoria nativa del modelo),
`json_valido` según el contrato (ver abajo) y `detalle_validacion` (por ejemplo `correcto=true`, `sensibles_sin_marcar=1`, o el motivo del fallo).

Contratos (en `spike-gemma/.../core/Contratos.kt`, con pruebas JUnit):
- `clasificar_intencion`: `{"intencion": abrir_app|enviar_mensaje|buscar|otro, "app": texto|null, "parametros": {…}}`. Se anota además si la intención/app es la esperada.
- `respuestas_sugeridas`: `{"respuestas": [exactamente 3 textos, no vacíos, distintos, ≤ 100 caracteres]}`.
- `simplificar_pantalla`: contrato `present_simple_screen` de la sección 3 del plan: `titulo`, `datos[{etiqueta,valor,nodo?}]`, `opciones` (3–5, cada una con `texto`, `objetivo`, `nodo`, `sensible` booleano), `pregunta_guiada`. Se rechaza todo `nodo` que no exista, no sea clicable, esté deshabilitado o se repita entre opciones, y todo `valor` que no sea el texto completo (o un token separado por espacios) del nodo que cita en `datos[].nodo` (obligatorio; una subcadena como "4" en "$4,820.50" no vale). El fixture (`src/main/resources/fixtures/banco_pantalla.json`, 54 nodos, app bancaria ficticia) tiene el formato de `ScreenState` y se muestra al modelo con el mismo formato de texto compacto de `LLMGateway`.

## 5. Resultados (a completar con teléfono real)

| Teléfono (modelo, RAM, Android) | Variante | Backend | Carga (ms) | PSS máx (MB) | intención p50/p90 (ms) | intención válidos | respuestas p50/p90 (ms) | respuestas válidos | pantalla p50/p90 (ms) | pantalla válidos | 1er token p50 (ms) | tok/s est. | Notas |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| POCO X5 Pro 5G (8 GB, Android 14, Snapdragon 778G) | E2B (archivo de AI Edge Gallery) | GPU | 14 116 | 1 746 | 4 028 / 5 851 | 15/15 JSON; intención correcta 10/15 (falla «mándale a Laura…») | 6 063 / 7 824 | 5/5 | 39 534 / 44 792 | 0/5 (opción con `nodo` no clicable n23) | 1 023 (cortas) · 6 897 (pantalla) | 7–10 | 18 nov 2026; CPU no corrido; emisiones del Flow son deltas (confirmado en logcat). CSV: `resultados_gemma.csv` |
|  |  |  |  |  |  |  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |  |  |  |  |  |  |

Umbrales propuestos para decidir (a ajustar con el usuario): JSON válido ≥ 90 % en los tres benchmarks; `clasificar_intencion` p90 < 2 s;
`respuestas_sugeridas` p90 < 4 s; `simplificar_pantalla` p90 < 8 s en GPU; PSS < 2.5 GB en E2B; carga < 15 s.

## 6. Recomendación provisional (antes de medir)

Basada solo en los datos de Google (S26 Ultra) y en el diseño del plan; **cambia si el spike dice otra cosa**.

- **E2B por defecto** en todos los teléfonos: 2.58 GB de descarga, TTFT 0.3 s con GPU en gama alta, y memoria de 0.7–1.7 GB. Es suficiente para tareas acotadas.
- **E4B opcional** solo en gama alta (≥ 8 GB de RAM, hipótesis): 3.65 GB y decodificación de 18–22 tok/s, menos de la mitad que E2B. Úsalo solo si en el spike mejora de forma clara la validez de `simplificar_pantalla` (es la tarea que más razonamiento pide).
- **Local (Gemma):** `clasificar_intencion` (salida muy corta), `respuestas_sugeridas` (texto corto y privado, caso ideal del plan, sección 5) y como primer intento de `simplificar_pantalla` en pantallas ≤ 60 nodos, siempre con validación de nodos y valores contra el árbol real, y un reintento antes de subir a la nube.
- **Nube (Gemini/Groq):** navegación multi-paso en apps desconocidas, pantallas grandes, y todo cuando el JSON local falle dos veces, no haya modelo descargado o el teléfono no alcance los umbrales.
- **Aún sin decidir:** si conviene usar `ResponseFormat` (salida restringida) o `tools` del runtime para subir la validez; y si, para producción, vale más la ruta AICore/Gemini Nano que descargar 2.6 GB por usuario. Ambas son preguntas para Fase 2 con datos de este spike.
- Prerrequisito para Fase 2: resolver cómo `:app` consumirá una librería con metadatos de Kotlin 2.4 (sección 3).
