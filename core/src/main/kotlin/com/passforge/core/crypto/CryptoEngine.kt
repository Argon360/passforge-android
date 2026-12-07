package com.passforge.core.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BadAuthTagException(message: String, cause: Throwable? = null) : SecurityException(message, cause)

/**
 * Mutable 256-bit key container that can be explicitly wiped from memory when done.
 */
class EncryptionKey(private val raw: ByteArray) : AutoCloseable {
    init {
        require(raw.size == KEY_BYTES) { "Expected $KEY_BYTES-byte key, got ${raw.size}" }
    }

    fun bytes(): ByteArray = raw.copyOf()

    internal fun unsafeSecretKeySpec(): SecretKeySpec = SecretKeySpec(raw, "AES")

    fun clear() {
        raw.fill(0)
    }

    override fun close() = clear()

    companion object {
        const val KEY_BYTES = 32
        private val rng = SecureRandom()

        fun generate(): EncryptionKey {
            val bytes = ByteArray(KEY_BYTES)
            rng.nextBytes(bytes)
            return EncryptionKey(bytes)
        }
    }
}

object Base64Codec {
    fun encode(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
    fun decode(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)
}

/**
 * AES-256-GCM AEAD engine: 12-byte random IV prepended to ciphertext + 128-bit auth tag.
 */
object AesGcmCipher {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val rng = SecureRandom()

    fun encrypt(key: EncryptionKey, plaintext: ByteArray, tag: EncryptionTag? = null): ByteArray {
        val iv = ByteArray(IV_BYTES)
        rng.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key.unsafeSecretKeySpec(), GCMParameterSpec(TAG_BITS, iv))
        tag?.let { cipher.updateAAD(it.bytes) }
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(IV_BYTES + ciphertext.size).also { out ->
            System.arraycopy(iv, 0, out, 0, IV_BYTES)
            System.arraycopy(ciphertext, 0, out, IV_BYTES, ciphertext.size)
        }
    }

    fun decrypt(key: EncryptionKey, blob: ByteArray, tag: EncryptionTag? = null): ByteArray {
        require(blob.size >= IV_BYTES + 16) { "Ciphertext blob too short (${blob.size} bytes)" }
        val iv = blob.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key.unsafeSecretKeySpec(), GCMParameterSpec(TAG_BITS, iv))
        tag?.let { cipher.updateAAD(it.bytes) }
        return try {
            cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
        } catch (e: AEADBadTagException) {
            throw BadAuthTagException("AEAD authentication failed for tag=${tag?.label ?: "none"}", e)
        }
    }

    fun encryptString(key: EncryptionKey, plaintext: String, tag: EncryptionTag? = null): String =
        Base64Codec.encode(encrypt(key, plaintext.encodeToByteArray(), tag))

    fun decryptString(key: EncryptionKey, encodedBlob: String, tag: EncryptionTag? = null): String =
        decrypt(key, Base64Codec.decode(encodedBlob), tag).decodeToString()
}

data class KdfParams(
    val algorithm: String = ALGORITHM_ARGON2ID,
    val saltBase64: String,
    val iterations: Int = DEFAULT_ITERATIONS,
    val memoryKb: Int = DEFAULT_MEMORY_KB,
    val parallelism: Int = DEFAULT_PARALLELISM
) {
    companion object {
        const val ALGORITHM_ARGON2ID = "argon2id"
        const val ALGORITHM_PBKDF2 = "pbkdf2-sha256"
        const val DEFAULT_ITERATIONS = 3
        const val DEFAULT_MEMORY_KB = 65536 // 64 MiB
        const val DEFAULT_PARALLELISM = 1
        private val rng = SecureRandom()

        fun createDefault(
            iterations: Int = DEFAULT_ITERATIONS,
            memoryKb: Int = DEFAULT_MEMORY_KB,
            parallelism: Int = DEFAULT_PARALLELISM
        ): KdfParams {
            val salt = ByteArray(16)
            rng.nextBytes(salt)
            return KdfParams(
                algorithm = ALGORITHM_ARGON2ID,
                saltBase64 = Base64Codec.encode(salt),
                iterations = iterations,
                memoryKb = memoryKb,
                parallelism = parallelism
            )
        }
    }
}

object KeyDerivation {
    fun deriveMasterKey(password: CharArray, params: KdfParams): EncryptionKey {
        val salt = Base64Codec.decode(params.saltBase64)
        val passwordBytes = String(password).encodeToByteArray()
        return try {
            val out = ByteArray(EncryptionKey.KEY_BYTES)
            when (params.algorithm) {
                KdfParams.ALGORITHM_ARGON2ID -> {
                    val builder = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                        .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                        .withSalt(salt)
                        .withIterations(params.iterations)
                        .withMemoryAsKB(params.memoryKb)
                        .withParallelism(params.parallelism)
                    val generator = Argon2BytesGenerator()
                    generator.init(builder.build())
                    generator.generateBytes(passwordBytes, out)
                }

                KdfParams.ALGORITHM_PBKDF2 -> {
                    val spec = PBEKeySpec(password, salt, params.iterations.coerceAtLeast(100_000), EncryptionKey.KEY_BYTES * 8)
                    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    val derived = factory.generateSecret(spec).encoded
                    System.arraycopy(derived, 0, out, 0, EncryptionKey.KEY_BYTES)
                    derived.fill(0)
                    spec.clearPassword()
                }

                else -> error("Unsupported KDF algorithm: ${params.algorithm}")
            }
            EncryptionKey(out)
        } finally {
            passwordBytes.fill(0)
        }
    }

    /**
     * Derives a non-reversible verifier from the Master Key so password correctness
     * can be checked before attempting vault decryption.
     */
    fun computeKeyVerifier(masterKey: EncryptionKey): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("passforge-verifier-v1".encodeToByteArray())
        digest.update(masterKey.bytes())
        return Base64Codec.encode(digest.digest())
    }
}
