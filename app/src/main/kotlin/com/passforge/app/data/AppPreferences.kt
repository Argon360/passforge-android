package com.passforge.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.passforge.app.security.KeystoreHelper
import com.passforge.core.alias.AliasRelayConfig
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.KdfParams
import com.passforge.core.crypto.KeyDerivation
import com.passforge.core.sync.GitSyncConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

private val Context.dataStore by preferencesDataStore(name = "passforge_prefs")

enum class AppLockMode {
    None,
    MasterPassword,
    PinCode,
    Biometric
}

enum class ThemeMode {
    System,
    Dark,
    Light
}

enum class UiStyle(val label: String) {
    LiquidGlass("Liquid Glass"),
    Android18("Android 18"),
    Minimal("Clean")
}

enum class ThemePalette(val label: String) {
    Tesseract("Tesseract"),
    AuroraViolet("Aurora Violet"),
    MaterialHue3("Material Hue 3"),
    CobaltIce("Cobalt Ice"),
    EmeraldJade("Emerald Jade"),
    CrimsonEmber("Crimson Ember"),
    MonochromeSlate("Obsidian Slate")
}

data class PassForgeSettings(
    val appLockMode: AppLockMode = AppLockMode.MasterPassword,
    val autoLockSeconds: Int = 60,
    val hasPinConfigured: Boolean = false,
    val hasExtraPassword: Boolean = false,
    val clipboardClearSeconds: Int = 60,
    val copyTotpOnAutofill: Boolean = true,
    val autosavePromptEnabled: Boolean = true,
    val allowScreenshots: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Dark,
    val uiStyle: UiStyle = UiStyle.LiquidGlass,
    val themePalette: ThemePalette = ThemePalette.Tesseract,
    val aliasDefaultDomain: String = "alias.local",
    val gitRemoteUrl: String = "",
    val gitBranch: String = "main",
    val gitUsername: String = "git",
    val hasGitToken: Boolean = false,
    val lastGitSyncAt: Long = 0L,
    val lastGitSyncStatus: String = "Never synced",
    val autoSyncEnabled: Boolean = false,
    val aliasRelayProvider: AliasRelayProvider = AliasRelayProvider.LocalOnly,
    val aliasRelayBaseUrl: String = "",
    val aliasRelayZoneOrDomain: String = "",
    val aliasRelayForwardTo: String = "",
    val hasAliasRelayToken: Boolean = false,
    val sealedRootKeyBase64: String? = null,
    val wipeAfterFailedAttempts: Int = 0,
    val failedUnlockAttempts: Int = 0,
    val unlockLockoutUntilMillis: Long = 0L,
    val showAppIcons: Boolean = true,
    val coverRecentsBlur: Boolean = true
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val LOCK_MODE = stringPreferencesKey("lock_mode")
        val AUTO_LOCK_SEC = intPreferencesKey("auto_lock_sec")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_VERIFIER = stringPreferencesKey("pin_verifier")
        val EXTRA_PW_SALT = stringPreferencesKey("extra_pw_salt")
        val EXTRA_PW_VERIFIER = stringPreferencesKey("extra_pw_verifier")
        val CLIPBOARD_SEC = intPreferencesKey("clipboard_sec")
        val COPY_TOTP_AUTOFILL = booleanPreferencesKey("copy_totp_autofill")
        val AUTOSAVE_PROMPT = booleanPreferencesKey("autosave_prompt")
        val ALLOW_SCREENSHOTS = booleanPreferencesKey("allow_screenshots")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val UI_STYLE = stringPreferencesKey("ui_style")
        val THEME_PALETTE = stringPreferencesKey("theme_palette")
        val ALIAS_DOMAIN = stringPreferencesKey("alias_domain")
        val GIT_REMOTE_URL = stringPreferencesKey("git_remote_url")
        val GIT_BRANCH = stringPreferencesKey("git_branch")
        val GIT_USERNAME = stringPreferencesKey("git_username")
        val GIT_TOKEN_SEALED = stringPreferencesKey("git_token_sealed")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val LAST_SYNC_STATUS = stringPreferencesKey("last_sync_status")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val ALIAS_RELAY_PROVIDER = stringPreferencesKey("alias_relay_provider")
        val ALIAS_RELAY_BASE_URL = stringPreferencesKey("alias_relay_base_url")
        val ALIAS_RELAY_ZONE = stringPreferencesKey("alias_relay_zone")
        val ALIAS_RELAY_FORWARD_TO = stringPreferencesKey("alias_relay_forward_to")
        val ALIAS_RELAY_TOKEN_SEALED = stringPreferencesKey("alias_relay_token_sealed")
        val SEALED_ROOT_KEY = stringPreferencesKey("sealed_root_key")
        val LAST_UNLOCK_AT = longPreferencesKey("last_unlock_at")
        val WIPE_FAILED_ATTEMPTS = intPreferencesKey("wipe_failed_attempts")
        val FAILED_UNLOCK_ATTEMPTS = intPreferencesKey("failed_unlock_attempts")
        val UNLOCK_LOCKOUT_UNTIL = longPreferencesKey("unlock_lockout_until")
        val SHOW_APP_ICONS = booleanPreferencesKey("show_app_icons")
        val COVER_RECENTS_BLUR = booleanPreferencesKey("cover_recents_blur")
    }

    val settingsFlow: Flow<PassForgeSettings> = context.dataStore.data.map { prefs ->
        PassForgeSettings(
            appLockMode = prefs[Keys.LOCK_MODE]?.let { runCatching { AppLockMode.valueOf(it) }.getOrNull() }
                ?: AppLockMode.MasterPassword,
            autoLockSeconds = prefs[Keys.AUTO_LOCK_SEC] ?: 60,
            hasPinConfigured = !prefs[Keys.PIN_VERIFIER].isNullOrBlank(),
            hasExtraPassword = !prefs[Keys.EXTRA_PW_VERIFIER].isNullOrBlank(),
            clipboardClearSeconds = prefs[Keys.CLIPBOARD_SEC] ?: 60,
            copyTotpOnAutofill = prefs[Keys.COPY_TOTP_AUTOFILL] ?: true,
            autosavePromptEnabled = prefs[Keys.AUTOSAVE_PROMPT] ?: true,
            allowScreenshots = prefs[Keys.ALLOW_SCREENSHOTS] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.Dark,
            uiStyle = prefs[Keys.UI_STYLE]?.let { runCatching { UiStyle.valueOf(it) }.getOrNull() }
                ?: UiStyle.LiquidGlass,
            themePalette = prefs[Keys.THEME_PALETTE]?.let { runCatching { ThemePalette.valueOf(it) }.getOrNull() }
                ?: ThemePalette.Tesseract,
            aliasDefaultDomain = prefs[Keys.ALIAS_DOMAIN] ?: "alias.local",
            gitRemoteUrl = prefs[Keys.GIT_REMOTE_URL].orEmpty(),
            gitBranch = prefs[Keys.GIT_BRANCH]?.ifBlank { "main" } ?: "main",
            gitUsername = prefs[Keys.GIT_USERNAME]?.ifBlank { "git" } ?: "git",
            hasGitToken = !prefs[Keys.GIT_TOKEN_SEALED].isNullOrBlank(),
            lastGitSyncAt = prefs[Keys.LAST_SYNC_AT] ?: 0L,
            lastGitSyncStatus = prefs[Keys.LAST_SYNC_STATUS] ?: "Never synced",
            autoSyncEnabled = prefs[Keys.AUTO_SYNC_ENABLED] ?: false,
            aliasRelayProvider = prefs[Keys.ALIAS_RELAY_PROVIDER]?.let {
                runCatching { AliasRelayProvider.valueOf(it) }.getOrNull()
            } ?: AliasRelayProvider.LocalOnly,
            aliasRelayBaseUrl = prefs[Keys.ALIAS_RELAY_BASE_URL].orEmpty(),
            aliasRelayZoneOrDomain = prefs[Keys.ALIAS_RELAY_ZONE].orEmpty(),
            aliasRelayForwardTo = prefs[Keys.ALIAS_RELAY_FORWARD_TO].orEmpty(),
            hasAliasRelayToken = !prefs[Keys.ALIAS_RELAY_TOKEN_SEALED].isNullOrBlank(),
            sealedRootKeyBase64 = prefs[Keys.SEALED_ROOT_KEY],
            wipeAfterFailedAttempts = prefs[Keys.WIPE_FAILED_ATTEMPTS] ?: 0,
            failedUnlockAttempts = prefs[Keys.FAILED_UNLOCK_ATTEMPTS] ?: 0,
            unlockLockoutUntilMillis = prefs[Keys.UNLOCK_LOCKOUT_UNTIL] ?: 0L,
            showAppIcons = prefs[Keys.SHOW_APP_ICONS] ?: true,
            coverRecentsBlur = prefs[Keys.COVER_RECENTS_BLUR] ?: true
        )
    }

    suspend fun setLockMode(mode: AppLockMode) {
        context.dataStore.edit { it[Keys.LOCK_MODE] = mode.name }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.AUTO_LOCK_SEC] = seconds }
    }

    suspend fun savePin(pin: String) {
        val params = KdfParams.createDefault(iterations = 2, memoryKb = 16384, parallelism = 1)
        val key = KeyDerivation.deriveMasterKey(pin.toCharArray(), params)
        val verifier = try {
            KeyDerivation.computeKeyVerifier(key)
        } finally {
            key.clear()
        }
        val paramsJson = "${params.algorithm}:${params.saltBase64}:${params.iterations}:${params.memoryKb}:${params.parallelism}"
        context.dataStore.edit {
            it[Keys.PIN_SALT] = paramsJson
            it[Keys.PIN_VERIFIER] = verifier
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        val prefs = context.dataStore.data.first()
        val encodedParams = prefs[Keys.PIN_SALT] ?: return false
        val expected = prefs[Keys.PIN_VERIFIER] ?: return false
        val parts = encodedParams.split(":")
        if (parts.size != 5) return false
        val params = KdfParams(parts[0], parts[1], parts[2].toInt(), parts[3].toInt(), parts[4].toInt())
        val key = KeyDerivation.deriveMasterKey(pin.toCharArray(), params)
        return try {
            val actual = KeyDerivation.computeKeyVerifier(key)
            MessageDigest.isEqual(actual.encodeToByteArray(), expected.encodeToByteArray())
        } finally {
            key.clear()
        }
    }

    suspend fun clearPin() {
        context.dataStore.edit {
            it.remove(Keys.PIN_SALT)
            it.remove(Keys.PIN_VERIFIER)
            if (it[Keys.LOCK_MODE] == AppLockMode.PinCode.name) {
                it[Keys.LOCK_MODE] = AppLockMode.MasterPassword.name
            }
        }
    }

    suspend fun setExtraPassword(extraPassword: String?) {
        if (extraPassword.isNullOrBlank()) {
            context.dataStore.edit {
                it.remove(Keys.EXTRA_PW_SALT)
                it.remove(Keys.EXTRA_PW_VERIFIER)
            }
            return
        }
        val params = KdfParams.createDefault(iterations = 2, memoryKb = 32768, parallelism = 1)
        val key = KeyDerivation.deriveMasterKey(extraPassword.toCharArray(), params)
        val verifier = try {
            KeyDerivation.computeKeyVerifier(key)
        } finally {
            key.clear()
        }
        val paramsJson = "${params.algorithm}:${params.saltBase64}:${params.iterations}:${params.memoryKb}:${params.parallelism}"
        context.dataStore.edit {
            it[Keys.EXTRA_PW_SALT] = paramsJson
            it[Keys.EXTRA_PW_VERIFIER] = verifier
        }
    }

    suspend fun verifyExtraPassword(extraPassword: String): Boolean {
        val prefs = context.dataStore.data.first()
        val encodedParams = prefs[Keys.EXTRA_PW_SALT] ?: return true
        val expected = prefs[Keys.EXTRA_PW_VERIFIER] ?: return true
        val parts = encodedParams.split(":")
        if (parts.size != 5) return false
        val params = KdfParams(parts[0], parts[1], parts[2].toInt(), parts[3].toInt(), parts[4].toInt())
        val key = KeyDerivation.deriveMasterKey(extraPassword.toCharArray(), params)
        return try {
            val actual = KeyDerivation.computeKeyVerifier(key)
            MessageDigest.isEqual(actual.encodeToByteArray(), expected.encodeToByteArray())
        } finally {
            key.clear()
        }
    }

    suspend fun setSealedRootKey(rawRootKey: ByteArray?) {
        context.dataStore.edit { prefs ->
            if (rawRootKey == null) {
                prefs.remove(Keys.SEALED_ROOT_KEY)
            } else {
                prefs[Keys.SEALED_ROOT_KEY] = KeystoreHelper.sealBytes(rawRootKey)
            }
        }
    }

    suspend fun unsealRootKey(): ByteArray? {
        val sealed = context.dataStore.data.first()[Keys.SEALED_ROOT_KEY] ?: return null
        return runCatching { KeystoreHelper.unsealBytes(sealed) }.getOrNull()
    }

    suspend fun setClipboardClearSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.CLIPBOARD_SEC] = seconds }
    }

    suspend fun setCopyTotpOnAutofill(enabled: Boolean) {
        context.dataStore.edit { it[Keys.COPY_TOTP_AUTOFILL] = enabled }
    }

    suspend fun setAutosavePromptEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTOSAVE_PROMPT] = enabled }
    }

    suspend fun setAllowScreenshots(allowed: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_SCREENSHOTS] = allowed }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUiStyle(style: UiStyle) {
        context.dataStore.edit { it[Keys.UI_STYLE] = style.name }
    }

    suspend fun setThemePalette(palette: ThemePalette) {
        context.dataStore.edit { it[Keys.THEME_PALETTE] = palette.name }
    }

    suspend fun setAliasDefaultDomain(domain: String) {
        context.dataStore.edit { it[Keys.ALIAS_DOMAIN] = domain.trim().ifEmpty { "alias.local" } }
    }

    suspend fun saveGitConfig(remoteUrl: String, branch: String, username: String, token: String?) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GIT_REMOTE_URL] = remoteUrl.trim()
            prefs[Keys.GIT_BRANCH] = branch.trim().ifEmpty { "main" }
            prefs[Keys.GIT_USERNAME] = username.trim().ifEmpty { "git" }
            if (token != null) {
                if (token.isBlank()) {
                    prefs.remove(Keys.GIT_TOKEN_SEALED)
                } else {
                    prefs[Keys.GIT_TOKEN_SEALED] = KeystoreHelper.sealString(token.trim())
                }
            }
        }
    }

    suspend fun loadGitSyncConfig(): GitSyncConfig {
        val prefs = context.dataStore.data.first()
        val sealedToken = prefs[Keys.GIT_TOKEN_SEALED]
        val token = if (!sealedToken.isNullOrBlank()) {
            runCatching { KeystoreHelper.unsealString(sealedToken) }.getOrDefault("")
        } else ""
        return GitSyncConfig(
            remoteUrl = prefs[Keys.GIT_REMOTE_URL].orEmpty(),
            branch = prefs[Keys.GIT_BRANCH]?.ifBlank { "main" } ?: "main",
            username = prefs[Keys.GIT_USERNAME]?.ifBlank { "git" } ?: "git",
            token = token
        )
    }

    suspend fun recordGitSyncStatus(timestamp: Long, status: String) {
        context.dataStore.edit {
            it[Keys.LAST_SYNC_AT] = timestamp
            it[Keys.LAST_SYNC_STATUS] = status
        }
    }

    suspend fun recordBackgroundTimestamp(timestamp: Long) {
        context.dataStore.edit { it[Keys.LAST_UNLOCK_AT] = timestamp }
    }

    suspend fun getBackgroundTimestamp(): Long =
        context.dataStore.data.first()[Keys.LAST_UNLOCK_AT] ?: 0L

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC_ENABLED] = enabled }
    }

    suspend fun setWipeAfterFailedAttempts(limit: Int) {
        context.dataStore.edit { it[Keys.WIPE_FAILED_ATTEMPTS] = limit.coerceAtLeast(0) }
    }

    suspend fun setShowAppIcons(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_APP_ICONS] = enabled }
    }

    suspend fun setCoverRecentsBlur(enabled: Boolean) {
        context.dataStore.edit { it[Keys.COVER_RECENTS_BLUR] = enabled }
    }

    suspend fun recordFailedUnlockAttempt(nowMillis: Long = System.currentTimeMillis()): Pair<Int, Long> {
        var newCount = 0
        var lockoutUntil = 0L
        context.dataStore.edit { prefs ->
            newCount = (prefs[Keys.FAILED_UNLOCK_ATTEMPTS] ?: 0) + 1
            prefs[Keys.FAILED_UNLOCK_ATTEMPTS] = newCount
            val backoffSec = when {
                newCount >= 8 -> 60L
                newCount >= 5 -> 30L
                newCount >= 3 -> 10L
                else -> 0L
            }
            lockoutUntil = if (backoffSec > 0) nowMillis + backoffSec * 1000L else 0L
            prefs[Keys.UNLOCK_LOCKOUT_UNTIL] = lockoutUntil
        }
        return newCount to lockoutUntil
    }

    suspend fun resetFailedUnlockAttempts() {
        context.dataStore.edit { prefs ->
            prefs[Keys.FAILED_UNLOCK_ATTEMPTS] = 0
            prefs[Keys.UNLOCK_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun saveAliasRelayConfig(
        provider: AliasRelayProvider,
        baseUrl: String,
        zoneOrDomain: String,
        forwardTo: String,
        token: String?
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ALIAS_RELAY_PROVIDER] = provider.name
            prefs[Keys.ALIAS_RELAY_BASE_URL] = baseUrl.trim()
            prefs[Keys.ALIAS_RELAY_ZONE] = zoneOrDomain.trim()
            prefs[Keys.ALIAS_RELAY_FORWARD_TO] = forwardTo.trim()
            if (token != null) {
                if (token.isBlank()) {
                    prefs.remove(Keys.ALIAS_RELAY_TOKEN_SEALED)
                } else {
                    prefs[Keys.ALIAS_RELAY_TOKEN_SEALED] = KeystoreHelper.sealString(token.trim())
                }
            }
        }
    }

    suspend fun loadAliasRelayConfig(): AliasRelayConfig {
        val prefs = context.dataStore.data.first()
        val provider = prefs[Keys.ALIAS_RELAY_PROVIDER]?.let {
            runCatching { AliasRelayProvider.valueOf(it) }.getOrNull()
        } ?: AliasRelayProvider.LocalOnly
        val sealedToken = prefs[Keys.ALIAS_RELAY_TOKEN_SEALED]
        val token = if (!sealedToken.isNullOrBlank()) {
            runCatching { KeystoreHelper.unsealString(sealedToken) }.getOrDefault("")
        } else ""
        return AliasRelayConfig(
            provider = provider,
            apiToken = token,
            baseUrl = prefs[Keys.ALIAS_RELAY_BASE_URL].orEmpty(),
            zoneOrDomain = prefs[Keys.ALIAS_RELAY_ZONE].orEmpty(),
            forwardToEmail = prefs[Keys.ALIAS_RELAY_FORWARD_TO].orEmpty()
        )
    }
}
