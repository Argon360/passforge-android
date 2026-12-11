package com.passforge.core.passkeys

import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.crypto.asArr
import com.passforge.core.crypto.asObj
import com.passforge.core.crypto.str
import com.passforge.core.domain.PasskeyRecord
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

data class ParsedPasskeyCreateRequest(
    val rpId: String,
    val rpName: String,
    val userName: String,
    val userDisplayName: String,
    val userIdBase64Url: String,
    val challengeBase64Url: String
)

data class ParsedPasskeyGetRequest(
    val rpId: String,
    val challengeBase64Url: String,
    val allowedCredentialIds: Set<String>
)

/**
 * WebAuthn Level 2 & RFC 8152 COSE ES256 (ECDSA P-256) credential encoder/signer
 * used by Android 14+ CredentialProviderService and in-app passkey items.
 */
object WebAuthnCodec {

    private val PASSFORGE_AAGUID = ByteArray(16) { idx -> (0x50 + idx).toByte() }

    fun b64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun b64UrlDecode(encoded: String): ByteArray =
        Base64.getUrlDecoder().decode(encoded)

    fun parseCreateRequestJson(requestJson: String): ParsedPasskeyCreateRequest {
        val root = PassForgeJson.parseToJsonElement(requestJson).asObj() ?: error("Invalid WebAuthn create JSON")
        val rp = root["rp"].asObj() ?: JsonObject(emptyMap())
        val user = root["user"].asObj() ?: JsonObject(emptyMap())
        val rpId = rp["id"].str().orEmpty()
        val rpName = rp["name"].str().orEmpty().ifBlank { rpId }
        val userName = user["name"].str().orEmpty()
        val display = user["displayName"].str().orEmpty().ifBlank { userName }
        val userId = user["id"].str().orEmpty()
        val challenge = root["challenge"].str().orEmpty()
        return ParsedPasskeyCreateRequest(rpId, rpName, userName, display, userId, challenge)
    }

    fun parseGetRequestJson(requestJson: String): ParsedPasskeyGetRequest {
        val root = PassForgeJson.parseToJsonElement(requestJson).asObj() ?: error("Invalid WebAuthn get JSON")
        val rpId = root["rpId"].str().orEmpty()
        val challenge = root["challenge"].str().orEmpty()
        val allowed = root["allowCredentials"].asArr()
            ?.mapNotNull { it.asObj()?.get("id").str() }
            ?.toSet()
            .orEmpty()
        return ParsedPasskeyGetRequest(rpId, challenge, allowed)
    }

    /**
     * Generates an ECDSA P-256 passkey and builds a compliant WebAuthn registration
     * response JSON (`response.attestationObject`, `clientDataJSON`, `authenticatorData`, `publicKey`).
     */
    fun createRegistration(
        req: ParsedPasskeyCreateRequest,
        origin: String,
        callingPackageName: String? = null,
        clientDataHashOverride: ByteArray? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<PasskeyRecord, String> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val pair = kpg.generateKeyPair()

        val credIdBytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val credIdB64Url = b64UrlEncode(credIdBytes)

        val record = PasskeyRecord(
            credentialId = credIdB64Url,
            rpId = req.rpId,
            rpName = req.rpName.ifBlank { req.rpId },
            userName = req.userName,
            userDisplayName = req.userDisplayName.ifBlank { req.userName },
            userHandleBase64 = req.userIdBase64Url.ifBlank { b64UrlEncode(req.userName.encodeToByteArray()) },
            privateKeyPkcs8Base64 = Base64Codec.encode(pair.private.encoded),
            publicKeySpkiBase64 = Base64Codec.encode(pair.public.encoded),
            signCount = 0L,
            createdAt = nowMillis
        )

        val ecPub = pair.public as ECPublicKey
        val cosePublicKey = encodeCoseEc2PublicKey(ecPub)
        val authData = buildRegistrationAuthData(req.rpId, credIdBytes, cosePublicKey, signCount = 0L)
        val attestationObject = encodeAttestationNoneCbor(authData)

        val clientDataBytes = if (clientDataHashOverride == null) {
            buildClientDataJson(
                type = "webauthn.create",
                challenge = req.challengeBase64Url,
                origin = origin,
                callingPackageName = callingPackageName
            ).encodeToByteArray()
        } else null

        val responseJson = buildJsonObject {
            put("id", credIdB64Url)
            put("rawId", credIdB64Url)
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            put(
                "response",
                buildJsonObject {
                    if (clientDataBytes != null) {
                        put("clientDataJSON", b64UrlEncode(clientDataBytes))
                    } else {
                        put("clientDataJSON", "")
                    }
                    put("attestationObject", b64UrlEncode(attestationObject))
                    put("authenticatorData", b64UrlEncode(authData))
                    put("publicKey", b64UrlEncode(pair.public.encoded))
                    put("publicKeyAlgorithm", -7)
                    put("transports", buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("internal"))
                        add(kotlinx.serialization.json.JsonPrimitive("hybrid"))
                    })
                }
            )
        }.toString()

        return record to responseJson
    }

    /**
     * Signs a WebAuthn `get` challenge using [record] and builds the WebAuthn
     * authentication response JSON plus the updated [PasskeyRecord] with incremented `signCount`.
     */
    fun createAssertion(
        record: PasskeyRecord,
        challengeBase64Url: String,
        origin: String,
        callingPackageName: String? = null,
        clientDataHashOverride: ByteArray? = null
    ): Pair<PasskeyRecord, String> {
        val nextCount = record.signCount + 1L
        val authData = buildAssertionAuthData(record.rpId, nextCount)
        val clientDataBytes = if (clientDataHashOverride == null) {
            buildClientDataJson(
                type = "webauthn.get",
                challenge = challengeBase64Url,
                origin = origin,
                callingPackageName = callingPackageName
            ).encodeToByteArray()
        } else null

        val clientDataHash = clientDataHashOverride
            ?: MessageDigest.getInstance("SHA-256").digest(clientDataBytes!!)

        val signedBytes = ByteArray(authData.size + clientDataHash.size).apply {
            System.arraycopy(authData, 0, this, 0, authData.size)
            System.arraycopy(clientDataHash, 0, this, authData.size, clientDataHash.size)
        }

        val keyFactory = KeyFactory.getInstance("EC")
        val privKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(Base64Codec.decode(record.privateKeyPkcs8Base64)))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(privKey)
        sig.update(signedBytes)
        val derSig = sig.sign()

        val credId = record.credentialId
        val responseJson = buildJsonObject {
            put("id", credId)
            put("rawId", credId)
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            put(
                "response",
                buildJsonObject {
                    put("clientDataJSON", if (clientDataBytes != null) b64UrlEncode(clientDataBytes) else "")
                    put("authenticatorData", b64UrlEncode(authData))
                    put("signature", b64UrlEncode(derSig))
                    if (record.userHandleBase64.isNotBlank()) {
                        put("userHandle", record.userHandleBase64)
                    }
                }
            )
        }.toString()

        return record.copy(signCount = nextCount) to responseJson
    }

    fun verifyAssertionSignature(
        publicKeySpkiBase64: String,
        authenticatorData: ByteArray,
        clientDataHash: ByteArray,
        derSignature: ByteArray
    ): Boolean {
        val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64Codec.decode(publicKeySpkiBase64)))
        val signedBytes = ByteArray(authenticatorData.size + clientDataHash.size).apply {
            System.arraycopy(authenticatorData, 0, this, 0, authenticatorData.size)
            System.arraycopy(clientDataHash, 0, this, authenticatorData.size, clientDataHash.size)
        }
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initVerify(pubKey)
        sig.update(signedBytes)
        return sig.verify(derSignature)
    }

    fun generatePasskeyRecord(
        rpId: String,
        rpName: String,
        userName: String,
        userDisplayName: String = userName,
        nowMillis: Long = System.currentTimeMillis()
    ): PasskeyRecord {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val pair = kpg.generateKeyPair()
        val random = java.security.SecureRandom()
        val credBytes = ByteArray(32).also { random.nextBytes(it) }
        val userHandleBytes = ByteArray(32).also { random.nextBytes(it) }
        return PasskeyRecord(
            credentialId = b64UrlEncode(credBytes),
            rpId = rpId,
            rpName = rpName.ifBlank { rpId },
            userName = userName,
            userDisplayName = userDisplayName.ifBlank { userName },
            userHandleBase64 = b64UrlEncode(userHandleBytes),
            privateKeyPkcs8Base64 = Base64Codec.encode(pair.private.encoded),
            publicKeySpkiBase64 = Base64Codec.encode(pair.public.encoded),
            signCount = 0L,
            createdAt = nowMillis
        )
    }

    fun signChallenge(record: PasskeyRecord, challenge: ByteArray): ByteArray {
        val keyFactory = KeyFactory.getInstance("EC")
        val privKey = keyFactory.generatePrivate(
            PKCS8EncodedKeySpec(Base64Codec.decode(record.privateKeyPkcs8Base64))
        )
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(privKey)
        sig.update(challenge)
        return sig.sign()
    }

    private fun buildClientDataJson(
        type: String,
        challenge: String,
        origin: String,
        callingPackageName: String?
    ): String = buildJsonObject {
        put("type", type)
        put("challenge", challenge)
        put("origin", origin)
        put("crossOrigin", false)
        if (!callingPackageName.isNullOrBlank()) {
            put("androidPackageName", callingPackageName)
        }
    }.toString()

    private fun buildAssertionAuthData(rpId: String, signCount: Long): ByteArray {
        val rpHash = MessageDigest.getInstance("SHA-256").digest(rpId.encodeToByteArray())
        val out = ByteBuffer.allocate(32 + 1 + 4)
        out.put(rpHash)
        out.put(0x1D.toByte()) // UP | UV | BE | BS
        out.putInt(signCount.toInt())
        return out.array()
    }

    private fun buildRegistrationAuthData(
        rpId: String,
        credIdBytes: ByteArray,
        cosePublicKey: ByteArray,
        signCount: Long
    ): ByteArray {
        val rpHash = MessageDigest.getInstance("SHA-256").digest(rpId.encodeToByteArray())
        val out = ByteArrayOutputStream()
        out.write(rpHash)
        out.write(0x5D) // UP | UV | BE | BS | AT (attested credential data present)
        out.write(ByteBuffer.allocate(4).putInt(signCount.toInt()).array())
        out.write(PASSFORGE_AAGUID)
        out.write((credIdBytes.size ushr 8) and 0xFF)
        out.write(credIdBytes.size and 0xFF)
        out.write(credIdBytes)
        out.write(cosePublicKey)
        return out.toByteArray()
    }

    /**
     * Encodes an EC2 P-256 COSE key map `{1: 2, 3: -7, -1: 1, -2: x32, -3: y32}`.
     */
    private fun encodeCoseEc2PublicKey(pub: ECPublicKey): ByteArray {
        val x = toUnsigned32Bytes(pub.w.affineX.toByteArray())
        val y = toUnsigned32Bytes(pub.w.affineY.toByteArray())
        val out = ByteArrayOutputStream()
        out.write(0xA5) // CBOR map of 5 pairs
        // 1: 2 (kty = EC2)
        writeCborInt(out, 1); writeCborInt(out, 2)
        // 3: -7 (alg = ES256)
        writeCborInt(out, 3); writeCborInt(out, -7)
        // -1: 1 (crv = P-256)
        writeCborInt(out, -1); writeCborInt(out, 1)
        // -2: x
        writeCborInt(out, -2); writeCborBytes(out, x)
        // -3: y
        writeCborInt(out, -3); writeCborBytes(out, y)
        return out.toByteArray()
    }

    /**
     * Encodes WebAuthn `none` attestationObject CBOR map `{"fmt":"none","attStmt":{},"authData":<bytes>}`.
     */
    private fun encodeAttestationNoneCbor(authData: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xA3) // CBOR map of 3 pairs
        writeCborText(out, "fmt"); writeCborText(out, "none")
        writeCborText(out, "attStmt"); out.write(0xA0) // empty map
        writeCborText(out, "authData"); writeCborBytes(out, authData)
        return out.toByteArray()
    }

    private fun toUnsigned32Bytes(bigIntBytes: ByteArray): ByteArray {
        val out = ByteArray(32)
        if (bigIntBytes.size >= 32) {
            System.arraycopy(bigIntBytes, bigIntBytes.size - 32, out, 0, 32)
        } else {
            System.arraycopy(bigIntBytes, 0, out, 32 - bigIntBytes.size, bigIntBytes.size)
        }
        return out
    }

    private fun writeCborInt(out: ByteArrayOutputStream, value: Int) {
        if (value >= 0) {
            writeCborHeader(out, 0, value)
        } else {
            writeCborHeader(out, 1, -1 - value)
        }
    }

    private fun writeCborBytes(out: ByteArrayOutputStream, bytes: ByteArray) {
        writeCborHeader(out, 2, bytes.size)
        out.write(bytes)
    }

    private fun writeCborText(out: ByteArrayOutputStream, text: String) {
        val bytes = text.encodeToByteArray()
        writeCborHeader(out, 3, bytes.size)
        out.write(bytes)
    }

    private fun writeCborHeader(out: ByteArrayOutputStream, majorType: Int, length: Int) {
        val prefix = majorType shl 5
        when {
            length < 24 -> out.write(prefix or length)
            length < 256 -> {
                out.write(prefix or 24)
                out.write(length)
            }
            length < 65536 -> {
                out.write(prefix or 25)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
            else -> {
                out.write(prefix or 26)
                out.write(ByteBuffer.allocate(4).putInt(length).array())
            }
        }
    }
}
