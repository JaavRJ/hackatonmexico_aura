package com.aura.mvp.system.intents

internal object AppNameMatcher {
    fun containsPhrase(input: String, phrase: String): Boolean =
        Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])").containsMatchIn(input)
}
