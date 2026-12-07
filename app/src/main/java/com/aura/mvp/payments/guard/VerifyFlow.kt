package com.aura.mvp.payments.guard

import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.IncomingChatSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class VerifyResponse(
    val verificacionId: String,
    val contacto: String,
    val estado: String, // PENDIENTE | CONFIRMADO | VENCIDO
    val mensaje: String? = null,
    val avisados: List<String> = emptyList(),
)

/** El contacto no es un respaldo verificado del círculo (HTTP 403): no se envió ningún push. */
class ContactoNoVerificado : Exception()

/** Cliente de POST /api/verify y GET /api/verify/{id}. Implementación HTTP: [HttpVerifyClient]. */
interface VerifyClient {
    suspend fun verify(usuario: String, contacto: String): VerifyResponse
    suspend fun status(verificacionId: String): VerifyResponse
}

@Serializable
private data class VerifyBody(val usuario: String, val contacto: String)

/** `baseUrl` = BuildConfig.PAY_BASE_URL. */
class HttpVerifyClient(baseUrl: String) : VerifyClient {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private fun call(method: String, path: String, body: String? = null): String {
        val c = URL("$base$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 5_000; c.readTimeout = 5_000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            if (c.responseCode == 403) throw ContactoNoVerificado()
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { it.readBytes().decodeToString() }
        } finally { c.disconnect() }
    }

    override suspend fun verify(usuario: String, contacto: String): VerifyResponse =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            json.decodeFromString(VerifyResponse.serializer(),
                call("POST", "/api/verify", json.encodeToString(VerifyBody(usuario, contacto))))
        }

    override suspend fun status(verificacionId: String): VerifyResponse =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            json.decodeFromString(VerifyResponse.serializer(), call("GET", "/api/verify/$verificacionId"))
        }
}

object GuardMessages {
    fun comprobando(nombre: String) = "Voy a comprobar que sea $nombre"
    fun siEra(nombre: String) = "Sí era $nombre"
    fun noDepositesNada(nombre: String, avisados: List<String>) =
        "$nombre no confirmó. No deposites nada." +
            if (avisados.isNotEmpty()) " Ya le avisé a ${avisados.joinToString(" y ")}." else ""
    fun noEstaEnCirculo(nombre: String) = "No tengo a $nombre en tu círculo de confianza. No deposites nada hasta confirmarlo."
    const val ERROR = "No pude comprobarlo ahora. No deposites nada."
}

/** AURA dice "Voy a comprobar…" → /api/verify → consulta hasta confirmar o vencer → dice el resultado. */
class VerifyFlow(
    private val client: VerifyClient,
    private val speak: (String) -> Unit,
    private val pollMs: Long = 2_000,
    private val maxPolls: Int = 90,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    /** @return el mensaje final dicho en voz alta. */
    suspend fun run(usuario: String, nombre: String): String {
        speak(GuardMessages.comprobando(nombre))
        val first = try {
            client.verify(usuario, nombre)
        } catch (e: ContactoNoVerificado) {
            return GuardMessages.noEstaEnCirculo(nombre).also(speak)
        } catch (e: Exception) {
            return GuardMessages.ERROR.also(speak)
        }
        var cur = first
        var polls = 0
        while (cur.estado == "PENDIENTE" && polls++ < maxPolls) {
            sleep(pollMs)
            cur = try { client.status(first.verificacionId) } catch (e: Exception) { cur }
        }
        val msg = when (cur.estado) {
            "CONFIRMADO" -> GuardMessages.siEra(cur.contacto)
            else -> GuardMessages.noDepositesNada(cur.contacto, cur.avisados)
        }
        return msg.also(speak)
    }
}

/**
 * Se suscribe a [IncomingChatSource.chats] (la misma fuente de ReplyCoordinator, sin tocarlo) y, ante una
 * petición de dinero en el último mensaje entrante, lanza [VerifyFlow]. Entrada: `ProtectionGuard(...).start(scope)`.
 */
class ProtectionGuard(
    private val source: IncomingChatSource,
    private val flow: VerifyFlow,
    private val usuario: () -> String,
    private val cooldownMs: Long = 60_000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val last = HashMap<String, Long>()

    /** Nombre a verificar: el que dice ser ("soy Juan") o, si no, el contacto del chat. */
    fun nameFor(chat: IncomingChat, req: MoneyRequest) = req.claimedName ?: chat.contactName

    fun start(scope: CoroutineScope): Job = scope.launch {
        source.chats.collect { chat -> inspect(chat) }
    }

    suspend fun inspect(chat: IncomingChat): String? {
        val msg = chat.messages.lastOrNull { !it.fromMe } ?: return null
        val req = MoneyRequestDetector.detect(msg.text) ?: return null
        val t = now()
        if (t - (last[chat.key] ?: Long.MIN_VALUE / 2) < cooldownMs) return null
        last[chat.key] = t
        return flow.run(usuario(), nameFor(chat, req))
    }
}
