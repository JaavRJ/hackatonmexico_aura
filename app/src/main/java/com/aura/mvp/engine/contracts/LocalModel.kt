package com.aura.mvp.engine.contracts

import kotlinx.coroutines.flow.StateFlow

// ── Fase 2: modelo local (Gemma 4 E2B con LiteRT-LM) ─────────────────────────────────────────
// Contratos del orquestador. Las implementaciones viven en engine/local/ (Ola A de la Fase 2).

/** Archivo del modelo que AURA descarga. Fijado a un commit para que el hash no cambie. */
data class LocalModelSpec(
    val id: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String
) {
    companion object {
        /** Medido en la Fase 0 (`docs/spikes/FASE0_GEMMA.md`). Hash = `lfs.oid` de la API de Hugging Face. */
        val GEMMA_4_E2B = LocalModelSpec(
            id = "gemma-4-e2b",
            fileName = "gemma-4-E2B-it.litertlm",
            url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
                "2e12bfd869b2962984f97a1f2a26807316d534cc/gemma-4-E2B-it.litertlm",
            sizeBytes = 2_588_147_712L,
            sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
        )
    }
}

enum class LocalBackend { GPU, CPU }

/**
 * Runtime local mínimo (puerto de `LiteRtLlm` del spike). Una generación a la vez.
 * Todas las funciones suspendidas corren fuera del hilo principal y propagan CancellationException.
 */
interface LocalLlm {
    /** Carga el modelo; devuelve los ms que tardó. Lanza si falla (el gestor reintenta en CPU). */
    suspend fun load(modelPath: String, backend: LocalBackend): Long

    val isLoaded: Boolean

    /** Conversación nueva por llamada; devuelve el texto completo. Lanza si no está cargado. */
    suspend fun generate(system: String, user: String): String

    /** Aborta la generación en curso, si la hay. Seguro desde cualquier hilo. */
    fun cancel()

    /** Libera memoria (~1.7 GB). Espera a que termine una generación en curso. */
    fun close()
}

/** Lo que la persona quiere hacer, según el modelo local. Catálogo de la Fase 0. */
enum class IntentKind { OPEN_APP, SEND_MESSAGE, SEARCH, OTHER }

/**
 * @param app nombre de la app tal como lo dijo el modelo («WhatsApp»), o null.
 * @param params para SEND_MESSAGE: "contacto", "mensaje"; para SEARCH: "consulta"; vacío en los demás.
 */
data class ParsedIntent(
    val kind: IntentKind,
    val app: String? = null,
    val params: Map<String, String> = emptyMap()
)

interface IntentParser {
    /**
     * @return la intención, o null si el modelo no está listo o la salida fue inválida
     *   después de UN reintento. Nunca lanza salvo CancellationException.
     */
    suspend fun parseIntent(transcript: String): ParsedIntent?
}

/** Estado del modelo local, para la pantalla de configuración y la política. */
sealed interface LocalModelStatus {
    data object NotDownloaded : LocalModelStatus
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : LocalModelStatus
    /** Comprobando que el archivo esté completo (SHA-256); puede tardar unos segundos. */
    data object Verifying : LocalModelStatus
    /** En disco y verificado (tamaño + SHA-256), sin cargar en memoria. */
    data object Downloaded : LocalModelStatus
    data object Loading : LocalModelStatus
    data class Ready(val backend: LocalBackend) : LocalModelStatus
    /**
     * @param retryable true para red caída, sin Wi-Fi o falta de espacio; false para hash
     *   inválido (el archivo se borra) o un teléfono donde el runtime no carga ni en CPU.
     */
    data class Failed(val reason: String, val retryable: Boolean) : LocalModelStatus
}

/**
 * Dueño único del archivo y del runtime. Instancia compartida en AuraContainer.
 * Reglas: descarga reanudable; el archivo se usa solo si el tamaño y el SHA-256 coinciden;
 * carga en GPU y cae a CPU si falla; [release] al cerrar el overlay y en onTrimMemory.
 */
interface LocalModelManager {
    val spec: LocalModelSpec
    val status: StateFlow<LocalModelStatus>

    /** Encola la descarga (servicio en primer plano con notificación de progreso). Idempotente. */
    fun startDownload(wifiOnly: Boolean)

    fun cancelDownload()

    /** Borra el archivo y libera el runtime. Vuelve a NotDownloaded. */
    fun deleteModel()

    /** Carga si hace falta. false si no está descargado o falló la carga. Seguro de llamar en paralelo. */
    suspend fun ensureLoaded(): Boolean

    /** El runtime cargado, o null. Quien lo use debe tolerar que se libere entre llamadas. */
    fun loadedLlm(): LocalLlm?

    fun release()
}
