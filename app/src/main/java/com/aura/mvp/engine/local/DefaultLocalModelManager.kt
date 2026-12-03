package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.LocalModelSpec
import com.aura.mvp.engine.contracts.LocalModelStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/** Resultado de verificar el archivo: se guarda para no recalcular 2.6 GB en cada arranque. */
data class VerifiedRecord(val sizeBytes: Long, val lastModified: Long, val sha256: String)

interface VerificationStore {
    fun read(): VerifiedRecord?
    fun write(record: VerifiedRecord)
    fun clear()
}

/** Cómo se pone en marcha el servicio en primer plano que mantiene viva la descarga. */
fun interface DownloadServiceLauncher {
    fun launch()
}

/**
 * Dueño único del archivo del modelo y del runtime.
 *
 * Decisiones:
 * - [ensureLoaded] espera a la verificación inicial del arranque, pero devuelve false durante la
 *   verificación final de una descarga (estado `Verifying` con descarga en curso).
 * - Con un archivo del tamaño correcto al arrancar (p. ej. copiado con `adb push`) el estado es
 *   [LocalModelStatus.Verifying] hasta confirmar el SHA-256 (o el registro guardado). [ensureLoaded] espera
 *   a esa verificación y [startDownload] no hace nada mientras dura.
 * - Un `.part` presente al arrancar deja el estado en `NotDownloaded`; el progreso reaparece al pulsar
 *   «Descargar» (continúa desde ese punto).
 * - La descarga corre en [scope] (no en el servicio): el servicio en primer plano solo mantiene viva la
 *   app y muestra la notificación observando [status].
 * - [release] y [deleteModel] son asíncronos (se llaman desde el hilo principal): corren en [scope] y se
 *   serializan con las cargas mediante [loadMutex]. Un `release` durante `Loading` espera a que termine
 *   la carga y luego cierra.
 * - Cada descarga lleva un token; un job viejo (cancelado, borrado) nunca escribe estado.
 */
class DefaultLocalModelManager(
    override val spec: LocalModelSpec,
    private val dir: File,
    private val llmFactory: () -> LocalLlm,
    private val downloader: ModelDownloader,
    private val store: VerificationStore,
    /** Calcula el SHA-256 (hex) de un archivo; inyectable para contar llamadas en las pruebas. */
    private val sha256: suspend (File) -> String,
    /** true si la conexión actual es sin tarifa por datos. */
    private val isUnmetered: () -> Boolean,
    private val freeBytes: (File) -> Long,
    private val serviceLauncher: DownloadServiceLauncher,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LocalModelManager {

    private val _status = MutableStateFlow<LocalModelStatus>(LocalModelStatus.NotDownloaded)
    override val status: StateFlow<LocalModelStatus> = _status.asStateFlow()

    private val modelFile get() = File(dir, spec.fileName)
    private val partFile get() = File(dir, spec.fileName + ModelDownloader.PART_SUFFIX)

    private val loadMutex = Mutex()
    private val lock = Any()
    @Volatile private var llm: LocalLlm? = null
    private var downloadJob: Job? = null
    private var currentToken: Any? = null
    private val verifyJob: Job?

    init {
        dir.mkdirs()
        verifyJob = if (modelFile.isFile && modelFile.length() == spec.sizeBytes) {
            _status.value = LocalModelStatus.Verifying
            scope.launch { verifyExistingFile() }
        } else {
            null
        }
    }

    private suspend fun verifyExistingFile() {
        val file = modelFile
        try {
            val ok = withContext(ioDispatcher) {
                val record = store.read()
                val modified = file.lastModified()
                if (record != null && record.sizeBytes == file.length() && record.lastModified == modified &&
                    record.sha256.equals(spec.sha256, ignoreCase = true)
                ) {
                    true
                } else {
                    val good = sha256(file).equals(spec.sha256, ignoreCase = true)
                    if (good) store.write(VerifiedRecord(file.length(), modified, spec.sha256))
                    good
                }
            }
            if (ok) {
                _status.value = LocalModelStatus.Downloaded
            } else {
                Timber.w("LocalModelManager: el archivo del modelo no coincide con el SHA-256 esperado; se borra")
                file.delete()
                store.clear()
                _status.value = LocalModelStatus.Failed("El archivo del modelo está dañado. Vuelve a descargarlo.", false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "LocalModelManager: no se pudo comprobar el archivo")
            _status.value = LocalModelStatus.Failed("No se pudo comprobar el archivo", true)
        }
    }

    override fun startDownload(wifiOnly: Boolean) {
        synchronized(lock) {
            when (_status.value) {
                is LocalModelStatus.Downloading, LocalModelStatus.Verifying, LocalModelStatus.Downloaded,
                LocalModelStatus.Loading, is LocalModelStatus.Ready -> return
                else -> Unit
            }
            val initial = if (partFile.exists()) partFile.length() else 0L
            _status.value = LocalModelStatus.Downloading(initial, spec.sizeBytes)
            val token = Any()
            val previous = downloadJob
            currentToken = token
            downloadJob = scope.launch(start = CoroutineStart.LAZY) {
                previous?.join() // el job anterior (cancelado) termina de soltar el .part
                runDownload(wifiOnly, token)
            }.also { it.start() }
        }
        try {
            serviceLauncher.launch()
        } catch (e: Exception) {
            // Sin servicio en primer plano la descarga sigue mientras el proceso viva.
            Timber.w(e, "LocalModelManager: no se pudo iniciar el servicio de descarga")
        }
    }

    /** Escribe el estado solo si la descarga con [token] sigue siendo la vigente. */
    private fun setIfCurrent(token: Any, transform: (LocalModelStatus) -> LocalModelStatus) {
        synchronized(lock) {
            if (currentToken === token) _status.update(transform)
        }
    }

    private suspend fun runDownload(wifiOnly: Boolean, token: Any) {
        try {
            doDownload(wifiOnly, token)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // El scope no tiene handler: ninguna excepción debe escapar.
            Timber.e(t, "LocalModelManager: error inesperado en la descarga")
            setIfCurrent(token) { LocalModelStatus.Failed("La descarga falló. Puedes reintentar.", true) }
        } finally {
            synchronized(lock) { if (currentToken === token) currentToken = null }
        }
    }

    private suspend fun doDownload(wifiOnly: Boolean, token: Any) {
        val result = downloader.download(
            spec = spec,
            dir = dir,
            wifiAllowed = { !wifiOnly || isUnmetered() },
            freeBytes = freeBytes,
            onVerifying = { setIfCurrent(token) { LocalModelStatus.Verifying } },
            onProgress = { done, total ->
                setIfCurrent(token) { if (it is LocalModelStatus.Downloading) LocalModelStatus.Downloading(done, total) else it }
            }
        )
        when (result) {
            is DownloadResult.Done -> {
                val file = result.file
                synchronized(lock) {
                    if (currentToken === token) {
                        store.write(VerifiedRecord(file.length(), file.lastModified(), spec.sha256))
                        _status.value = LocalModelStatus.Downloaded
                    }
                }
            }
            is DownloadResult.Failed -> setIfCurrent(token) { LocalModelStatus.Failed(result.reason, result.retryable) }
        }
    }

    override fun cancelDownload() {
        synchronized(lock) {
            val current = _status.value
            if (current !is LocalModelStatus.Downloading && current != LocalModelStatus.Verifying) return
            if (currentToken == null) return
            val job = downloadJob ?: return
            currentToken = null
            job.cancel()
            _status.value = LocalModelStatus.NotDownloaded // el .part se conserva para continuar luego
        }
    }

    override fun deleteModel() {
        val download: Job?
        synchronized(lock) {
            download = downloadJob
            currentToken = null
            download?.cancel()
            verifyJob?.cancel()
            // Estado inmediato para la interfaz; la limpieza real sigue en segundo plano.
            if (_status.value is LocalModelStatus.Downloading || _status.value == LocalModelStatus.Verifying) {
                _status.value = LocalModelStatus.NotDownloaded
            }
        }
        scope.launch(ioDispatcher) {
            download?.join()
            verifyJob?.cancelAndJoin()
            loadMutex.withLock {
                closeLlm()
                synchronized(lock) {
                    // Si el usuario ya empezó otra descarga mientras tanto, no se le pisa.
                    if (currentToken == null) {
                        modelFile.delete()
                        partFile.delete()
                        store.clear()
                        _status.value = LocalModelStatus.NotDownloaded
                    }
                }
            }
        }
    }

    override suspend fun ensureLoaded(): Boolean {
        verifyJob?.join()
        return loadMutex.withLock {
            val current = _status.value
            if (current is LocalModelStatus.Ready) return@withLock true
            if (current != LocalModelStatus.Downloaded) return@withLock false

            _status.value = LocalModelStatus.Loading
            val path = modelFile.absolutePath
            var backend: LocalBackend? = null
            var failure: Throwable? = null
            for (candidate in listOf(LocalBackend.GPU, LocalBackend.CPU)) {
                val candidateLlm = llmFactory()
                try {
                    val ms = candidateLlm.load(path, candidate)
                    llm = candidateLlm
                    backend = candidate
                    Timber.i("LocalModelManager: modelo cargado en %s (%d ms)", candidate, ms)
                    break
                } catch (e: CancellationException) {
                    closeQuietly(candidateLlm)
                    _status.value = LocalModelStatus.Downloaded
                    throw e
                } catch (t: Throwable) {
                    // También OutOfMemoryError / UnsatisfiedLinkError: no pueden dejar `Loading` para siempre.
                    failure = t
                    Timber.w(t, "LocalModelManager: falló la carga en %s", candidate)
                    closeQuietly(candidateLlm)
                }
            }
            if (backend == null) {
                Timber.e(failure, "LocalModelManager: el modelo no carga ni en CPU")
                _status.value = LocalModelStatus.Failed("Este teléfono no puede usar el ayudante sin internet.", false)
                return@withLock false
            }
            _status.value = LocalModelStatus.Ready(backend)
            true
        }
    }

    override fun loadedLlm(): LocalLlm? = llm.takeIf { _status.value is LocalModelStatus.Ready }

    override fun release() {
        scope.launch(ioDispatcher) {
            loadMutex.withLock {
                if (_status.value is LocalModelStatus.Ready) {
                    _status.value = LocalModelStatus.Downloaded
                    closeLlm()
                }
            }
        }
    }

    private suspend fun closeLlm() {
        val current = llm
        llm = null
        if (current != null) closeQuietly(current)
    }

    private suspend fun closeQuietly(target: LocalLlm) {
        withContext(ioDispatcher + NonCancellable) {
            runCatching { target.close() }.onFailure { Timber.w(it, "LocalModelManager: error al cerrar el runtime") }
        }
    }
}
