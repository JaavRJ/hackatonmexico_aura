package com.aura.mvp.engine.local

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

/** Cálculo de SHA-256 en streaming (el modelo pesa 2.6 GB: nunca se lee entero en memoria). */
object ModelFileVerifier {
    fun hex(digest: MessageDigest): String = digest.digest().joinToString("") { "%02x".format(it) }

    /** Cancelable: comprueba la cancelación en cada bloque leído. */
    suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return hex(digest)
    }

    private const val BUFFER_SIZE = 256 * 1024
}
