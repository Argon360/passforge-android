package com.passforge.core.security

import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.SecurityCheckExclusion
import com.passforge.core.domain.VaultItem
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlin.math.log2

enum class PasswordScore {
    Strong,
    Weak,
    Vulnerable
}

data class SecurityReport(
    val weakItems: List<VaultItem>,
    val vulnerableItems: List<VaultItem>,
    val reusedGroups: List<List<VaultItem>>,
    val missing2faItems: List<VaultItem>,
    val excludedItems: List<VaultItem>
) {
    val insecureCount: Int get() = weakItems.size + vulnerableItems.size
    val reusedCount: Int get() = reusedGroups.sumOf { it.size }
}

object PasswordStrengthAnalyzer {
    private val COMMON_PASSWORDS = setOf(
        "123456", "password", "12345678", "qwerty", "123456789", "12345", "1234",
        "111111", "1234567", "dragon", "123123", "baseball", "abc123", "football",
        "monkey", "letmein", "shadow", "master", "666666", "qwertyuiop", "123321",
        "mustang", "1234567890", "michael", "654321", "superman", "1qaz2wsx", "7777777",
        "admin", "welcome", "iloveyou", "passw0rd", "password1", "qwerty123"
    )

    fun estimateEntropyBits(password: String): Double {
        if (password.isEmpty()) return 0.0
        var pool = 0
        if (password.any { it in 'a'..'z' }) pool += 26
        if (password.any { it in 'A'..'Z' }) pool += 26
        if (password.any { it in '0'..'9' }) pool += 10
        if (password.any { !it.isLetterOrDigit() }) pool += 32
        if (pool == 0) pool = 26
        return password.length * log2(pool.toDouble())
    }

    fun score(password: String): PasswordScore {
        if (password.isBlank()) return PasswordScore.Vulnerable
        val normalized = password.lowercase()
        if (normalized in COMMON_PASSWORDS || password.length < 8) {
            return PasswordScore.Vulnerable
        }
        val entropy = estimateEntropyBits(password)
        val hasSequential = hasRunOrSequence(normalized)
        return when {
            entropy < 40.0 || (hasSequential && password.length < 12) -> PasswordScore.Vulnerable
            entropy < 60.0 -> PasswordScore.Weak
            else -> PasswordScore.Strong
        }
    }

    private fun hasRunOrSequence(s: String): Boolean {
        if (s.length < 4) return false
        var sameRun = 1
        var ascRun = 1
        var descRun = 1
        for (i in 1 until s.length) {
            sameRun = if (s[i] == s[i - 1]) sameRun + 1 else 1
            ascRun = if (s[i].code == s[i - 1].code + 1) ascRun + 1 else 1
            descRun = if (s[i].code == s[i - 1].code - 1) descRun + 1 else 1
            if (sameRun >= 4 || ascRun >= 4 || descRun >= 4) return true
        }
        return false
    }
}

object SecurityAnalyzer {
    fun analyze(items: List<VaultItem>): SecurityReport {
        val activeLogins = items.filter { !it.isTrashed && it.content is ItemContent.Login }

        val weak = mutableListOf<VaultItem>()
        val vulnerable = mutableListOf<VaultItem>()
        val missing2fa = mutableListOf<VaultItem>()
        val passwordBuckets = linkedMapOf<String, MutableList<VaultItem>>()

        for (item in activeLogins) {
            val login = item.content as ItemContent.Login

            if (SecurityCheckExclusion.SkipWeakPassword !in item.exclusions && login.password.isNotBlank()) {
                when (PasswordStrengthAnalyzer.score(login.password)) {
                    PasswordScore.Vulnerable -> vulnerable.add(item)
                    PasswordScore.Weak -> weak.add(item)
                    PasswordScore.Strong -> Unit
                }
            }

            if (SecurityCheckExclusion.SkipReusedPassword !in item.exclusions && login.password.isNotBlank()) {
                passwordBuckets.getOrPut(login.password) { mutableListOf() }.add(item)
            }

            if (SecurityCheckExclusion.SkipMissing2fa !in item.exclusions) {
                val hasTotp = login.totpUri.isNotBlank() ||
                    login.customFields.any { it.type == CustomFieldType.Totp && it.textValue.isNotBlank() }
                val hasPasskey = login.passkeys.isNotEmpty()
                if (!hasTotp && !hasPasskey) {
                    missing2fa.add(item)
                }
            }
        }

        val reusedGroups = passwordBuckets.values.filter { it.size > 1 }
        val excluded = activeLogins.filter { it.exclusions.isNotEmpty() }

        return SecurityReport(
            weakItems = weak,
            vulnerableItems = vulnerable,
            reusedGroups = reusedGroups,
            missing2faItems = missing2fa,
            excludedItems = excluded
        )
    }

    /**
     * K-anonymity breach check against HaveIBeenPwned Passwords range API.
     * Only the first 5 hex characters of the SHA-1 hash are sent over HTTPS.
     */
    fun checkPasswordPwnedCount(
        password: String,
        rangeBaseUrl: String = "https://api.pwnedpasswords.com/range"
    ): Result<Int> = runCatching {
        if (password.isBlank()) return@runCatching 0
        val sha1Hex = MessageDigest.getInstance("SHA-1")
            .digest(password.encodeToByteArray())
            .joinToString("") { "%02X".format(it) }
        val prefix = sha1Hex.substring(0, 5)
        val suffix = sha1Hex.substring(5)

        val base = rangeBaseUrl.trimEnd('/')
        val url = URI("$base/$prefix").toURL()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Add-Padding", "true")
            setRequestProperty("User-Agent", "PassForge-Android")
        }
        try {
            val code = conn.responseCode
            require(code in 200..299) { "HIBP API returned HTTP $code" }
            val body = conn.inputStream.bufferedReader().readText()
            parseHibpRangeResponse(body, suffix)
        } finally {
            conn.disconnect()
        }
    }

    fun parseHibpRangeResponse(responseBody: String, expectedSuffix: String): Int {
        for (line in responseBody.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val candidateSuffix = line.substring(0, idx).trim()
            if (candidateSuffix.equals(expectedSuffix, ignoreCase = true)) {
                return line.substring(idx + 1).trim().toIntOrNull() ?: 1
            }
        }
        return 0
    }
}
