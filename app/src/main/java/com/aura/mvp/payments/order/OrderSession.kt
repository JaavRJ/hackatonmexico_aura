package com.aura.mvp.payments.order

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Vida de un pedido por voz, fuera de la pantalla: si Android recrea la Activity (giro, tema, tamaño de letra),
 * se reusa el mismo [OrderFlow]. No se vuelve a pedir ni se ofrece cobrar otra vez.
 */
class OrderSession(crearScope: () -> CoroutineScope = { MainScope() }) {
    private val scope by lazy(crearScope)
    private var flow: OrderFlow? = null

    fun abrir(texto: String, crear: () -> OrderFlow): OrderFlow =
        flow ?: crear().also { nuevo ->
            flow = nuevo
            scope.launch { nuevo.pedir(texto) }
        }

    fun lanzar(accion: suspend (OrderFlow) -> Unit) {
        val actual = flow ?: return
        scope.launch { accion(actual) }
    }

    /** La persona salió: se deja de esperar (el cobro ya enviado sigue su curso en el servidor). */
    fun cerrar() = scope.cancel()
}
