package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.contracts.LocalModelSpec
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.fakes.FakeLocalLlm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultLocalModelManagerTest {
    @TempDir lateinit var dir: File

    private val data = ByteArray(50_000) { (it % 200).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val spec = LocalModelSpec("t", "m.bin", "http://127.0.0.1:1/m.bin", data.size.toLong(), sha)

    private class MemoryStore(var record: VerifiedRecord? = null) : VerificationStore {
        var writes = 0
        override fun read() = record
        override fun write(record: VerifiedRecord) { this.record = record; writes++ }
        override fun clear() { record = null }
    }

    private fun TestScope.manager(
        store: MemoryStore = MemoryStore(),
        llm: FakeLocalLlm = FakeLocalLlm(),
        shaCalls: IntArray = IntArray(1),
        launches: IntArray = IntArray(1),
        spec: LocalModelSpec = this@DefaultLocalModelManagerTest.spec,
        downloader: ModelDownloader = ModelDownloader(reserveBytes = 0L),
        wifi: Boolean = true
    ) = DefaultLocalModelManager(
        spec = spec, dir = dir, llmFactory = { llm }, downloader = downloader, store = store,
        sha256 = { shaCalls[0]++; ModelFileVerifier.sha256(it) },
        isUnmetered = { wifi }, freeBytes = { Long.MAX_VALUE / 2 },
        serviceLauncher = { launches[0]++ },
        scope = this, ioDispatcher = UnconfinedTestDispatcher(testScheduler)
    )

    /** Runtime cuya carga suspende de verdad hasta que se abra la compuerta. */
    private class GateLlm(val gate: CompletableDeferred<Unit> = CompletableDeferred(), val failWith: Throwable? = null) : LocalLlm {
        var loads = 0
        var closed = 0
        override var isLoaded = false
        override suspend fun load(modelPath: String, backend: LocalBackend): Long {
            loads++
            gate.await()
            failWith?.let { throw it }
            isLoaded = true
            return 1
        }
        override suspend fun generate(system: String, user: String) = ""
        override fun cancel() {}
        override fun close() { closed++; isLoaded = false }
    }

    private fun TestScope.gateManager(llm: GateLlm) = DefaultLocalModelManager(
        spec = spec, dir = dir, llmFactory = { llm }, downloader = ModelDownloader(reserveBytes = 0L), store = MemoryStore(),
        sha256 = { ModelFileVerifier.sha256(it) }, isUnmetered = { true }, freeBytes = { Long.MAX_VALUE / 2 },
        serviceLauncher = { }, scope = this, ioDispatcher = UnconfinedTestDispatcher(testScheduler)
    ).also { advanceUntilIdle() }

    private fun placeModel() = File(dir, "m.bin").writeBytes(data)

    @Test fun `sin archivo arranca NotDownloaded y ensureLoaded devuelve false`() = runTest {
        val llm = FakeLocalLlm()
        val m = manager(llm = llm)
        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
        assertFalse(m.ensureLoaded())
        assertTrue(llm.loads.isEmpty())
    }

    @Test fun `archivo presente sin registro verifica el hash y guarda el registro`() = runTest {
        placeModel()
        val store = MemoryStore()
        val calls = IntArray(1)
        val m = manager(store = store, shaCalls = calls)
        advanceUntilIdle()

        assertEquals(LocalModelStatus.Downloaded, m.status.value)
        assertEquals(1, calls[0])
        assertEquals(1, store.writes)
        assertEquals(data.size.toLong(), store.record!!.sizeBytes)
        assertEquals(File(dir, "m.bin").lastModified(), store.record!!.lastModified)
    }

    @Test fun `archivo presente con registro valido no recalcula el hash`() = runTest {
        placeModel()
        val f = File(dir, "m.bin")
        val store = MemoryStore(VerifiedRecord(f.length(), f.lastModified(), sha))
        val calls = IntArray(1)
        val m = manager(store = store, shaCalls = calls)
        advanceUntilIdle()

        assertEquals(LocalModelStatus.Downloaded, m.status.value)
        assertEquals(0, calls[0])
    }

    @Test fun `registro con otra fecha de modificacion obliga a recalcular`() = runTest {
        placeModel()
        val f = File(dir, "m.bin")
        val store = MemoryStore(VerifiedRecord(f.length(), f.lastModified() - 5000, sha))
        val calls = IntArray(1)
        manager(store = store, shaCalls = calls)
        advanceUntilIdle()
        assertEquals(1, calls[0])
    }

    @Test fun `archivo con hash incorrecto se borra y queda Failed no reintentable`() = runTest {
        File(dir, "m.bin").writeBytes(ByteArray(data.size) { 1 })
        val m = manager()
        advanceUntilIdle()

        val s = m.status.value as LocalModelStatus.Failed
        assertFalse(s.retryable)
        assertFalse(File(dir, "m.bin").exists())
    }

    @Test fun `un part al arrancar deja NotDownloaded`() = runTest {
        File(dir, "m.bin.part").writeBytes(data.copyOf(100))
        val m = manager()
        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
    }

    @Test fun `ensureLoaded con GPU correcta queda Ready GPU`() = runTest {
        placeModel()
        val llm = FakeLocalLlm()
        val m = manager(llm = llm)
        assertTrue(m.ensureLoaded())
        assertEquals(LocalModelStatus.Ready(LocalBackend.GPU), m.status.value)
        assertEquals(listOf(LocalBackend.GPU), llm.loads)
        assertSame(llm, m.loadedLlm())
    }

    @Test fun `si la GPU falla cae a CPU`() = runTest {
        placeModel()
        val llm = FakeLocalLlm(failLoadOn = setOf(LocalBackend.GPU))
        val m = manager(llm = llm)
        assertTrue(m.ensureLoaded())
        assertEquals(LocalModelStatus.Ready(LocalBackend.CPU), m.status.value)
        assertEquals(listOf(LocalBackend.GPU, LocalBackend.CPU), llm.loads)
        assertTrue(llm.closed >= 1)
    }

    @Test fun `si falla en GPU y CPU queda Failed no reintentable`() = runTest {
        placeModel()
        val llm = FakeLocalLlm(failLoadOn = setOf(LocalBackend.GPU, LocalBackend.CPU))
        val m = manager(llm = llm)
        assertFalse(m.ensureLoaded())
        assertEquals(false, (m.status.value as LocalModelStatus.Failed).retryable)
        assertNull(m.loadedLlm())
    }

    @Test fun `dos ensureLoaded concurrentes cargan una sola vez`() = runTest {
        placeModel()
        val llm = FakeLocalLlm()
        val m = manager(llm = llm)
        val results = listOf(async { m.ensureLoaded() }, async { m.ensureLoaded() }).awaitAll()
        assertEquals(listOf(true, true), results)
        assertEquals(1, llm.loads.size)
    }

    @Test fun `release cierra el runtime y vuelve a Downloaded`() = runTest {
        placeModel()
        val llm = FakeLocalLlm()
        val m = manager(llm = llm)
        m.ensureLoaded()
        m.release()
        advanceUntilIdle()
        assertEquals(LocalModelStatus.Downloaded, m.status.value)
        assertEquals(1, llm.closed)
        assertNull(m.loadedLlm())
        assertTrue(m.ensureLoaded()) // se puede volver a cargar
    }

    @Test fun `deleteModel borra archivo, part y registro y libera el runtime`() = runTest {
        placeModel()
        File(dir, "m.bin.part").writeBytes(byteArrayOf(1))
        val store = MemoryStore()
        val llm = FakeLocalLlm()
        val m = manager(store = store, llm = llm)
        m.ensureLoaded()
        m.deleteModel()
        advanceUntilIdle()

        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
        assertFalse(File(dir, "m.bin").exists())
        assertFalse(File(dir, "m.bin.part").exists())
        assertNull(store.record)
        assertEquals(1, llm.closed)
    }

    @Test fun `descarga real con servidor falso llega a Downloaded y guarda registro`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(data)))
            val store = MemoryStore()
            val launches = IntArray(1)
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            val m = DefaultLocalModelManager(
                spec = spec.copy(url = server.url("/m.bin").toString()), dir = dir, llmFactory = { FakeLocalLlm() },
                downloader = ModelDownloader(reserveBytes = 0L), store = store, sha256 = ModelFileVerifier::sha256,
                isUnmetered = { true }, freeBytes = { Long.MAX_VALUE / 2 },
                serviceLauncher = { launches[0]++ }, scope = scope
            )
            m.startDownload(wifiOnly = true)
            m.startDownload(wifiOnly = true) // idempotente
            kotlinx.coroutines.withTimeout(10_000) {
                m.status.first { it == LocalModelStatus.Downloaded || it is LocalModelStatus.Failed }
            }
            assertEquals(LocalModelStatus.Downloaded, m.status.value)
            assertEquals(1, launches[0])
            assertEquals(1, server.requestCount)
            assertEquals(sha, store.record!!.sha256)
            scope.cancel()
        }
    }

    @Test fun `solo con Wi-Fi y red con tarifa queda Failed reintentable sin peticion`() = runBlocking {
        MockWebServer().use { server ->
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            val m = DefaultLocalModelManager(
                spec = spec.copy(url = server.url("/m.bin").toString()), dir = dir, llmFactory = { FakeLocalLlm() },
                downloader = ModelDownloader(reserveBytes = 0L), store = MemoryStore(), sha256 = ModelFileVerifier::sha256,
                isUnmetered = { false }, freeBytes = { Long.MAX_VALUE / 2 },
                serviceLauncher = { }, scope = scope
            )
            m.startDownload(wifiOnly = true)
            kotlinx.coroutines.withTimeout(10_000) { m.status.first { it is LocalModelStatus.Failed } }
            val s = m.status.value as LocalModelStatus.Failed
            assertTrue(s.retryable)
            assertEquals(0, server.requestCount)
            scope.cancel()
        }
    }

    @Test fun `cancelDownload vuelve a NotDownloaded`() = runTest {
        // Dispatcher estándar: la descarga no arranca hasta avanzar el planificador.
        val m = DefaultLocalModelManager(
            spec = spec, dir = dir, llmFactory = { FakeLocalLlm() }, downloader = ModelDownloader(reserveBytes = 0L),
            store = MemoryStore(), sha256 = ModelFileVerifier::sha256, isUnmetered = { true },
            freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { }, scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )
        m.startDownload(true)
        assertTrue(m.status.value is LocalModelStatus.Downloading)
        m.cancelDownload()
        advanceUntilIdle()
        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
    }

    @Test fun `ensureLoaded concurrentes con carga suspendida cargan una sola vez`() = runTest {
        placeModel()
        val llm = GateLlm()
        val m = gateManager(llm)
        val a = async { m.ensureLoaded() }
        val b = async { m.ensureLoaded() }
        advanceUntilIdle()
        assertEquals(1, llm.loads)
        assertEquals(LocalModelStatus.Loading, m.status.value)
        llm.gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(true, true), listOf(a.await(), b.await()))
        assertEquals(1, llm.loads)
        assertEquals(LocalModelStatus.Ready(LocalBackend.GPU), m.status.value)
    }

    @Test fun `release durante Loading espera a la carga y luego cierra`() = runTest {
        placeModel()
        val llm = GateLlm()
        val m = gateManager(llm)
        val load = async { m.ensureLoaded() }
        advanceUntilIdle()
        m.release()
        advanceUntilIdle()
        assertEquals(LocalModelStatus.Loading, m.status.value)
        llm.gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(load.await())
        assertEquals(LocalModelStatus.Downloaded, m.status.value)
        assertEquals(1, llm.closed)
        assertNull(m.loadedLlm())
    }

    @Test fun `cancelar ensureLoaded a mitad cierra la instancia y deja Downloaded`() = runTest {
        placeModel()
        val llm = GateLlm()
        val m = gateManager(llm)
        val load = async { m.ensureLoaded() }
        advanceUntilIdle()
        load.cancel()
        advanceUntilIdle()
        assertEquals(LocalModelStatus.Downloaded, m.status.value)
        assertEquals(1, llm.closed)
    }

    @Test fun `deleteModel durante Loading espera la carga, cierra y borra`() = runTest {
        placeModel()
        val llm = GateLlm()
        val m = gateManager(llm)
        val load = async { m.ensureLoaded() }
        advanceUntilIdle()
        m.deleteModel()
        advanceUntilIdle()
        assertTrue(File(dir, "m.bin").exists()) // aún cargando
        llm.gate.complete(Unit)
        advanceUntilIdle()
        load.await()
        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
        assertFalse(File(dir, "m.bin").exists())
        assertEquals(1, llm.closed)
    }

    @Test fun `un Error como OutOfMemoryError en la carga no deja Loading ni instancias abiertas`() = runTest {
        placeModel()
        val llm = GateLlm(failWith = OutOfMemoryError("simulado"))
        llm.gate.complete(Unit)
        val m = gateManager(llm)
        assertFalse(m.ensureLoaded())
        assertEquals(false, (m.status.value as LocalModelStatus.Failed).retryable)
        assertEquals(2, llm.closed) // GPU y CPU
    }

    @Test fun `la verificacion inicial pasa por Verifying`() = runTest {
        placeModel()
        val gate = CompletableDeferred<Unit>()
        val m = DefaultLocalModelManager(
            spec = spec, dir = dir, llmFactory = { FakeLocalLlm() }, downloader = ModelDownloader(reserveBytes = 0L),
            store = MemoryStore(), sha256 = { gate.await(); ModelFileVerifier.sha256(it) }, isUnmetered = { true },
            freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { }, scope = this,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertEquals(LocalModelStatus.Verifying, m.status.value)
        m.startDownload(true) // ignorado mientras verifica
        assertEquals(LocalModelStatus.Verifying, m.status.value)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(LocalModelStatus.Downloaded, m.status.value)
    }

    @Test fun `un IOException al verificar deja Failed reintentable sin borrar el archivo`() = runTest {
        placeModel()
        val m = DefaultLocalModelManager(
            spec = spec, dir = dir, llmFactory = { FakeLocalLlm() }, downloader = ModelDownloader(reserveBytes = 0L),
            store = MemoryStore(), sha256 = { throw java.io.IOException("disco") }, isUnmetered = { true },
            freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { }, scope = this,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        advanceUntilIdle()
        assertEquals(true, (m.status.value as LocalModelStatus.Failed).retryable)
        assertTrue(File(dir, "m.bin").exists())
    }

    private suspend fun awaitProgress(m: DefaultLocalModelManager) = kotlinx.coroutines.withTimeout(10_000) {
        m.status.first { it is LocalModelStatus.Downloading && it.downloadedBytes > 0 }
    }

    private fun slowManager(server: MockWebServer, scope: kotlinx.coroutines.CoroutineScope, launches: IntArray = IntArray(1)) =
        DefaultLocalModelManager(
            spec = spec.copy(url = server.url("/m.bin").toString()), dir = dir, llmFactory = { FakeLocalLlm() },
            downloader = ModelDownloader(reserveBytes = 0L), store = MemoryStore(), sha256 = { ModelFileVerifier.sha256(it) },
            isUnmetered = { true }, freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { launches[0]++ }, scope = scope
        )

    @Test fun `cancelar una descarga en curso conserva el part y nadie escribe estado despues`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(data)).throttleBody(5_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            val m = slowManager(server, scope)
            m.startDownload(true)
            awaitProgress(m)
            m.cancelDownload()
            assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
            kotlinx.coroutines.delay(300)
            val frozen = File(dir, "m.bin.part").length()
            kotlinx.coroutines.delay(1500)
            assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
            assertTrue(File(dir, "m.bin.part").exists())
            assertEquals(frozen, File(dir, "m.bin.part").length())
            assertFalse(File(dir, "m.bin").exists())
            scope.cancel()
        }
    }

    @Test fun `deleteModel durante Downloading cancela, borra el part y deja NotDownloaded`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(data)).throttleBody(5_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            val m = slowManager(server, scope)
            m.startDownload(true)
            awaitProgress(m)
            m.deleteModel()
            kotlinx.coroutines.withTimeout(10_000) { while (File(dir, "m.bin.part").exists()) kotlinx.coroutines.delay(20) }
            kotlinx.coroutines.delay(300)
            assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
            assertFalse(File(dir, "m.bin").exists())
            scope.cancel()
        }
    }

    @Test fun `cancelar y volver a empezar completa bien y el job viejo no escribe estado`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(data)).throttleBody(5_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
            val n = 20_000
            server.enqueue(
                MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $n-${data.size - 1}/${data.size}")
                    .setBody(Buffer().write(data.copyOfRange(n, data.size)))
            )
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
            val m = slowManager(server, scope)
            m.startDownload(true)
            awaitProgress(m)
            m.cancelDownload()
            // Para que la reanudación pida un Range conocido, se fija el .part a un tamaño exacto tras detenerse.
            kotlinx.coroutines.delay(400)
            File(dir, "m.bin.part").writeBytes(data.copyOf(n))
            m.startDownload(true)
            kotlinx.coroutines.withTimeout(10_000) {
                m.status.first { it == LocalModelStatus.Downloaded || it is LocalModelStatus.Failed }
            }
            assertEquals(LocalModelStatus.Downloaded, m.status.value)
            assertTrue(File(dir, "m.bin").readBytes().contentEquals(data))
            scope.cancel()
        }
    }

    @Test fun `deleteModel durante Verifying cancela la verificacion y borra`() = runTest {
        placeModel()
        val gate = CompletableDeferred<Unit>()
        val m = DefaultLocalModelManager(
            spec = spec, dir = dir, llmFactory = { FakeLocalLlm() }, downloader = ModelDownloader(reserveBytes = 0L),
            store = MemoryStore(), sha256 = { gate.await(); ModelFileVerifier.sha256(it) }, isUnmetered = { true },
            freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { }, scope = this,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        assertEquals(LocalModelStatus.Verifying, m.status.value)
        m.deleteModel()
        advanceUntilIdle()
        assertEquals(LocalModelStatus.NotDownloaded, m.status.value)
        assertFalse(File(dir, "m.bin").exists())
    }

    @Test fun `ensureLoaded espera a la verificacion inicial`() = runTest {
        placeModel()
        val gate = CompletableDeferred<Unit>()
        val llm = FakeLocalLlm()
        val m = DefaultLocalModelManager(
            spec = spec, dir = dir, llmFactory = { llm }, downloader = ModelDownloader(reserveBytes = 0L),
            store = MemoryStore(), sha256 = { gate.await(); ModelFileVerifier.sha256(it) }, isUnmetered = { true },
            freeBytes = { Long.MAX_VALUE / 2 }, serviceLauncher = { }, scope = this,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val load = async { m.ensureLoaded() }
        advanceUntilIdle()
        assertFalse(load.isCompleted)
        assertTrue(llm.loads.isEmpty())
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(load.await())
        assertEquals(1, llm.loads.size)
    }
}
