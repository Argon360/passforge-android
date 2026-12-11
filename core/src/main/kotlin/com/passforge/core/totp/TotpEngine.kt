package com.passforge.core.totp

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.Base64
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

    fun encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(((bytes.size * 8) + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                sb.append(ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            sb.append(ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return sb.toString()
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

    /**
     * Parses either a single otpauth:// / Base32 secret OR a Google Authenticator
     * `otpauth-migration://offline?data=...` protobuf payload containing one or more accounts.
     */
    fun parseOtpAuthOrMigration(rawInput: String): Result<List<TotpSpec>> = runCatching {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "TOTP QR payload cannot be empty" }
        if (trimmed.startsWith("otpauth-migration://", ignoreCase = true)) {
            val uri = URI(trimmed.replace(" ", "%20"))
            val dataParam = (uri.rawQuery ?: "")
                .split("&")
                .firstOrNull { it.startsWith("data=", ignoreCase = true) }
                ?.substringAfter('=')
                ?.let { URLDecoder.decode(it, "UTF-8") }
                ?: error("Missing migration data parameter")
            val rawBytes = Base64.getDecoder().decode(
                dataParam.replace(' ', '+').replace('-', '+').replace('_', '/')
            )
            val entries = decodeMigrationProtobuf(rawBytes)
            require(entries.isNotEmpty()) { "No TOTP accounts found in Google Authenticator QR" }
            entries
        } else {
            listOf(parseInput(trimmed).getOrThrow())
        }
    }

    private fun decodeMigrationProtobuf(payload: ByteArray): List<TotpSpec> {
        val results = mutableListOf<TotpSpec>()
        var idx = 0
        while (idx < payload.size) {
            val (tag, next) = readVarint(payload, idx)
            idx = next
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val (len, start) = readVarint(payload, idx)
                    if (len < 0 || start > payload.size) break
                    val safeLen = len.coerceAtMost((payload.size - start).toLong()).toInt()
                    val end = start + safeLen
                    parseOtpParametersMessage(payload.copyOfRange(start, end))?.let(results::add)
                    idx = end
                }
                else -> idx = skipProtoField(payload, idx, wireType)
            }
        }
        return results
    }

    private fun parseOtpParametersMessage(msg: ByteArray): TotpSpec? {
        var secret = ByteArray(0)
        var name = ""
        var issuer = ""
        var algorithm = TotpAlgorithm.SHA1
        var digits = 6
        var isTotp = true
        var idx = 0
        while (idx < msg.size) {
            val (tag, next) = readVarint(msg, idx)
            idx = next
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07).toInt()
            when {
                fieldNumber == 1 && wireType == 2 -> {
                    val (len, start) = readVarint(msg, idx)
                    if (len < 0 || start > msg.size) break
                    val end = start + len.coerceAtMost((msg.size - start).toLong()).toInt()
                    secret = msg.copyOfRange(start, end)
                    idx = end
                }
                fieldNumber == 2 && wireType == 2 -> {
                    val (len, start) = readVarint(msg, idx)
                    if (len < 0 || start > msg.size) break
                    val end = start + len.coerceAtMost((msg.size - start).toLong()).toInt()
                    name = msg.copyOfRange(start, end).decodeToString()
                    idx = end
                }
                fieldNumber == 3 && wireType == 2 -> {
                    val (len, start) = readVarint(msg, idx)
                    if (len < 0 || start > msg.size) break
                    val end = start + len.coerceAtMost((msg.size - start).toLong()).toInt()
                    issuer = msg.copyOfRange(start, end).decodeToString()
                    idx = end
                }
                fieldNumber == 4 && wireType == 0 -> {
                    val (v, n) = readVarint(msg, idx)
                    algorithm = when (v.toInt()) {
                        2 -> TotpAlgorithm.SHA256
                        3 -> TotpAlgorithm.SHA512
                        else -> TotpAlgorithm.SHA1
                    }
                    idx = n
                }
                fieldNumber == 5 && wireType == 0 -> {
                    val (v, n) = readVarint(msg, idx)
                    digits = if (v.toInt() == 2) 8 else 6
                    idx = n
                }
                fieldNumber == 6 && wireType == 0 -> {
                    val (v, n) = readVarint(msg, idx)
                    isTotp = v.toInt() != 1 // 1 = HOTP, 2 = TOTP
                    idx = n
                }
                else -> idx = skipProtoField(msg, idx, wireType)
            }
        }
        if (!isTotp || secret.isEmpty()) return null
        val b32 = Base32Codec.encode(secret)
        return TotpSpec(
            secretBase32 = b32,
            label = name,
            issuer = issuer,
            algorithm = algorithm,
            digits = digits,
            periodSeconds = 30
        )
    }

    private fun readVarint(data: ByteArray, offset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var i = offset
        while (i < data.size && shift < 64) {
            val b = data[i++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to i
            shift += 7
        }
        return result to i
    }

    private fun skipProtoField(data: ByteArray, offset: Int, wireType: Int): Int = when (wireType) {
        0 -> readVarint(data, offset).second
        1 -> (offset + 8).coerceAtMost(data.size)
        2 -> {
            val (len, start) = readVarint(data, offset)
            (start + len.toInt()).coerceAtMost(data.size)
        }
        5 -> (offset + 4).coerceAtMost(data.size)
        else -> data.size
    }
}
