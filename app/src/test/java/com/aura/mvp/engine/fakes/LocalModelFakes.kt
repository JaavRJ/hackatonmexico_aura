package com.aura.mvp.engine.fakes

import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.LocalModelSpec
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ParsedIntent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Fakes compartidos de la Fase 2 (contratos de engine/contracts/LocalModel.kt y GoalRoute.kt). */

/** Devuelve las respuestas en orden; la última se repite. Registra cada llamada. */
class FakeLocalLlm(
    private val replies: List<String> = listOf("{}"),
    private val failLoadOn: Set<LocalBackend> = emptySet()
) : LocalLlm {
    val prompts = mutableListOf<Pair<String, String>>()
    val loads = mutableListOf<LocalBackend>()
    var closed = 0
    var cancelled = 0
    override var isLoaded: Boolean = false
        private set

    override suspend fun load(modelPath: String, backend: LocalBackend): Long {
        loads += backend
        if (backend in failLoadOn) error("carga falsa fallida en $backend")
        isLoaded = true
        return 1L
    }

    override suspend fun generate(system: String, user: String): String {
        check(isLoaded) { "Modelo no cargado" }
        prompts += system to user
        return replies[minOf(prompts.size - 1, replies.lastIndex)]
    }

    override fun cancel() { cancelled++ }
    override fun close() { closed++; isLoaded = false }
}

class FakeIntentParser(var result: ParsedIntent? = null) : IntentParser {
    val calls = mutableListOf<String>()
    override suspend fun parseIntent(transcript: String): ParsedIntent? {
        calls += transcript
        return result
    }
}

class FakeLocalModelManager(
    initial: LocalModelStatus = LocalModelStatus.NotDownloaded,
    var llm: LocalLlm? = null,
    override val spec: LocalModelSpec = LocalModelSpec.GEMMA_4_E2B
) : LocalModelManager {
    private val _status = MutableStateFlow(initial)
    override val status: StateFlow<LocalModelStatus> = _status
    var ensureLoadedCalls = 0
    var releases = 0

    fun setStatus(value: LocalModelStatus) { _status.value = value }

    override fun startDownload(wifiOnly: Boolean) {
        _status.value = LocalModelStatus.Downloading(0, spec.sizeBytes)
    }
    override fun cancelDownload() { _status.value = LocalModelStatus.NotDownloaded }
    override fun deleteModel() { _status.value = LocalModelStatus.NotDownloaded }

    override suspend fun ensureLoaded(): Boolean {
        ensureLoadedCalls++
        return when (_status.value) {
            is LocalModelStatus.Ready -> true
            LocalModelStatus.Downloaded -> { _status.value = LocalModelStatus.Ready(LocalBackend.GPU); true }
            else -> false
        }
    }

    override fun loadedLlm(): LocalLlm? = llm.takeIf { _status.value is LocalModelStatus.Ready }
    override fun release() {
        releases++
        if (_status.value is LocalModelStatus.Ready) _status.value = LocalModelStatus.Downloaded
    }
}

class FakeNetworkMonitor(var online: Boolean = true) : NetworkMonitor {
    override fun isOnline(): Boolean = online
}
