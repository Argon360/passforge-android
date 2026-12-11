package com.passforge.app.passkeys

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CreatePasswordResponse
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PasswordCredential
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import com.passforge.app.PassForgeApp
import com.passforge.app.data.VaultAuthState
import com.passforge.app.security.KeystoreHelper
import com.passforge.app.ui.screens.AuthScreen
import com.passforge.app.ui.theme.LiquidGlassRoot
import com.passforge.app.ui.theme.PassForgeTheme
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.crypto.DomainMatcher
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.VaultItem
import com.passforge.core.passkeys.WebAuthnCodec
import kotlinx.coroutines.launch
import java.util.UUID

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyProviderActivity : FragmentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PassForgeApp
        val repo = app.repository

        val action = intent.getStringExtra(EXTRA_ACTION).orEmpty()
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val credId = intent.getStringExtra(EXTRA_CREDENTIAL_ID).orEmpty()

        setContent {
            val authState by repo.authState.collectAsState()
            val settings by app.preferences.settingsFlow.collectAsState(initial = com.passforge.app.data.PassForgeSettings())
            val scope = rememberCoroutineScope()
            var errorMsg by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(Unit) {
                repo.ensureInitialized()
                repo.checkAutoLockOnResume()
            }
            LaunchedEffect(settings.allowScreenshots) {
                KeystoreHelper.applyScreenshotProtection(this@PasskeyProviderActivity, settings.allowScreenshots)
            }

            PassForgeTheme(
                themeMode = settings.themeMode,
                uiStyle = settings.uiStyle,
                themePalette = settings.themePalette
            ) {
                LiquidGlassRoot {
                when (val s = authState) {
                    is VaultAuthState.Unlocked -> {
                        val createReq = remember { PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) }
                        val beginGetReq = remember { PendingIntentHandler.retrieveBeginGetCredentialRequest(intent) }
                        val getReq = remember { PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) }

                        LaunchedEffect(s, action) {
                            when {
                                action == ACTION_AUTH_GET && beginGetReq != null -> {
                                    val pkg = beginGetReq.callingAppInfo?.packageName
                                    val origin = runCatching { beginGetReq.callingAppInfo?.getOrigin("") }.getOrNull()
                                    val domain = PassForgeCredentialService.extractHost(origin)
                                    val entries = PassForgeCredentialService.buildCredentialEntries(
                                        context = this@PasskeyProviderActivity,
                                        repo = repo,
                                        unlocked = s,
                                        request = beginGetReq,
                                        callingPkg = pkg,
                                        callingDomain = domain
                                    )
                                    val reply = Intent()
                                    if (entries.isEmpty()) {
                                        PendingIntentHandler.setGetCredentialException(
                                            reply,
                                            NoCredentialException("No matching credentials in PassForge")
                                        )
                                    } else {
                                        PendingIntentHandler.setBeginGetCredentialResponse(
                                            reply,
                                            BeginGetCredentialResponse.Builder().setCredentialEntries(entries).build()
                                        )
                                    }
                                    setResult(Activity.RESULT_OK, reply)
                                    finish()
                                }

                                action == ACTION_GET_PASSWORD && getReq != null -> {
                                    val item = s.items.firstOrNull { it.id == itemId }
                                    val login = item?.content as? ItemContent.Login
                                    val reply = Intent()
                                    if (login == null) {
                                        PendingIntentHandler.setGetCredentialException(
                                            reply,
                                            NoCredentialException("Login no longer exists")
                                        )
                                    } else {
                                        val user = login.email.ifBlank { login.username }
                                        PendingIntentHandler.setGetCredentialResponse(
                                            reply,
                                            GetCredentialResponse(PasswordCredential(user, login.password))
                                        )
                                    }
                                    setResult(Activity.RESULT_OK, reply)
                                    finish()
                                }

                                action == ACTION_GET_PASSKEY && getReq != null -> {
                                    val item = s.items.firstOrNull { it.id == itemId }
                                    val login = item?.content as? ItemContent.Login
                                    val pk = login?.passkeys?.firstOrNull { it.credentialId == credId }
                                    val pkOpt = getReq.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().firstOrNull()
                                    val reply = Intent()
                                    if (item == null || login == null || pk == null || pkOpt == null) {
                                        PendingIntentHandler.setGetCredentialException(
                                            reply,
                                            NoCredentialException("Passkey unavailable")
                                        )
                                    } else {
                                        runCatching {
                                            val parsed = WebAuthnCodec.parseGetRequestJson(pkOpt.requestJson)
                                            val pkg = getReq.callingAppInfo?.packageName
                                            val origin = runCatching { getReq.callingAppInfo?.getOrigin("") }.getOrNull()
                                                ?.ifBlank { null } ?: "https://${pk.rpId}"
                                            val (updatedPk, authJson) = WebAuthnCodec.createAssertion(
                                                record = pk,
                                                challengeBase64Url = parsed.challengeBase64Url,
                                                origin = origin,
                                                callingPackageName = pkg,
                                                clientDataHashOverride = pkOpt.clientDataHash
                                            )
                                            val updatedList = login.passkeys.map {
                                                if (it.credentialId == pk.credentialId) updatedPk else it
                                            }
                                            repo.saveItem(item.copy(content = login.copy(passkeys = updatedList)))
                                            PendingIntentHandler.setGetCredentialResponse(
                                                reply,
                                                GetCredentialResponse(PublicKeyCredential(authJson))
                                            )
                                        }.onFailure { err ->
                                            PendingIntentHandler.setGetCredentialException(
                                                reply,
                                                GetCredentialUnknownException(err.message ?: "Passkey assertion failed")
                                            )
                                        }
                                    }
                                    setResult(Activity.RESULT_OK, reply)
                                    finish()
                                }
                            }
                        }

                        if (action == ACTION_CREATE && createReq != null) {
                            val req = createReq.callingRequest
                            val callingPkg = createReq.callingAppInfo.packageName
                            val callingOrigin = runCatching { createReq.callingAppInfo.getOrigin("") }.getOrNull().orEmpty()
                            val primaryVault = s.vaults.firstOrNull { it.isPrimary } ?: s.vaults.first()

                            val (headline, subtitle) = when (req) {
                                is CreatePublicKeyCredentialRequest -> {
                                    val parsed = runCatching { WebAuthnCodec.parseCreateRequestJson(req.requestJson) }.getOrNull()
                                    "Create Passkey for ${parsed?.rpName ?: parsed?.rpId ?: "Site"}" to
                                        (parsed?.userName.orEmpty().ifBlank { callingPkg })
                                }
                                is CreatePasswordRequest -> {
                                    "Save Password for ${PassForgeCredentialService.extractHost(callingOrigin) ?: callingPkg}" to
                                        req.id
                                }
                                else -> "Save Credential" to callingPkg
                            }

                            Scaffold(
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                topBar = {
                                    TopAppBar(
                                        title = { Text("PassForge Credential") },
                                        colors = glassTopAppBarColors()
                                    )
                                }
                            ) { pad ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(pad)
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(headline, style = MaterialTheme.typography.titleMedium)
                                    Text("Account: $subtitle", style = MaterialTheme.typography.bodyMedium)
                                    Text("Vault: ${primaryVault.name}", style = MaterialTheme.typography.bodySmall)
                                    errorMsg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                setResult(Activity.RESULT_CANCELED)
                                                finish()
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Cancel") }

                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val reply = Intent()
                                                    runCatching {
                                                        when (req) {
                                                            is CreatePublicKeyCredentialRequest -> {
                                                                val parsed = WebAuthnCodec.parseCreateRequestJson(req.requestJson)
                                                                val origin = callingOrigin.ifBlank { "https://${parsed.rpId}" }
                                                                val (record, regJson) = WebAuthnCodec.createRegistration(
                                                                    req = parsed,
                                                                    origin = origin,
                                                                    callingPackageName = callingPkg,
                                                                    clientDataHashOverride = req.clientDataHash
                                                                )
                                                                val existingLogin = s.items.firstOrNull {
                                                                    !it.isTrashed && it.content is ItemContent.Login &&
                                                                        (it.content as ItemContent.Login).websites.any { site ->
                                                                            DomainMatcher.hostsMatch(site, parsed.rpId)
                                                                        }
                                                                }
                                                                val now = System.currentTimeMillis()
                                                                if (existingLogin != null) {
                                                                    val cur = existingLogin.content as ItemContent.Login
                                                                    repo.saveItem(
                                                                        existingLogin.copy(
                                                                            content = cur.copy(passkeys = cur.passkeys + record)
                                                                        )
                                                                    ).getOrThrow()
                                                                } else {
                                                                    val isEmail = parsed.userName.contains("@")
                                                                    repo.saveItem(
                                                                        VaultItem(
                                                                            id = UUID.randomUUID().toString(),
                                                                            vaultId = primaryVault.id,
                                                                            title = parsed.rpName.ifBlank { parsed.rpId },
                                                                            content = ItemContent.Login(
                                                                                email = if (isEmail) parsed.userName else "",
                                                                                username = if (!isEmail) parsed.userName else "",
                                                                                websites = listOf("https://${parsed.rpId}"),
                                                                                packageNames = listOf(callingPkg),
                                                                                passkeys = listOf(record)
                                                                            ),
                                                                            createdAt = now,
                                                                            updatedAt = now
                                                                        )
                                                                    ).getOrThrow()
                                                                }
                                                                PendingIntentHandler.setCreateCredentialResponse(
                                                                    reply,
                                                                    CreatePublicKeyCredentialResponse(regJson)
                                                                )
                                                            }

                                                            is CreatePasswordRequest -> {
                                                                val domain = PassForgeCredentialService.extractHost(callingOrigin).orEmpty()
                                                                val now = System.currentTimeMillis()
                                                                val isEmail = req.id.contains("@")
                                                                repo.saveItem(
                                                                    VaultItem(
                                                                        id = UUID.randomUUID().toString(),
                                                                        vaultId = primaryVault.id,
                                                                        title = domain.ifBlank { callingPkg },
                                                                        content = ItemContent.Login(
                                                                            email = if (isEmail) req.id else "",
                                                                            username = if (!isEmail) req.id else "",
                                                                            password = req.password,
                                                                            websites = if (domain.isNotBlank()) listOf("https://$domain") else emptyList(),
                                                                            packageNames = listOf(callingPkg)
                                                                        ),
                                                                        createdAt = now,
                                                                        updatedAt = now
                                                                    )
                                                                ).getOrThrow()
                                                                PendingIntentHandler.setCreateCredentialResponse(
                                                                    reply,
                                                                    CreatePasswordResponse()
                                                                )
                                                            }

                                                            else -> error("Unsupported credential request")
                                                        }
                                                    }.onFailure { err ->
                                                        PendingIntentHandler.setCreateCredentialException(
                                                            reply,
                                                            CreateCredentialUnknownException(err.message ?: "Save failed")
                                                        )
                                                    }
                                                    setResult(Activity.RESULT_OK, reply)
                                                    finish()
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Save") }
                                    }
                                }
                            }
                        } else if (action != ACTION_AUTH_GET && action != ACTION_GET_PASSWORD && action != ACTION_GET_PASSKEY) {
                            LaunchedEffect(Unit) {
                                setResult(Activity.RESULT_CANCELED)
                                finish()
                            }
                        }
                    }

                    else -> {
                        AuthScreen(
                            authState = s,
                            activity = this,
                            onSetupNew = { pw, name, onResult ->
                                scope.launch { onResult(repo.setupNewVault(pw, name)) }
                            },
                            onSetupGit = { cfg, pw, onResult ->
                                scope.launch { onResult(repo.setupFromGitRemote(cfg, pw)) }
                            },
                            onUnlockMaster = { pw, extra, onResult ->
                                scope.launch { onResult(repo.unlockWithMasterPassword(pw, extra)) }
                            },
                            onUnlockPin = { pin, onResult ->
                                scope.launch { onResult(repo.unlockWithPin(pin)) }
                            },
                            onUnlockBiometric = { onResult ->
                                scope.launch { onResult(repo.unlockWithBiometricSuccess()) }
                            }
                        )
                    }
                }
                }
            }
        }
    }

    companion object {
        const val EXTRA_ACTION = "extra_action"
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_CREDENTIAL_ID = "extra_credential_id"
        const val ACTION_AUTH_GET = "auth_get"
        const val ACTION_GET_PASSKEY = "get_passkey"
        const val ACTION_GET_PASSWORD = "get_password"
        const val ACTION_CREATE = "create"
    }
}
