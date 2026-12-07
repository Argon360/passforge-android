package com.passforge.core.generators

import com.passforge.core.crypto.Base64Codec
import com.passforge.core.domain.SshKeyType
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey

enum class WordSeparator(val symbol: String, val label: String) {
    Hyphen("-", "Hyphen (-)"),
    Space(" ", "Space"),
    Period(".", "Period (.)"),
    Comma(",", "Comma (,)"),
    Underscore("_", "Underscore (_)"),
    Numbers("", "Numbers"),
    NumbersAndSymbols("", "Numbers & Symbols")
}

data class RandomPasswordOptions(
    val length: Int = 16,
    val includeUppercase: Boolean = true,
    val includeNumbers: Boolean = true,
    val includeSymbols: Boolean = true
)

data class PassphraseOptions(
    val wordCount: Int = 5,
    val separator: WordSeparator = WordSeparator.Hyphen,
    val capitalize: Boolean = true,
    val includeNumbers: Boolean = true
)

object PasswordGenerator {
    private val rng = SecureRandom()
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#\$%^&*-_=+?~"

    fun generateRandom(options: RandomPasswordOptions): String {
        val len = options.length.coerceIn(4, 128)
        val pools = mutableListOf(LOWER)
        val required = mutableListOf<Char>()
        required.add(LOWER[rng.nextInt(LOWER.length)])

        if (options.includeUppercase) {
            pools.add(UPPER)
            required.add(UPPER[rng.nextInt(UPPER.length)])
        }
        if (options.includeNumbers) {
            pools.add(DIGITS)
            required.add(DIGITS[rng.nextInt(DIGITS.length)])
        }
        if (options.includeSymbols) {
            pools.add(SYMBOLS)
            required.add(SYMBOLS[rng.nextInt(SYMBOLS.length)])
        }

        val allChars = pools.joinToString("")
        val chars = ArrayList<Char>(len)
        for (i in 0 until (len - required.size).coerceAtLeast(0)) {
            chars.add(allChars[rng.nextInt(allChars.length)])
        }
        chars.addAll(required.take(len))
        chars.shuffle(rng)
        return chars.joinToString("")
    }

    fun generatePassphrase(options: PassphraseOptions): String {
        val count = options.wordCount.coerceIn(3, 20)
        val words = (0 until count).map { idx ->
            val raw = WORDLIST[rng.nextInt(WORDLIST.size)]
            val styled = if (options.capitalize) raw.replaceFirstChar { it.uppercaseChar() } else raw
            if (options.includeNumbers && (idx == count - 1 || rng.nextInt(3) == 0)) {
                "$styled${rng.nextInt(10)}"
            } else {
                styled
            }
        }
        return when (options.separator) {
            WordSeparator.Numbers -> words.joinToString("") { w -> "$w${rng.nextInt(10)}" }.dropLast(1)
            WordSeparator.NumbersAndSymbols -> {
                val sepChars = listOf("!", "@", "#", "$", "%", "&", "*", "-")
                words.reduceIndexed { index, acc, w ->
                    if (index == 0) w else "$acc${rng.nextInt(10)}${sepChars[rng.nextInt(sepChars.size)]}$w"
                }
            }
            else -> words.joinToString(options.separator.symbol)
        }
    }

    private val WORDLIST = listOf(
        "acorn", "anchor", "apricot", "arctic", "atlas", "aurora", "autumn", "badge",
        "bamboo", "beacon", "breeze", "bridge", "bronze", "canyon", "cascade", "cedar",
        "cipher", "citadel", "clover", "cobalt", "comet", "compass", "copper", "coral",
        "cosmos", "crimson", "crystal", "cypress", "dawn", "delta", "desert", "diamond",
        "dolphin", "dragon", "drift", "eclipse", "emerald", "ember", "enigma", "equinox",
        "falcon", "feather", "fern", "fjord", "flame", "flint", "forest", "fortress",
        "fossil", "frost", "galaxy", "garnet", "geyser", "glacier", "granite", "griffin",
        "harbor", "harvest", "haven", "hazel", "helium", "horizon", "indigo", "iris",
        "island", "ivory", "jade", "jasmine", "juniper", "kayak", "kestrel", "keystone",
        "lagoon", "lantern", "laurel", "legend", "lemon", "lichen", "lighthouse", "lilac",
        "linden", "lotus", "lunar", "magnet", "maple", "marble", "meadow", "mercury",
        "meteor", "mirage", "monarch", "monsoon", "mosaic", "nebula", "nectar", "nimbus",
        "north", "oak", "oasis", "obsidian", "ocean", "olive", "onyx", "opal",
        "orbit", "orchid", "orion", "osprey", "otter", "oxygen", "paladin", "panther",
        "paradox", "pebble", "pelican", "pendulum", "pepper", "phantom", "phoenix", "pine",
        "pioneer", "planet", "platinum", "plume", "polar", "prairie", "prism", "pulsar",
        "quartz", "quiver", "radian", "rain", "raven", "redwood", "reef", "relic",
        "ridge", "ripple", "river", "rocket", "ruby", "saffron", "sage", "sapphire",
        "saturn", "scarlet", "sculpt", "sequoia", "shadow", "shield", "sierra", "signal",
        "silver", "skyline", "slate", "solstice", "sonar", "spark", "spruce", "starlight",
        "stellar", "stone", "storm", "stream", "summit", "sundial", "sunrise", "sunset",
        "talisman", "tangerine", "tempest", "terra", "thistle", "thunder", "timber", "titan",
        "topaz", "torch", "torrent", "trail", "treasure", "trident", "tundra", "turret",
        "twilight", "umbra", "unicorn", "valley", "vanguard", "vector", "velvet", "vertex",
        "vesper", "vibrant", "violet", "voyager", "walnut", "whisper", "wildwood", "willow",
        "wind", "winter", "wolf", "zenith", "zephyr", "zircon"
    )
}

object UsernameGenerator {
    private val rng = SecureRandom()
    private val ADJECTIVES = listOf(
        "swift", "silent", "bright", "calm", "bold", "clever", "cosmic", "crisp",
        "gentle", "golden", "keen", "lucid", "noble", "polar", "rapid", "solar",
        "steady", "vivid", "wild", "wise"
    )
    private val NOUNS = listOf(
        "falcon", "otter", "lynx", "cedar", "river", "beacon", "spark", "summit",
        "horizon", "comet", "badger", "kestrel", "prism", "harbor", "canyon", "orbit",
        "atlas", "cipher", "fern", "spruce"
    )

    fun generateUsername(includeNumber: Boolean = true, capitalize: Boolean = false): String {
        val adj = ADJECTIVES[rng.nextInt(ADJECTIVES.size)]
        val noun = NOUNS[rng.nextInt(NOUNS.size)]
        val a = if (capitalize) adj.replaceFirstChar { it.uppercaseChar() } else adj
        val n = if (capitalize) noun.replaceFirstChar { it.uppercaseChar() } else noun
        val suffix = if (includeNumber) "${10 + rng.nextInt(90)}" else ""
        return "$a.$n$suffix"
    }

    fun generateAliasEmail(prefixHint: String, domain: String): String {
        val cleanDomain = domain.trim().ifEmpty { "alias.local" }
        val cleanHint = prefixHint.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .take(16)
            .ifEmpty { "alias" }
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val randSuffix = (1..6).map { chars[rng.nextInt(chars.length)] }.joinToString("")
        return "$cleanHint.$randSuffix@$cleanDomain"
    }
}

data class GeneratedSshKeyPair(
    val keyType: SshKeyType,
    val publicKey: String,
    val privateKeyPem: String,
    val fingerprint: String
)

object SshKeyGenerator {
    fun generate(type: SshKeyType, comment: String = "passforge"): GeneratedSshKeyPair {
        return when (type) {
            SshKeyType.Ed25519 -> generateEd25519(comment)
            SshKeyType.Rsa2048 -> generateRsa(2048, type, comment)
            SshKeyType.Rsa4096 -> generateRsa(4096, type, comment)
        }
    }

    private fun generateEd25519(comment: String): GeneratedSshKeyPair {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()
        val pubParams = pair.public as Ed25519PublicKeyParameters
        val privParams = pair.private as Ed25519PrivateKeyParameters

        val pubBlob = OpenSSHPublicKeyUtil.encodePublicKey(pubParams)
        val pubStr = "ssh-ed25519 ${Base64Codec.encode(pubBlob)} $comment"

        val privBlob = OpenSSHPrivateKeyUtil.encodePrivateKey(privParams)
        val privPem = buildString {
            appendLine("-----BEGIN OPENSSH PRIVATE KEY-----")
            Base64Codec.encode(privBlob).chunked(70).forEach { appendLine(it) }
            append("-----END OPENSSH PRIVATE KEY-----")
        }

        val fp = sha256Fingerprint(pubBlob)
        return GeneratedSshKeyPair(SshKeyType.Ed25519, pubStr, privPem, fp)
    }

    private fun generateRsa(bits: Int, type: SshKeyType, comment: String): GeneratedSshKeyPair {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(bits, SecureRandom())
        val pair = kpg.generateKeyPair()
        val rsaPub = pair.public as RSAPublicKey

        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        writeSshString(dos, "ssh-rsa".encodeToByteArray())
        writeSshString(dos, rsaPub.publicExponent.toByteArray())
        writeSshString(dos, rsaPub.modulus.toByteArray())
        dos.flush()
        val pubBlob = baos.toByteArray()
        val pubStr = "ssh-rsa ${Base64Codec.encode(pubBlob)} $comment"

        val privPem = buildString {
            appendLine("-----BEGIN PRIVATE KEY-----")
            Base64Codec.encode(pair.private.encoded).chunked(64).forEach { appendLine(it) }
            append("-----END PRIVATE KEY-----")
        }

        val fp = sha256Fingerprint(pubBlob)
        return GeneratedSshKeyPair(type, pubStr, privPem, fp)
    }

    private fun writeSshString(out: DataOutputStream, bytes: ByteArray) {
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun sha256Fingerprint(pubBlob: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(pubBlob)
        val b64 = Base64Codec.encode(digest).trimEnd('=')
        return "SHA256:$b64"
    }
}
