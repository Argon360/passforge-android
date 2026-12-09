package com.passforge.core.totp

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class TotpAlgorithm(val hmacName: String, val uriLabel: String) {
    SHA1("HmacSHA1", "SHA1"),
    SHA256("HmacSHA256", "SHA256"),
    SHA512("HmacSHA512", "SHA512");

    companion object {
        fun parse(value: String?): TotpAlgorithm = when (value?.uppercase()) {
            "SHA256" -> SHA256
            "SHA512" -> SHA512
            else -> SHA1
        }
    }
}

data class TotpSpec(
    val secretBase32: String,
    val label: String = "",
    val issuer: String = "",
    val algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
    val digits: Int = 6,
    val periodSeconds: Int = 30
) {
    fun toOtpAuthUri(): String {
        val encodedLabel = URLEncoder.encode(
            if (issuer.isNotBlank() && label.isNotBlank()) "$issuer:$label" else label.ifBlank { issuer.ifBlank { "Account" } },
            "UTF-8"
        ).replace("+", "%20")
        val params = buildList {
            add("secret=${secretBase32.uppercase().replace(" ", "")}")
            if (issuer.isNotBlank()) add("issuer=${URLEncoder.encode(issuer, "UTF-8").replace("+", "%20")}")
            if (algorithm != TotpAlgorithm.SHA1) add("algorithm=${algorithm.uriLabel}")
            if (digits != 6) add("digits=$digits")
            if (periodSeconds != 30) add("period=$periodSeconds")
        }.joinToString("&")
        return "otpauth://totp/$encodedLabel?$params"
    }
}

data class TotpCode(
    val code: String,
    val remainingSeconds: Int,
    val periodSeconds: Int,
    val progress: Float
)

object Base32Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun decode(input: String): ByteArray {
        val cleaned = input.uppercase().filter { it in ALPHABET }
        if (cleaned.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>((cleaned.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        for (ch in cleaned) {
            val val5 = ALPHABET.indexOf(ch)
            buffer = (buffer shl 5) or val5
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.add(((buffer ushr bitsLeft) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    fun isValid(input: String): Boolean {
        val cleaned = input.trim().replace(" ", "").replace("=", "").uppercase()
        return cleaned.isNotEmpty() && cleaned.all { it in ALPHABET }
    }
}

object TotpEngine {

    fun parseInput(rawInput: String): Result<TotpSpec> = runCatching {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "TOTP secret or URI cannot be empty" }
        if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
            val safeUri = trimmed.replace(" ", "%20")
            val uri = URI(safeUri)
            require(uri.host.equals("totp", ignoreCase = true)) { "Only otpauth://totp URIs are supported" }
            val queryParams = (uri.rawQuery ?: "")
                .split("&")
                .filter { it.contains("=") }
                .associate { pair ->
                    val idx = pair.indexOf('=')
                    val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase()
                    val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    k to v
                }
            val secret = queryParams["secret"]?.replace(" ", "")?.uppercase()
                ?: error("Missing secret parameter in otpauth URI")
            require(Base32Codec.isValid(secret)) { "Invalid Base32 secret" }
            val pathLabel = uri.path?.trimStart('/')?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
            val issuer = queryParams["issuer"].orEmpty()
            val digits = queryParams["digits"]?.toIntOrNull()?.takeIf { it in 4..9 } ?: 6
            val period = queryParams["period"]?.toIntOrNull()?.takeIf { it in 5..300 } ?: 30
            val algorithm = TotpAlgorithm.parse(queryParams["algorithm"])
            TotpSpec(
                secretBase32 = secret,
                label = pathLabel,
                issuer = issuer,
                algorithm = algorithm,
                digits = digits,
                periodSeconds = period
            )
        } else {
            val normalized = trimmed.replace(" ", "").replace("=", "").uppercase()
            require(Base32Codec.isValid(normalized)) { "Invalid Base32 secret" }
            TotpSpec(secretBase32 = normalized)
        }
    }

    fun generateCode(rawInput: String, epochSeconds: Long = System.currentTimeMillis() / 1000L): Result<TotpCode> =
        parseInput(rawInput).map { spec -> generateCode(spec, epochSeconds) }

    fun generateCode(spec: TotpSpec, epochSeconds: Long = System.currentTimeMillis() / 1000L): TotpCode {
        val secretBytes = Base32Codec.decode(spec.secretBase32)
        require(secretBytes.isNotEmpty()) { "Empty TOTP secret" }

        val counter = Math.floorDiv(epochSeconds, spec.periodSeconds.toLong())
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()

        val mac = Mac.getInstance(spec.algorithm.hmacName)
        mac.init(SecretKeySpec(secretBytes, spec.algorithm.hmacName))
        val hmac = mac.doFinal(counterBytes)

        val offset = hmac.last().toInt() and 0x0F
        val binary = ((hmac[offset].toInt() and 0x7F) shl 24) or
            ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
            ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
            (hmac[offset + 3].toInt() and 0xFF)

        var modulus = 1L
        repeat(spec.digits.coerceIn(4, 9)) { modulus *= 10L }
        val otp = (binary.toLong() % modulus).toString().padStart(spec.digits.coerceIn(4, 9), '0')
        val elapsedInPeriod = Math.floorMod(epochSeconds, spec.periodSeconds.toLong()).toInt()
        val remaining = spec.periodSeconds - elapsedInPeriod
        val progress = remaining.toFloat() / spec.periodSeconds.toFloat()

        return TotpCode(
            code = otp,
            remainingSeconds = remaining,
            periodSeconds = spec.periodSeconds,
            progress = progress
        )
    }
}
