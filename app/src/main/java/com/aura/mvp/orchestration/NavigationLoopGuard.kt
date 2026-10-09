package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenState

/** Repeated actions are only a loop when they revisit the same screen. */
internal class NavigationLoopGuard {
    private val visits = mutableMapOf<Pair<String, AgentAction>, Int>()

    fun isStuck(screen: ScreenState, action: AgentAction): Boolean {
        if (screen.stateHash.isBlank()) return false
        val key = (screen.activePackage.orEmpty() + ":" + screen.stateHash) to action
        val count = visits.getOrDefault(key, 0) + 1
        visits[key] = count
        return count >= 3
    }
}
