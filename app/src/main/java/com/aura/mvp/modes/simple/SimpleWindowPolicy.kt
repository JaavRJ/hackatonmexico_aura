package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.SimpleScreenState

/** Qué ventana del modo Simple se pone en cada estado, sabiendo cuál hay puesta. */
object SimpleWindowPolicy {

    /**
     * Igual que [SimplePresentation.windowKind], salvo que mientras AURA trabaja ([SimpleScreenState.Working])
     * sobre una ventana a pantalla completa (Tarjetas o Guiado) esa ventana se queda puesta: la app real nunca
     * se ve entre pasos. En Ligero (barra abajo) o sin ventana, Working no pone ninguna.
     */
    fun kindFor(state: SimpleScreenState, current: SimpleWindowKind?): SimpleWindowKind =
        if (state is SimpleScreenState.Working && current == SimpleWindowKind.FULL_SCREEN) SimpleWindowKind.FULL_SCREEN
        else SimplePresentation.windowKind(state)
}
