package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object ConfirmationGate {
    enum class Result { APPROVED, CANCELLED, SCREEN_CHANGED }

    suspend fun review(snapshot: ScreenState, summary: String,
        request: suspend (String) -> Boolean, capture: () -> ScreenState): Result {
        if (!request(summary)) return Result.CANCELLED
        currentCoroutineContext().ensureActive()
        return if (FinalActionPolicy.sameReviewScreen(snapshot, capture())) Result.APPROVED
            else Result.SCREEN_CHANGED
    }
}
