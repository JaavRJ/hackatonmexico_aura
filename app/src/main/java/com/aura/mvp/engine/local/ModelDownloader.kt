package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.LocalModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface DownloadResult {
    data class Done(val file: File) : DownloadResult

    /** @param retryable true si volver a intentar más tarde puede funcionar (red, Wi-Fi, espacio). */
    data class Failed(val reason: String, val retryable: Boolean) : DownloadResult
}

/**
 * Descarga reanudable de un archivo grande. Lógica pura (sin Android) para probarla en la JVM.
 *
 * - Escribe en `dir/<fileName>.part` y solo renombra a `dir/<fileName>` tras verificar tamaño y SHA-256.
 * - Cada intento pide la URL ORIGINAL de [LocalModelSpec.url]: Hugging Face redirige a una CDN firmada
 *   que caduca, así que nunca se guarda (ni se registra) la URL de destino de la redirección.
 * - Al cancelar la corrutina se cierra la conexión y se conserva el `.part`.
 */
class ModelDownloader(
    private val client: OkHttpClient = defaultClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Espacio libre que debe sobrar además de lo que falta por bajar. */
    private val reserveBytes: Long = DEFAULT_RESERVE_BYTES,
    private val wifiCheckEveryBytes: Long = WIFI_CHECK_EVERY_BYTES,
    private val nanoTime: () -> Long = System::nanoTime
) {
    suspend fun download(
        spec: LocalModelSpec,
        dir: File,
        wifiAllowed: () -> Boolean = { true },
        freeBytes: (File) -> Long,
        onVerifying: () -> Unit = {},
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): DownloadResult = withContext(ioDispatcher) {
        try {
            run(spec, dir, wifiAllowed, freeBytes, onVerifying, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Si fue una cancelación, OkHttp lanza IOException("Canceled"): se trata como cancelación.
            currentCoroutineContext().ensureActive()
            Timber.w("ModelDownloader: error de red (%s)", e.javaClass.simpleName)
            DownloadResult.Failed("Se cortó la conexión. Puedes reintentar y continúa donde se quedó.", true)
        }
    }

    private suspend fun run(
        spec: LocalModelSpec,
        dir: File,
        wifiAllowed: () -> Boolean,
        freeBytes: (File) -> Long,
        onVerifying: () -> Unit,
        onProgress: (Long, Long) -> Unit
    ): DownloadResult {
        dir.mkdirs()
        val part = File(dir, spec.fileName + PART_SUFFIX)
        val target = File(dir, spec.fileName)
        var existing = if (part.exists()) part.length() else 0L
        if (existing > spec.sizeBytes) {
            part.delete()
            existing = 0L
        }

        if (!wifiAllowed()) return DownloadResult.Failed(MSG_WAITING_WIFI, true)

        val needed = (spec.sizeBytes - existing) + reserveBytes
        val free = freeBytes(dir)
        if (free < needed) {
            return DownloadResult.Failed(
                "No hay espacio suficiente: se necesitan ${needed.toMb()} MB libres y hay ${free.toMb()} MB.",
                true
            )
        }

        onProgress(existing, spec.sizeBytes)

        // `.part` ya completo (p. ej. la app se cerró antes de verificar): pasa directo a verificar.
        var knownDigest: MessageDigest? = null
        var restartedOn416 = false
        if (existing < spec.sizeBytes) {
            while (true) {
                val request = Request.Builder().url(spec.url)
                    .apply { if (existing > 0) header("Range", "bytes=$existing-") }
                    .build()
                val call = client.newCall(request)
                val job = currentCoroutineContext()[Job]
                val handle = job?.invokeOnCompletion { if (it != null) call.cancel() }
                try {
                    val outcome = call.execute().use { response ->
                        handleResponse(response, spec, part, existing, wifiAllowed, onProgress)
                    }
                    when (outcome) {
                        is Outcome.Streamed -> { knownDigest = outcome.digest; break }
                        Outcome.Retry416 -> {
                            if (restartedOn416) return DownloadResult.Failed("El servidor rechazó la reanudación.", true)
                            restartedOn416 = true
                            part.delete()
                            existing = 0L
                        }
                        Outcome.AlreadyComplete -> break
                        is Outcome.Stop -> return outcome.result
                    }
                } finally {
                    handle?.dispose()
                }
            }
        }

        return verifyAndPublish(spec, part, target, knownDigest, onVerifying)
    }

    private sealed interface Outcome {
        data class Streamed(val digest: MessageDigest?) : Outcome
        data object Retry416 : Outcome
        data object AlreadyComplete : Outcome
        data class Stop(val result: DownloadResult) : Outcome
    }

    private suspend fun handleResponse(
        response: Response,
        spec: LocalModelSpec,
        part: File,
        existing: Long,
        wifiAllowed: () -> Boolean,
        onProgress: (Long, Long) -> Unit
    ): Outcome {
        val append: Boolean
        when (response.code) {
            206 -> {
                // «bytes <inicio>-<fin>/<total>»: debe empezar donde pedimos y el total debe ser el esperado.
                val range = response.header("Content-Range")?.trim()?.removePrefix("bytes ")
                val start = range?.substringBefore('-')?.trim()?.toLongOrNull()
                val total = range?.substringAfter('/', "")?.trim()?.toLongOrNull()
                if (start != existing || total != spec.sizeBytes) {
                    return Outcome.Stop(DownloadResult.Failed("El servidor devolvió un tramo distinto al pedido.", true))
                }
                append = true
            }
            200 -> append = false // el servidor ignoró Range: se reinicia desde cero
            416 -> return if (existing == spec.sizeBytes) Outcome.AlreadyComplete else Outcome.Retry416
            else -> {
                val retryable = response.code >= 500 || response.code == 408 || response.code == 429
                return Outcome.Stop(DownloadResult.Failed("El servidor respondió con el código ${response.code}.", retryable))
            }
        }
        val body = response.body ?: return Outcome.Stop(DownloadResult.Failed("Respuesta vacía del servidor.", true))
        val startOffset = if (append) existing else 0L
        // Solo se puede calcular el hash en streaming si se empieza desde cero.
        val digest = if (startOffset == 0L) MessageDigest.getInstance("SHA-256") else null

        var downloaded = startOffset
        var sinceWifiCheck = 0L
        var lastPct = if (spec.sizeBytes > 0) (downloaded * 100 / spec.sizeBytes).toInt() else 0
        var lastEmit = nanoTime()
        val buffer = ByteArray(BUFFER_SIZE)
        var overflow = false
        FileOutputStream(part, append).use { out ->
            body.byteStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    val room = spec.sizeBytes - downloaded
                    val usable = if (read > room) room.toInt() else read
                    out.write(buffer, 0, usable)
                    digest?.update(buffer, 0, usable)
                    downloaded += usable
                    sinceWifiCheck += usable
                    if (usable < read) {
                        // El servidor mandó más bytes de los esperados: no es el archivo correcto.
                        overflow = true
                        break
                    }

                    val pct = if (spec.sizeBytes > 0) (downloaded * 100 / spec.sizeBytes).toInt() else 0
                    val now = nanoTime()
                    if (pct > lastPct || now - lastEmit >= TimeUnit.SECONDS.toNanos(1)) {
                        lastPct = pct
                        lastEmit = now
                        onProgress(downloaded, spec.sizeBytes)
                    }
                    if (sinceWifiCheck >= wifiCheckEveryBytes) {
                        sinceWifiCheck = 0
                        if (!wifiAllowed()) {
                            out.flush()
                            return Outcome.Stop(DownloadResult.Failed(MSG_WAITING_WIFI, true))
                        }
                    }
                }
            }
            out.flush()
            out.fd.sync()
        }
        if (overflow) {
            part.delete() // ya cerrado el archivo (en Windows no se puede borrar abierto)
            return Outcome.Stop(DownloadResult.Failed("El servidor envió más datos de los esperados.", false))
        }
        onProgress(downloaded, spec.sizeBytes)
        return Outcome.Streamed(digest)
    }

    private suspend fun verifyAndPublish(
        spec: LocalModelSpec, part: File, target: File, streamed: MessageDigest?, onVerifying: () -> Unit
    ): DownloadResult {
        if (part.length() < spec.sizeBytes) {
            // La conexión terminó limpia pero antes de tiempo: se conserva para reanudar.
            return DownloadResult.Failed("La descarga terminó incompleta. Puedes reintentar y continúa donde se quedó.", true)
        }
        if (part.length() > spec.sizeBytes) {
            part.delete()
            return DownloadResult.Failed("El archivo descargado no tiene el tamaño esperado.", false)
        }
        onVerifying()
        // Reanudado: el hash de los primeros bytes no se calculó, hay que releer el archivo completo.
        val actual = if (streamed != null) ModelFileVerifier.hex(streamed) else ModelFileVerifier.sha256(part)
        if (!actual.equals(spec.sha256, ignoreCase = true)) {
            part.delete()
            return DownloadResult.Failed("El archivo descargado está dañado (la verificación falló).", false)
        }
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return DownloadResult.Done(target)
    }

    private fun Long.toMb(): Long = this / (1024 * 1024)

    companion object {
        const val PART_SUFFIX = ".part"
        const val MSG_WAITING_WIFI = "Esperando Wi-Fi"
        const val DEFAULT_RESERVE_BYTES = 500L * 1024 * 1024
        private const val WIFI_CHECK_EVERY_BYTES = 8L * 1024 * 1024
        private const val BUFFER_SIZE = 64 * 1024

        /** Sin `callTimeout`: una descarga de 2.6 GB puede durar mucho; solo se corta si la red se queda muda. */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
