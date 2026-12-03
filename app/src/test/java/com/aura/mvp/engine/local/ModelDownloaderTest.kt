package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.LocalModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest

class ModelDownloaderTest {
    @TempDir lateinit var dir: File
    private lateinit var server: MockWebServer

    private val data = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val plenty: (File) -> Long = { Long.MAX_VALUE / 2 }

    @BeforeEach fun setUp() { server = MockWebServer().apply { start() } }
    @AfterEach fun tearDown() { server.shutdown() }

    private fun spec(sha256: String = sha) = LocalModelSpec(
        id = "test", fileName = "m.bin", url = server.url("/m.bin").toString(),
        sizeBytes = data.size.toLong(), sha256 = sha256
    )

    private fun downloader() = ModelDownloader(reserveBytes = 1000L, wifiCheckEveryBytes = 50_000L)
    private fun body(bytes: ByteArray) = Buffer().write(bytes)
    private val part get() = File(dir, "m.bin.part")
    private val target get() = File(dir, "m.bin")

    @Test fun `descarga completa renombra el archivo y reporta progreso`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = downloader().download(spec(), dir, freeBytes = plenty) { d, t -> progress += d to t }

        assertTrue(result is DownloadResult.Done)
        assertArrayEquals(data, target.readBytes())
        assertFalse(part.exists())
        assertEquals(data.size.toLong() to data.size.toLong(), progress.last())
        assertTrue(progress.size < 120, "el progreso debe estar limitado, fueron ${progress.size}")
        assertEquals(null, server.takeRequest().getHeader("Range"))
    }

    @Test fun `reanuda con Range y respuesta 206`() = runBlocking {
        val n = 80_000
        part.writeBytes(data.copyOfRange(0, n))
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes $n-${data.size - 1}/${data.size}")
                .setBody(body(data.copyOfRange(n, data.size)))
        )
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertTrue(result is DownloadResult.Done)
        assertEquals("bytes=$n-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(data, target.readBytes())
    }

    @Test fun `servidor que ignora Range con 200 reinicia desde cero`() = runBlocking {
        part.writeBytes(ByteArray(80_000) { 7 })
        server.enqueue(MockResponse().setResponseCode(200).setBody(body(data)))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertTrue(result is DownloadResult.Done)
        assertTrue(server.takeRequest().getHeader("Range")!!.startsWith("bytes=80000"))
        assertArrayEquals(data, target.readBytes())
    }

    @Test fun `416 con part de otro tamano reinicia y completa`() = runBlocking {
        part.writeBytes(ByteArray(10) { 1 })
        server.enqueue(MockResponse().setResponseCode(416))
        server.enqueue(MockResponse().setBody(body(data)))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertTrue(result is DownloadResult.Done)
        server.takeRequest()
        assertEquals(null, server.takeRequest().getHeader("Range"))
    }

    @Test fun `part completo se verifica sin pedir nada`() = runBlocking {
        part.writeBytes(data)
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertTrue(result is DownloadResult.Done)
        assertEquals(0, server.requestCount)
        assertArrayEquals(data, target.readBytes())
    }

    @Test fun `hash incorrecto borra el part y no es reintentable`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        val result = downloader().download(spec(sha256 = "0".repeat(64)), dir, freeBytes = plenty) { _, _ -> }

        assertEquals(false, (result as DownloadResult.Failed).retryable)
        assertFalse(part.exists())
        assertFalse(target.exists())
    }

    @Test fun `hash incorrecto tras reanudar tambien se detecta`() = runBlocking {
        val n = 50_000
        part.writeBytes(ByteArray(n) { 9 }) // bytes previos corruptos
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes $n-${data.size - 1}/${data.size}")
                .setBody(body(data.copyOfRange(n, data.size)))
        )
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertEquals(false, (result as DownloadResult.Failed).retryable)
        assertFalse(part.exists())
    }

    @Test fun `sin espacio falla reintentable sin hacer peticion`() = runBlocking {
        val result = downloader().download(spec(), dir, freeBytes = { 100L }) { _, _ -> }

        val failed = result as DownloadResult.Failed
        assertTrue(failed.retryable)
        assertTrue(failed.reason.contains("espacio"))
        assertEquals(0, server.requestCount)
    }

    @Test fun `el espacio exigido descuenta lo ya descargado`() = runBlocking {
        part.writeBytes(data.copyOfRange(0, 150_000))
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 150000-${data.size - 1}/${data.size}")
                .setBody(body(data.copyOfRange(150_000, data.size)))
        )
        // Faltan 50 000 + reserva 1 000.
        val result = downloader().download(spec(), dir, freeBytes = { 51_000L }) { _, _ -> }
        assertTrue(result is DownloadResult.Done)
    }

    @Test fun `Wi-Fi no permitido falla reintentable sin peticion`() = runBlocking {
        val result = downloader().download(spec(), dir, wifiAllowed = { false }, freeBytes = plenty) { _, _ -> }

        val failed = result as DownloadResult.Failed
        assertTrue(failed.retryable)
        assertEquals("Esperando Wi-Fi", failed.reason)
        assertEquals(0, server.requestCount)
    }

    @Test fun `pierde el Wi-Fi a mitad de descarga y deja el part`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        var calls = 0
        val result = downloader().download(spec(), dir, wifiAllowed = { ++calls <= 1 }, freeBytes = plenty) { _, _ -> }

        assertEquals("Esperando Wi-Fi", (result as DownloadResult.Failed).reason)
        assertTrue(part.exists())
        assertTrue(part.length() in 1 until data.size.toLong())
    }

    @Test fun `cancelar a mitad conserva el part`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        var cancelled = false
        val job = launch(Dispatchers.Default) {
            try {
                downloader().download(spec(), dir, freeBytes = plenty) { d, _ -> if (d > 0) throw CancellationException("stop") }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        job.join()
        assertTrue(cancelled)
        assertTrue(part.exists())
        assertFalse(target.exists())
    }

    @Test fun `cancelar la corrutina conserva el part y propaga la cancelacion`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        lateinit var job: kotlinx.coroutines.Job
        job = launch(Dispatchers.Default) {
            downloader().download(spec(), dir, freeBytes = plenty) { d, _ -> if (d > 0) job.cancel() }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(part.exists())
        assertFalse(target.exists())
    }

    @Test fun `sigue la redireccion 302 y pide siempre la URL original`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/cdn/firmada?sig=abc").toString()))
        server.enqueue(MockResponse().setBody(body(data)))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertTrue(result is DownloadResult.Done)
        assertEquals("/m.bin", server.takeRequest().path)
        assertEquals("/cdn/firmada?sig=abc", server.takeRequest().path)

        // Segundo intento (reanudación): vuelve a la URL original, no a la de la CDN.
        target.delete()
        part.writeBytes(data.copyOfRange(0, 1000))
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/cdn/otra").toString()))
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 1000-${data.size - 1}/${data.size}")
                .setBody(body(data.copyOfRange(1000, data.size)))
        )
        downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }
        assertEquals("/m.bin", server.takeRequest().path)
    }

    @Test fun `error 404 no es reintentable y 503 si`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(false, (downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> } as DownloadResult.Failed).retryable)
        assertEquals(true, (downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> } as DownloadResult.Failed).retryable)
    }

    @Test fun `stream corto que termina limpio conserva el part y es reintentable`() = runBlocking {
        val short = data.copyOf(60_000)
        server.enqueue(MockResponse().setChunkedBody(body(short), 8192))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertEquals(true, (result as DownloadResult.Failed).retryable)
        assertEquals(60_000L, part.length())
        assertFalse(target.exists())
    }

    @Test fun `servidor que manda de mas falla sin reintento y borra el part`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data + ByteArray(1000))))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertEquals(false, (result as DownloadResult.Failed).retryable)
        assertFalse(part.exists())
        assertFalse(target.exists())
    }

    @Test fun `206 sin Content-Range es un fallo reintentable`() = runBlocking {
        part.writeBytes(data.copyOf(1000))
        server.enqueue(MockResponse().setResponseCode(206).setBody(body(data.copyOfRange(1000, data.size))))
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }

        assertEquals(true, (result as DownloadResult.Failed).retryable)
        assertTrue(part.exists())
    }

    @Test fun `206 con total distinto al esperado falla`() = runBlocking {
        part.writeBytes(data.copyOf(1000))
        server.enqueue(
            MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 1000-${data.size - 1}/999999")
                .setBody(body(data.copyOfRange(1000, data.size)))
        )
        val result = downloader().download(spec(), dir, freeBytes = plenty) { _, _ -> }
        assertTrue(result is DownloadResult.Failed)
    }

    @Test fun `avisa que esta verificando antes de renombrar`() = runBlocking {
        server.enqueue(MockResponse().setBody(body(data)))
        var verifying = 0
        val result = downloader().download(spec(), dir, freeBytes = plenty, onVerifying = { verifying++ }) { _, _ -> }
        assertTrue(result is DownloadResult.Done)
        assertEquals(1, verifying)
    }
}
