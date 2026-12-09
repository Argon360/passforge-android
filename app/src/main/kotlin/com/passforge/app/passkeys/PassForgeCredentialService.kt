package com.passforge.app.passkeys

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePasswordCredentialRequest
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.passforge.app.PassForgeApp
import com.passforge.app.data.VaultAuthState
import com.passforge.app.data.VaultRepository
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.DomainMatcher
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.PasskeyRecord
import com.passforge.core.passkeys.WebAuthnCodec
import kotlinx.coroutines.runBlocking
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * CredentialProviderService integration for Android 14+ (API 34+) Passkeys & Passwords.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PassForgeCredentialService : CredentialProviderService() {

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        val app = applicationContext as PassForgeApp
        val repo = app.repository
        runBlocking { repo.ensureInitialized() }

        val authState = repo.authState.value
        if (authState !is VaultAuthState.Unlocked) {
            val unlockIntent = Intent(this, PasskeyProviderActivity::class.java).apply {
                putExtra(PasskeyProviderActivity.EXTRA_ACTION, PasskeyProviderActivity.ACTION_AUTH_GET)
            }
            val pi = PendingIntent.getActivity(
                this,
                5001,
                unlockIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val response = BeginGetCredentialResponse.Builder()
                .addAuthenticationAction(AuthenticationAction.Builder("Unlock PassForge", pi).build())
                .build()
            callback.onResult(response)
            return
        }

        val callingPkg = request.callingAppInfo?.packageName
        val callingOrigin = runCatching { request.callingAppInfo?.getOrigin("") }.getOrNull()
        val callingDomain = extractHost(callingOrigin)

        val entries = buildCredentialEntries(this, repo, authState, request, callingPkg, callingDomain)
        if (entries.isEmpty()) {
            callback.onError(NoCredentialException("No matching credentials in PassForge"))
        } else {
            callback.onResult(BeginGetCredentialResponse.Builder().setCredentialEntries(entries).build())
        }
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        val app = applicationContext as PassForgeApp
        val repo = app.repository
        runBlocking { repo.ensureInitialized() }

        val createIntent = Intent(this, PasskeyProviderActivity::class.java).apply {
            putExtra(PasskeyProviderActivity.EXTRA_ACTION, PasskeyProviderActivity.ACTION_CREATE)
        }
        val pi = PendingIntent.getActivity(
            this,
            5002,
            createIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val entryTitle = when (request) {
            is BeginCreatePublicKeyCredentialRequest -> "PassForge Passkey"
            is BeginCreatePasswordCredentialRequest -> "PassForge Password"
            else -> {
                callback.onError(CreateCredentialNoCreateOptionException("Unsupported credential type"))
                return
            }
        }

        val unlocked = repo.authState.value as? VaultAuthState.Unlocked
        val pwCount = unlocked?.items?.count { !it.isTrashed && it.content is ItemContent.Login } ?: 0
        val pkCount = unlocked?.items
            ?.filter { !it.isTrashed && it.content is ItemContent.Login }
            ?.sumOf { (it.content as ItemContent.Login).passkeys.size } ?: 0

        val description = if (unlocked != null) {
            when (request) {
                is BeginCreatePublicKeyCredentialRequest -> {
                    val rpName = runCatching {
                        WebAuthnCodec.parseCreateRequestJson(request.requestJson).rpName
                    }.getOrDefault("PassForge")
                    "Save passkey for $rpName locally"
                }
                else -> "Save login in your encrypted vault"
            }
        } else {
            "Unlock PassForge to save"
        }

        val createEntry = CreateEntry.Builder("PassForge", pi)
            .setDescription("$entryTitle • $description")
            .setPasswordCredentialCount(pwCount)
            .setPublicKeyCredentialCount(pkCount)
            .build()

        callback.onResult(
            BeginCreateCredentialResponse.Builder()
                .addCreateEntry(createEntry)
                .build()
        )
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, androidx.credentials.exceptions.ClearCredentialException>
    ) {
        callback.onResult(null)
    }

    companion object {
        internal fun buildCredentialEntries(
            context: android.content.Context,
            repo: VaultRepository,
            unlocked: VaultAuthState.Unlocked,
            request: BeginGetCredentialRequest,
            callingPkg: String?,
            callingDomain: String?
        ): List<CredentialEntry> {
            val entries = mutableListOf<CredentialEntry>()
            var reqCode = 6000

            request.beginGetCredentialOptions.forEach { option ->
                when (option) {
                    is BeginGetPublicKeyCredentialOption -> {
                        val parsed = runCatching {
                            WebAuthnCodec.parseGetRequestJson(option.requestJson)
                        }.getOrNull()
                        val rpId = parsed?.rpId?.ifBlank { callingDomain.orEmpty() } ?: callingDomain.orEmpty()
                        val matches = repo.findPasskeyMatches(rpId, parsed?.allowedCredentialIds.orEmpty())
                        matches.take(8).forEach { (item, pk) ->
                            val intent = Intent(context, PasskeyProviderActivity::class.java).apply {
                                putExtra(PasskeyProviderActivity.EXTRA_ACTION, PasskeyProviderActivity.ACTION_GET_PASSKEY)
                                putExtra(PasskeyProviderActivity.EXTRA_ITEM_ID, item.id)
                                putExtra(PasskeyProviderActivity.EXTRA_CREDENTIAL_ID, pk.credentialId)
                            }
                            val pi = PendingIntent.getActivity(
                                context,
                                reqCode++,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                            )
                            val userLabel = pk.userName.ifBlank { pk.userDisplayName }.ifBlank { item.title }
                            entries.add(
                                PublicKeyCredentialEntry.Builder(context, userLabel, pi, option)
                                    .setDisplayName("${pk.rpName.ifBlank { pk.rpId }} (PassForge)")
                                    .build()
                            )
                        }
                    }

                    is BeginGetPasswordOption -> {
                        val matches = repo.findAutofillMatches(callingPkg, callingDomain)
                        val allowed = option.allowedUserIds
                        matches.filter { item ->
                            val login = item.content as ItemContent.Login
                            val user = login.email.ifBlank { login.username }
                            allowed.isEmpty() || user in allowed
                        }.take(8).forEach { item ->
                            val login = item.content as ItemContent.Login
                            val user = login.email.ifBlank { login.username }.ifBlank { item.title }
                            val intent = Intent(context, PasskeyProviderActivity::class.java).apply {
                                putExtra(PasskeyProviderActivity.EXTRA_ACTION, PasskeyProviderActivity.ACTION_GET_PASSWORD)
                                putExtra(PasskeyProviderActivity.EXTRA_ITEM_ID, item.id)
                            }
                            val pi = PendingIntent.getActivity(
                                context,
                                reqCode++,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                            )
                            entries.add(
                                PasswordCredentialEntry.Builder(context, user, pi, option)
                                    .setDisplayName(item.title)
                                    .build()
                            )
                        }
                    }
                }
            }
            return entries
        }

        internal fun extractHost(origin: String?): String? {
            if (origin.isNullOrBlank()) return null
            val trimmed = origin.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            return DomainMatcher.extractHost(trimmed)
        }

        fun generatePasskeyRecord(
            rpId: String,
            rpName: String,
            userName: String,
            userDisplayName: String = userName
        ): PasskeyRecord {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            val pair = kpg.generateKeyPair()
            val random = SecureRandom()
            val credBytes = ByteArray(32).also { random.nextBytes(it) }
            val userHandleBytes = ByteArray(32).also { random.nextBytes(it) }
            val credId = WebAuthnCodec.b64UrlEncode(credBytes)
            return PasskeyRecord(
                credentialId = credId,
                rpId = rpId,
                rpName = rpName.ifBlank { rpId },
                userName = userName,
                userDisplayName = userDisplayName.ifBlank { userName },
                userHandleBase64 = WebAuthnCodec.b64UrlEncode(userHandleBytes),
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
