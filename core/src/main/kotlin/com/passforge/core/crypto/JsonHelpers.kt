package com.passforge.core.crypto

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

internal fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArr(): JsonArray? = this as? JsonArray

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull

internal fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

internal fun JsonElement?.intVal(): Int? = (this as? JsonPrimitive)?.intOrNull

/**
 * Matches [candidateUrlOrHost] against [targetDomain] using strict DNS label boundaries
 * (preventing substring spoofing like `evil-chase.com` matching `chase.com`).
 */
object DomainMatcher {
    fun extractHost(rawUrlOrHost: String?): String? {
        if (rawUrlOrHost.isNullOrBlank()) return null
        val trimmed = rawUrlOrHost.trim().lowercase()
        val hasHttpScheme = trimmed.startsWith("http://") || trimmed.startsWith("https://")
        if (!hasHttpScheme) {
            if (trimmed.contains("://")) return null
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx >= 0) {
                val afterColon = trimmed.substring(colonIdx + 1).substringBefore("/")
                if (afterColon.isEmpty() || !afterColon.all { it.isDigit() }) {
                    return null
                }
            }
        }
        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringAfterLast("@")
            .substringBefore(":")
            .removePrefix("www.")
            .trimEnd('.')
        if (withoutScheme.isBlank() || withoutScheme.any { it.isWhitespace() }) return null
        return withoutScheme
    }

    fun hostsMatch(savedSite: String, currentDomain: String): Boolean {
        val a = extractHost(savedSite) ?: return false
        val b = extractHost(currentDomain) ?: return false
        if (a == b) return true
        return b.endsWith(".$a") || a.endsWith(".$b")
    }
}
