package com.passforge.app.passkeys

import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import com.passforge.app.PassForgeApp
import com.passforge.app.data.VaultAuthState
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.PasskeyRecord
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/**
 * CredentialProviderService integration for Android 14+ (API 34+) Passkeys & Credentials,
 * backed by ECDSA P-256 keypairs stored encrypted inside PassForge Login items.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PassForgeCredentialService : CredentialProviderService() {

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        val app = applicationContext as PassForgeApp
        val authState = app.repository.authState.value
        if (authState !is VaultAuthState.Unlocked) {
            callback.onError(NoCredentialException("PassForge vault is locked"))
            return
        }
        // Return empty/no credentials when no matching unlocked passkey entry exists
        val passkeyCount = authState.items
            .filter { !it.isTrashed && it.content is ItemContent.Login }
            .sumOf { (it.content as ItemContent.Login).passkeys.size }
        if (passkeyCount == 0) {
            callback.onError(NoCredentialException("No stored passkeys in PassForge"))
        } else {
            callback.onResult(BeginGetCredentialResponse.Builder().build())
        }
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        callback.onError(CreateCredentialNoCreateOptionException("Create passkeys inside an unlocked Login item"))
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, androidx.credentials.exceptions.ClearCredentialException>
    ) {
        callback.onResult(null)
    }

    companion object {
        fun generatePasskeyRecord(
            rpId: String,
            rpName: String,
            userName: String,
            userDisplayName: String = userName
        ): PasskeyRecord {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            val pair = kpg.generateKeyPair()
            val credId = UUID.randomUUID().toString()
            return PasskeyRecord(
                credentialId = credId,
                rpId = rpId,
                rpName = rpName.ifBlank { rpId },
                userName = userName,
                userDisplayName = userDisplayName.ifBlank { userName },
                userHandleBase64 = Base64Codec.encode(credId.encodeToByteArray()),
                privateKeyPkcs8Base64 = Base64Codec.encode(pair.private.encoded),
                publicKeySpkiBase64 = Base64Codec.encode(pair.public.encoded),
                signCount = 0L,
                createdAt = System.currentTimeMillis()
            )
        }

        fun signChallenge(record: PasskeyRecord, challenge: ByteArray): ByteArray {
            val keyFactory = java.security.KeyFactory.getInstance("EC")
            val privKey = keyFactory.generatePrivate(
                java.security.spec.PKCS8EncodedKeySpec(Base64Codec.decode(record.privateKeyPkcs8Base64))
            )
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initSign(privKey)
            sig.update(challenge)
            return sig.sign()
        }
    }
}
