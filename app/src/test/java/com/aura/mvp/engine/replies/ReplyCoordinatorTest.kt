package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.engine.contracts.ReplySender
import com.aura.mvp.engine.contracts.ReplySuggester
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.engine.fakes.FakeIncomingChatSource
import com.aura.mvp.engine.fakes.FakeReplyCardHost
import com.aura.mvp.engine.fakes.FakeReplySender
import com.aura.mvp.engine.fakes.FakeReplySuggester
import com.aura.mvp.engine.fakes.sampleChat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReplyCoordinatorTest {

    private class FakeDialogs : ReplyDialogs {
        val confirmations = mutableListOf<String>()
        var decide: ((Boolean) -> Unit)? = null
        var hiddenConfirmations = 0
        val banners = mutableListOf<ResultBanner>()
        var heard: CompletableDeferred<VoiceResult> = CompletableDeferred()
        var listens = 0
        override fun confirmSend(question: String, onDecision: (Boolean) -> Unit) {
            confirmations += question
            decide = onDecision
        }
        override fun hideConfirmation() { hiddenConfirmations++ }
        override fun showResult(banner: ResultBanner) { banners += banner }
        override suspend fun listen(): VoiceResult { listens++; return heard.await() }
    }

    /** Sugeridor que espera a que el test lo libere, para ver el estado «Pensando». */
    private class GatedSuggester(val replies: List<String>? = listOf("a", "b", "c")) : ReplySuggester {
        override val isLocal = true
        val calls = mutableListOf<IncomingChat>()
        var gate = CompletableDeferred<Unit>()
        override suspend fun suggest(chat: IncomingChat): List<String>? {
            calls += chat
            gate.await()
            return replies
        }
    }

    private class Rig(scope: TestScope, suggester: ReplySuggester, sender: ReplySender = FakeReplySender()) {
        val source = FakeIncomingChatSource()
        val card = FakeReplyCardHost()
        val dialogs = FakeDialogs()
        var enabled = true
        var suspended = false
        var foreground: String? = "com.instagram.android"
        var busy = false
        var turbo = false
        var explodeOnce = false
        val accepted = mutableListOf<String>()
        val coordinator = ReplyCoordinator(
            source, suggester, sender, card, dialogs, scope,
            enabled = { enabled }, suspended = { suspended }, foregroundPackage = { if (explodeOnce) { explodeOnce = false; error("boom") } else foreground },
            engineBusy = { busy }, turbo = { turbo }, onChatAccepted = { accepted += it.key },
            clock = { scope.testScheduler.currentTime }
        )
        val last get() = card.shown.lastOrNull()
        val replies get() = card.callbacks!!
        fun send(chat: IncomingChat) { source.chats.tryEmit(chat) }
    }

    private fun TestScope.rig(
        suggester: ReplySuggester = FakeReplySuggester(),
        sender: ReplySender = FakeReplySender()
    ) = Rig(this, suggester, sender).also { it.coordinator.start(); runCurrent() }

    @Test
    fun `flujo feliz - piensa, confirma, envia y avisa`() = runTest {
        val sender = FakeReplySender()
        val r = rig(sender = sender)
        r.send(sampleChat()); runCurrent()
        assertTrue(r.card.shown.first() is ReplyCardState.Thinking)
        val ready = r.last as ReplyCardState.Ready
        assertEquals(3, ready.replies.size)
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        assertEquals(1, r.card.hidden)
        assertEquals("¿Le envío esto a Laura (hija)?\n«Bien, ¿y tú?»", r.dialogs.confirmations.single())
        r.dialogs.decide!!(true); runCurrent()
        assertTrue(r.card.shown.any { it is ReplyCardState.Sending })
        assertEquals(listOf("whatsapp:laura" to "Bien, ¿y tú?"), sender.sent)
        assertEquals(BannerKind.SUCCESS, r.dialogs.banners.single().kind)
        assertEquals("Le envié tu respuesta a Laura (hija)", r.dialogs.banners.single().text)
        assertEquals(2, r.card.hidden) // confirmación y cierre final
        r.coordinator.stop()
    }

    @Test
    fun `muestra Thinking de inmediato y Ready al llegar las respuestas`() = runTest {
        val s = GatedSuggester()
        val r = rig(s)
        r.send(sampleChat()); runCurrent()
        assertTrue(r.last is ReplyCardState.Thinking)
        s.gate.complete(Unit); runCurrent()
        assertTrue(r.last is ReplyCardState.Ready)
        r.coordinator.stop()
    }

    @Test
    fun `turbo envia sin confirmacion`() = runTest {
        val sender = FakeReplySender()
        val r = rig(sender = sender)
        r.turbo = true
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("Ahorita te marco"); runCurrent()
        assertTrue(r.dialogs.confirmations.isEmpty())
        assertEquals(1, sender.sent.size)
        assertEquals(BannerKind.SUCCESS, r.dialogs.banners.single().kind)
        r.coordinator.stop()
    }

    @Test
    fun `cancelar la confirmacion vuelve a mostrar las respuestas`() = runTest {
        val sender = FakeReplySender()
        val r = rig(sender = sender)
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        r.dialogs.decide!!(false); runCurrent()
        assertTrue(r.last is ReplyCardState.Ready)
        assertTrue(sender.sent.isEmpty())
        assertTrue(r.dialogs.banners.isEmpty())
        // y se puede elegir otra
        r.replies.onReplyChosen("Ahorita te marco"); runCurrent()
        assertEquals(2, r.dialogs.confirmations.size)
        r.coordinator.stop()
    }

    @Test
    fun `envio fallido muestra banner de error`() = runTest {
        val r = rig(sender = FakeReplySender(result = false))
        r.turbo = true
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        assertEquals(BannerKind.ERROR, r.dialogs.banners.single().kind)
        val b = r.dialogs.banners.single()
        assertEquals("No pude enviar tu respuesta a Laura (hija). Ábrelo en WhatsApp para intentarlo.", b.text)
        assertNull(b.errorHint)
        assertEquals(b.text, b.displayText)
        assertTrue(r.card.shown.last() is ReplyCardState.Sending)
        assertEquals(1, r.card.hidden)
        r.coordinator.stop()
    }

    @Test
    fun `mensaje nuevo de la misma conversacion actualiza la tarjeta y cancela la sugerencia anterior`() = runTest {
        val s = GatedSuggester()
        val r = rig(s)
        r.send(sampleChat(last = "uno")); runCurrent()
        val firstGate = s.gate
        s.gate = CompletableDeferred()
        r.send(sampleChat(last = "dos")); runCurrent()
        assertTrue(firstGate.isCancelled || firstGate.isCompleted.not())
        assertEquals(2, s.calls.size)
        assertTrue(r.last is ReplyCardState.Thinking)
        assertEquals("dos", r.last!!.chat.lastIncoming.text)
        s.gate.complete(Unit); runCurrent()
        val ready = r.last as ReplyCardState.Ready
        assertEquals("dos", ready.chat.lastIncoming.text)
        assertEquals(1, r.accepted.size)
        r.coordinator.stop()
    }

    @Test
    fun `otra conversacion espera en cola y se muestra al cerrar la actual`() = runTest {
        val r = rig()
        r.send(sampleChat(key = "a", contact = "Ana")); runCurrent()
        r.send(sampleChat(key = "b", contact = "Beto", last = "viejo")); runCurrent()
        r.send(sampleChat(key = "b", contact = "Beto", last = "nuevo")); runCurrent()
        assertEquals("a", r.last!!.chat.key)
        r.replies.onDismiss(); runCurrent()
        val shown = r.last!!
        assertEquals("b", shown.chat.key)
        assertEquals("nuevo", shown.chat.lastIncoming.text)
        assertEquals(listOf("a", "b"), r.accepted)
        r.coordinator.stop()
    }

    @Test
    fun `ahora no cierra la tarjeta`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onDismiss(); runCurrent()
        assertEquals(1, r.card.hidden)
        r.coordinator.stop()
    }

    @Test
    fun `dismissed de la misma key cierra y de otra no`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.source.dismissed.tryEmit("otra"); runCurrent()
        assertEquals(0, r.card.hidden)
        r.source.dismissed.tryEmit("whatsapp:laura"); runCurrent()
        assertEquals(1, r.card.hidden)
        r.coordinator.stop()
    }

    @Test
    fun `dismissed de una conversacion en cola la saca de la fila`() = runTest {
        val r = rig()
        r.send(sampleChat(key = "a")); runCurrent()
        r.send(sampleChat(key = "b")); runCurrent()
        r.source.dismissed.tryEmit("b"); runCurrent()
        r.replies.onDismiss(); runCurrent()
        assertEquals(listOf("a"), r.accepted)
        r.coordinator.stop()
    }

    @Test
    fun `dismissed se ignora durante el envio y durante la confirmacion`() = runTest {
        val gate = CompletableDeferred<Boolean>()
        val r = rig(sender = ReplySender { _, _ -> gate.await() })
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        r.source.dismissed.tryEmit("whatsapp:laura"); runCurrent() // confirmando
        assertEquals(1, r.card.hidden)
        assertEquals(0, r.dialogs.hiddenConfirmations)
        r.dialogs.decide!!(true); runCurrent() // enviando (bloqueado)
        r.source.dismissed.tryEmit("whatsapp:laura"); runCurrent()
        assertTrue(r.card.shown.last() is ReplyCardState.Sending)
        assertEquals(1, r.card.hidden)
        gate.complete(true); runCurrent()
        assertEquals(BannerKind.SUCCESS, r.dialogs.banners.single().kind)
        r.coordinator.stop()
    }

    @Test
    fun `se cierra sola a los 60 segundos y la interaccion reinicia la cuenta`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        advanceTimeBy(59_000); runCurrent()
        assertEquals(0, r.card.hidden)
        // Una interaccion (cancelar una confirmacion) reinicia los 60 s.
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        r.dialogs.decide!!(false); runCurrent()
        advanceTimeBy(59_000); runCurrent()
        assertEquals(1, r.card.hidden) // solo el de la confirmacion
        advanceTimeBy(2_000); runCurrent()
        assertEquals(2, r.card.hidden)
        r.coordinator.stop()
    }

    @Test
    fun `no muestra con AURA suspendida`() = runTest {
        val r = rig(); r.suspended = true
        r.send(sampleChat()); runCurrent()
        assertTrue(r.card.shown.isEmpty())
        r.coordinator.stop()
    }

    @Test
    fun `no muestra si la app de mensajeria esta en primer plano`() = runTest {
        val r = rig(); r.foreground = "com.whatsapp"
        r.send(sampleChat()); runCurrent()
        assertTrue(r.card.shown.isEmpty())
        r.coordinator.stop()
    }

    @Test
    fun `no muestra con el motor ocupado`() = runTest {
        val r = rig(); r.busy = true
        r.send(sampleChat()); runCurrent()
        assertTrue(r.card.shown.isEmpty())
        r.coordinator.stop()
    }

    @Test
    fun `no muestra si esta deshabilitado ni para grupos`() = runTest {
        val r = rig(); r.enabled = false
        r.send(sampleChat()); runCurrent()
        r.enabled = true
        r.send(sampleChat(isGroup = true)); runCurrent()
        assertTrue(r.card.shown.isEmpty())
        r.coordinator.stop()
    }

    @Test
    fun `sin sugerencias muestra la razon`() = runTest {
        val r = rig(FakeReplySuggester(replies = null))
        r.send(sampleChat()); runCurrent()
        val s = r.last as ReplyCardState.NoSuggestions
        assertEquals(ReplyCoordinatorTexts.NO_SUGGESTIONS, s.reason)
        r.coordinator.stop()
    }

    @Test
    fun `con mi voz escucha, confirma lo entendido y envia`() = runTest {
        val sender = FakeReplySender()
        val r = rig(sender = sender)
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        assertTrue(r.last is ReplyCardState.Listening)
        r.dialogs.heard.complete(VoiceResult.Heard("  Llego en diez minutos  ")); runCurrent()
        assertEquals("¿Le envío esto a Laura (hija)?\n«Llego en diez minutos»", r.dialogs.confirmations.single())
        r.dialogs.decide!!(true); runCurrent()
        assertEquals(listOf("whatsapp:laura" to "Llego en diez minutos"), sender.sent)
        r.coordinator.stop()
    }

    @Test
    fun `con mi voz sin entender vuelve a Ready o a NoSuggestions`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        r.dialogs.heard.complete(VoiceResult.NotUnderstood); runCurrent()
        assertTrue(r.last is ReplyCardState.Ready)

        val r2 = rig(FakeReplySuggester(replies = null))
        r2.send(sampleChat()); runCurrent()
        r2.replies.onVoiceReply(); runCurrent()
        r2.dialogs.heard.complete(VoiceResult.Heard("")); runCurrent()
        assertTrue(r2.last is ReplyCardState.NoSuggestions)
        assertFalse(r2.dialogs.confirmations.isNotEmpty())
        r.coordinator.stop(); r2.coordinator.stop()
    }

    @Test
    fun `con mi voz siempre confirma aunque haya turbo`() = runTest {
        val sender = FakeReplySender()
        val r = rig(sender = sender)
        r.turbo = true
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        r.dialogs.heard.complete(VoiceResult.Heard("Hola")); runCurrent()
        assertEquals(1, r.dialogs.confirmations.size)
        assertTrue(sender.sent.isEmpty())
        r.dialogs.decide!!(true); runCurrent()
        assertEquals("Hola", sender.sent.single().second)
        r.coordinator.stop()
    }

    @Test
    fun `microfono no disponible usa su propio texto`() = runTest {
        val r = rig(FakeReplySuggester(replies = null))
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        r.dialogs.heard.complete(VoiceResult.MicUnavailable); runCurrent()
        assertEquals(ReplyCoordinatorTexts.MIC_UNAVAILABLE, (r.last as ReplyCardState.NoSuggestions).reason)

        val r2 = rig()
        r2.send(sampleChat()); runCurrent()
        r2.replies.onVoiceReply(); runCurrent()
        r2.dialogs.heard.complete(VoiceResult.MicUnavailable); runCurrent()
        assertTrue(r2.last is ReplyCardState.Ready)
        assertEquals(ReplyCoordinatorTexts.MIC_UNAVAILABLE, r2.dialogs.banners.single().text)
        r.coordinator.stop(); r2.coordinator.stop()
    }

    @Test
    fun `la confirmacion atascada se oculta y cierra a los 60 segundos`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        advanceTimeBy(59_000); runCurrent()
        assertEquals(0, r.dialogs.hiddenConfirmations)
        advanceTimeBy(2_000); runCurrent()
        assertEquals(1, r.dialogs.hiddenConfirmations)
        assertFalse(r.coordinator.isActive)
        r.coordinator.stop()
    }

    @Test
    fun `la escucha se cierra a los 60 segundos`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        advanceTimeBy(61_000); runCurrent()
        assertFalse(r.coordinator.isActive)
        r.coordinator.stop()
    }

    @Test
    fun `abort cierra tarjeta, confirmacion y fila sin avanzar`() = runTest {
        val r = rig()
        r.send(sampleChat(key = "a")); runCurrent()
        r.send(sampleChat(key = "b")); runCurrent()
        r.replies.onReplyChosen("Bien, ¿y tú?"); runCurrent()
        r.coordinator.abort(); runCurrent()
        assertEquals(1, r.dialogs.hiddenConfirmations)
        assertFalse(r.coordinator.isActive)
        assertEquals(listOf("a"), r.accepted)
        r.coordinator.stop()
    }

    @Test
    fun `abort cancela la escucha y no interrumpe un envio`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onVoiceReply(); runCurrent()
        r.coordinator.abort(); runCurrent()
        assertFalse(r.coordinator.isActive)

        val gate = CompletableDeferred<Boolean>()
        val r2 = rig(sender = ReplySender { _, _ -> gate.await() })
        r2.turbo = true
        r2.send(sampleChat()); runCurrent()
        r2.replies.onReplyChosen("x"); runCurrent()
        r2.coordinator.abort(); runCurrent()
        assertTrue(r2.coordinator.isActive)
        gate.complete(true); runCurrent()
        assertEquals(BannerKind.SUCCESS, r2.dialogs.banners.single().kind)
        r.coordinator.stop(); r2.coordinator.stop()
    }

    @Test
    fun `si dejan de cumplirse las reglas con la tarjeta visible se cierra`() = runTest {
        for (change in listOf<(Rig) -> Unit>(
            { it.suspended = true }, { it.busy = true }, { it.enabled = false }, { it.foreground = "com.whatsapp" }
        )) {
            val r = rig()
            r.send(sampleChat()); runCurrent()
            assertTrue(r.coordinator.isActive)
            change(r)
            advanceTimeBy(600); runCurrent()
            assertFalse(r.coordinator.isActive)
            assertEquals(1, r.card.hidden)
            r.coordinator.stop()
        }
    }

    @Test
    fun `las reglas tambien cierran la confirmacion pero no un envio`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.replies.onReplyChosen("x"); runCurrent()
        r.suspended = true
        advanceTimeBy(600); runCurrent()
        assertEquals(1, r.dialogs.hiddenConfirmations)

        val gate = CompletableDeferred<Boolean>()
        val r2 = rig(sender = ReplySender { _, _ -> gate.await() })
        r2.turbo = true
        r2.send(sampleChat()); runCurrent()
        r2.replies.onReplyChosen("x"); runCurrent()
        r2.suspended = true
        advanceTimeBy(2_000); runCurrent()
        assertTrue(r2.coordinator.isActive)
        gate.complete(true); runCurrent()
        assertEquals(1, r2.dialogs.banners.size)
        r.coordinator.stop(); r2.coordinator.stop()
    }

    @Test
    fun `mensaje no mostrable de la misma conversacion cierra la tarjeta`() = runTest {
        val r = rig()
        r.send(sampleChat()); runCurrent()
        r.foreground = "com.whatsapp"
        r.send(sampleChat(last = "otro")); runCurrent()
        assertFalse(r.coordinator.isActive)
        r.coordinator.stop()
    }

    @Test
    fun `la fila descarta chats con mas de 2 minutos`() = runTest {
        val r = rig()
        r.send(sampleChat(key = "a")); runCurrent()
        r.send(sampleChat(key = "viejo")); runCurrent()
        advanceTimeBy(59_000)
        r.send(sampleChat(key = "nuevo")); runCurrent()
        // a se cierra a los 60 s (t=60 000): viejo lleva 60 s en fila, nuevo 1 s
        advanceTimeBy(1_000); runCurrent()
        assertEquals("viejo", r.last!!.chat.key) // aun vigente
        r.replies.onDismiss(); runCurrent()
        assertEquals("nuevo", r.last!!.chat.key)

        val r2 = rig()
        r2.send(sampleChat(key = "a")); runCurrent()
        r2.send(sampleChat(key = "viejo")); runCurrent()
        repeat(2) {
            advanceTimeBy(59_000); runCurrent()
            r2.replies.onReplyChosen("x"); runCurrent()
            r2.dialogs.decide!!(false); runCurrent() // interactuar mantiene abierta la tarjeta
        }
        advanceTimeBy(61_000); runCurrent() // a se cierra; viejo lleva ~180 s en fila
        assertEquals(listOf("a"), r2.accepted)
        assertFalse(r2.coordinator.isActive)
        r.coordinator.stop(); r2.coordinator.stop()
    }

    @Test
    fun `una excepcion al evaluar un chat no detiene la recoleccion`() = runTest {
        val r = rig()
        r.explodeOnce = true
        r.send(sampleChat(key = "uno")); runCurrent()
        assertFalse(r.coordinator.isActive)
        r.send(sampleChat(key = "dos")); runCurrent()
        assertTrue(r.coordinator.isActive)
        assertEquals("dos", r.last!!.chat.key)
        r.coordinator.stop()
    }
}
