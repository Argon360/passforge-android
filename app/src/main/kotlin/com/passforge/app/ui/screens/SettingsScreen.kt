package com.passforge.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.passforge.app.data.AppLockMode
import com.passforge.app.data.AppPreferences
import com.passforge.app.data.PassForgeSettings
import com.passforge.app.data.ThemeMode
import com.passforge.app.data.ThemePalette
import com.passforge.app.data.UiStyle
import com.passforge.app.data.VaultAuthState
import com.passforge.app.data.VaultRepository
import com.passforge.app.security.KeystoreHelper
import com.passforge.app.ui.theme.CyanAurora
import com.passforge.app.ui.theme.DangerRed
import com.passforge.app.ui.theme.GlassBanner
import com.passforge.app.ui.theme.GlassCard
import com.passforge.app.ui.theme.LocalBottomDockPadding
import com.passforge.app.ui.theme.ProtonViolet
import com.passforge.app.ui.theme.SuccessGreen
import com.passforge.app.ui.theme.WarningAmber
import com.passforge.app.ui.theme.glassChipColors
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.app.ui.theme.palettePreviewColor
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.transfer.ExportFormat
import com.passforge.core.transfer.ImportExportEngine
import com.passforge.core.transfer.ImportFormat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: PassForgeSettings,
    unlocked: VaultAuthState.Unlocked,
    prefs: AppPreferences,
    repo: VaultRepository,
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var gitUrl by remember(settings.gitRemoteUrl) { mutableStateOf(settings.gitRemoteUrl) }
    var gitBranch by remember(settings.gitBranch) { mutableStateOf(settings.gitBranch) }
    var gitUser by remember(settings.gitUsername) { mutableStateOf(settings.gitUsername) }
    var gitToken by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var statusBanner by rememberSaveable { mutableStateOf<String?>(null) }
    var transferStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var transferIsError by rememberSaveable { mutableStateOf(false) }

    fun publishStatus(message: String, isTransfer: Boolean = false, isError: Boolean = false) {
        statusBanner = message
        if (isTransfer) {
            transferStatus = message
            transferIsError = isError
        }
        onShowMessage(message)
    }

    var aliasDomain by remember(settings.aliasDefaultDomain) { mutableStateOf(settings.aliasDefaultDomain) }
    var relayProvider by remember(settings.aliasRelayProvider) { mutableStateOf(settings.aliasRelayProvider) }
    var relayBaseUrl by remember(settings.aliasRelayBaseUrl) { mutableStateOf(settings.aliasRelayBaseUrl) }
    var relayZoneOrDomain by remember(settings.aliasRelayZoneOrDomain) { mutableStateOf(settings.aliasRelayZoneOrDomain) }
    var relayForwardTo by remember(settings.aliasRelayForwardTo) { mutableStateOf(settings.aliasRelayForwardTo) }
    var relayToken by remember { mutableStateOf("") }
    var testingRelay by remember { mutableStateOf(false) }

    var showPinDialog by remember { mutableStateOf(false) }
    var showExtraPwDialog by remember { mutableStateOf(false) }
    var showChangeMasterDialog by remember { mutableStateOf(false) }
    var showExportEncDialog by rememberSaveable { mutableStateOf(false) }
    var showPasteImportDialog by rememberSaveable { mutableStateOf(false) }
    var pendingImportUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportFormatName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var transferBusy by remember { mutableStateOf(false) }

    val primaryVaultId = unlocked.vaults.firstOrNull { it.isPrimary }?.id ?: unlocked.vaults.firstOrNull()?.id.orEmpty()

    fun handleExportUri(uri: Uri?) {
        val formatName = pendingExportFormatName
        val password = pendingExportPassword
        pendingExportFormatName = null
        pendingExportPassword = null
        if (uri == null || formatName == null) return
        val format = runCatching { ExportFormat.valueOf(formatName) }.getOrNull() ?: return
        transferBusy = true
        scope.launch {
            repo.exportToUri(uri, format, password)
                .onSuccess { publishStatus(it, isTransfer = true, isError = false) }
                .onFailure { publishStatus("Export failed: ${it.message}", isTransfer = true, isError = true) }
            transferBusy = false
        }
    }

    val createJsonDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        handleExportUri(uri)
    }

    val createCsvDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        handleExportUri(uri)
    }

    val importAnyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (primaryVaultId.isEmpty()) {
            publishStatus("Import failed: no primary vault available.", isTransfer = true, isError = true)
            return@rememberLauncherForActivityResult
        }
        transferBusy = true
        scope.launch {
            repo.inspectImportUri(uri)
                .onSuccess { format ->
                    if (format == ImportFormat.PassForgeEncrypted) {
                        transferBusy = false
                        pendingImportUriString = uri.toString()
                    } else {
                        repo.importFromUri(uri, primaryVaultId)
                            .onSuccess { publishStatus(it, isTransfer = true, isError = false) }
                            .onFailure { publishStatus("Import failed: ${it.message}", isTransfer = true, isError = true) }
                        transferBusy = false
                    }
                }
                .onFailure { err ->
                    transferBusy = false
                    publishStatus("Import failed: ${err.message}", isTransfer = true, isError = true)
                }
        }
    }

    fun launchExport(format: ExportFormat, password: String? = null) {
        pendingExportFormatName = format.name
        pendingExportPassword = password
        repo.suppressNextAutoLock()
        runCatching {
            when (format) {
                ExportFormat.Csv -> createCsvDocLauncher.launch(format.defaultFileName)
                ExportFormat.PassForgeJson, ExportFormat.PassForgeEncrypted ->
                    createJsonDocLauncher.launch(format.defaultFileName)
            }
        }.onFailure {
            pendingExportFormatName = null
            pendingExportPassword = null
            publishStatus("Could not open file saver: ${it.message}", isTransfer = true, isError = true)
        }
    }

    val bottomDockPadding = LocalBottomDockPadding.current

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("Settings & Git Sync", fontWeight = FontWeight.Bold) },
                colors = glassTopAppBarColors()
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding(), bottom = bottomDockPadding)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            statusBanner?.let {
                GlassBanner(it)
            }

            // 1. Private Encrypted Git Sync
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = CyanAurora) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Private Git Encrypted Sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Only AES-256-GCM encrypted envelopes & chunks are committed/pushed. No plaintext ever leaves your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = gitUrl,
                        onValueChange = { gitUrl = it },
                        label = { Text("Private Git HTTPS URL") },
                        placeholder = { Text("https://github.com/you/private-vault.git") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = gitBranch, onValueChange = { gitBranch = it }, label = { Text("Branch") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = glassTextFieldColors(), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = gitUser, onValueChange = { gitUser = it }, label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = glassTextFieldColors(), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(
                        value = gitToken,
                        onValueChange = { gitToken = it },
                        label = { Text(if (settings.hasGitToken) "Personal Access Token (saved — enter to replace)" else "Personal Access Token (PAT)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = glassTextFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    prefs.saveGitConfig(gitUrl, gitBranch, gitUser, gitToken.takeIf { it.isNotBlank() })
                                    gitToken = ""
                                    publishStatus("Git sync settings saved (PAT sealed in Android Keystore).")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Save Config") }

                        Button(
                            enabled = !syncing,
                            onClick = {
                                syncing = true
                                scope.launch {
                                    prefs.saveGitConfig(gitUrl, gitBranch, gitUser, gitToken.takeIf { it.isNotBlank() })
                                    gitToken = ""
                                    val res = repo.syncWithGit()
                                    syncing = false
                                    res.fold(
                                        onSuccess = { publishStatus(it) },
                                        onFailure = { publishStatus("Sync failed: ${it.message}") }
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            if (syncing) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            else {
                                Icon(Icons.Default.CloudUpload, null, modifier = Modifier.padding(end = 6.dp))
                                Text("Push to Repo")
                            }
                        }
                    }
                    val lastTime = if (settings.lastGitSyncAt > 0L) DateFormat.getDateTimeInstance().format(Date(settings.lastGitSyncAt)) else "Never"
                    Text("Last sync: $lastTime • ${settings.lastGitSyncStatus}", style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-sync on vault changes & unlock")
                            Text(
                                "Debounced background push/merge when configured",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoSyncEnabled,
                            onCheckedChange = { scope.launch { prefs.setAutoSyncEnabled(it) } }
                        )
                    }
                }
            }

            // 2. App Lock & Security
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = ProtonViolet) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("App Lock & Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val bioSupported = remember { KeystoreHelper.isBiometricAvailable(context) }
                        AppLockMode.entries.forEach { mode ->
                            val enabled = when (mode) {
                                AppLockMode.Biometric -> bioSupported
                                AppLockMode.PinCode -> settings.hasPinConfigured
                                else -> true
                            }
                            FilterChip(
                                selected = settings.appLockMode == mode,
                                enabled = enabled,
                                colors = glassChipColors(),
                                onClick = { scope.launch { prefs.setLockMode(mode) } },
                                label = { Text(mode.name) }
                            )
                        }
                    }

                    Text("Auto-lock timeout", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Immediate", 60 to "1 min", 300 to "5 min", 3600 to "1 hr").forEach { (sec, label) ->
                            FilterChip(
                                selected = settings.autoLockSeconds == sec,
                                colors = glassChipColors(),
                                onClick = { scope.launch { prefs.setAutoLockSeconds(sec) } },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showPinDialog = true }, modifier = Modifier.weight(1f)) {
                            Text(if (settings.hasPinConfigured) "Change PIN" else "Set PIN")
                        }
                        OutlinedButton(onClick = { showExtraPwDialog = true }, modifier = Modifier.weight(1f)) {
                            Text(if (settings.hasExtraPassword) "Extra Password On" else "Set Extra Password")
                        }
                    }
                    OutlinedButton(onClick = { showChangeMasterDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Lock, null, modifier = Modifier.padding(end = 6.dp))
                        Text("Change Master Password")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow Screenshots & Recents Preview")
                            Text("Off = FLAG_SECURE blocks screen capture", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.allowScreenshots,
                            onCheckedChange = { scope.launch { prefs.setAllowScreenshots(it) } }
                        )
                    }
                }
            }

            // 3. Autofill, Passkeys & Clipboard
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = SuccessGreen) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Autofill, Passkeys & Clipboard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = {
                            repo.suppressNextAutoLock()
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }.onFailure { statusBanner = "Open Android Settings > Passwords & Autofill to select PassForge." }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Set PassForge as Android Autofill Service") }

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        OutlinedButton(
                            onClick = {
                                repo.suppressNextAutoLock()
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_CREDENTIAL_PROVIDER).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                    )
                                }.onFailure {
                                    statusBanner = "Open Android Settings > Passwords, passkeys & accounts to enable PassForge."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Enable PassForge for Passkeys & Passwords") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Autosave prompt on login")
                        Switch(checked = settings.autosavePromptEnabled, onCheckedChange = { scope.launch { prefs.setAutosavePromptEnabled(it) } })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-copy 2FA code on autofill")
                        Switch(checked = settings.copyTotpOnAutofill, onCheckedChange = { scope.launch { prefs.setCopyTotpOnAutofill(it) } })
                    }

                    Text("Clear clipboard automatically", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Never", 60 to "1 min", 180 to "3 min").forEach { (sec, label) ->
                            FilterChip(
                                selected = settings.clipboardClearSeconds == sec,
                                colors = glassChipColors(),
                                onClick = { scope.launch { prefs.setClipboardClearSeconds(sec) } },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 4. Email Alias Forwarding Relay
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = WarningAmber) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Email Alias Relay & Forwarding", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (relayProvider == AliasRelayProvider.LocalOnly) {
                            "Local-only mode creates placeholder addresses that do not forward email unless using your own catch-all domain. Select SimpleLogin, addy.io, or Cloudflare for real forwarding."
                        } else {
                            "Provision and pause/resume real forwarding aliases via ${relayProvider.label}. API token is sealed in Android Keystore."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AliasRelayProvider.entries.forEach { provider ->
                            FilterChip(
                                selected = relayProvider == provider,
                                colors = glassChipColors(),
                                onClick = { relayProvider = provider },
                                label = { Text(provider.label) }
                            )
                        }
                    }
                    if (relayProvider != AliasRelayProvider.LocalOnly) {
                        OutlinedTextField(
                            value = relayToken,
                            onValueChange = { relayToken = it },
                            label = {
                                Text(if (settings.hasAliasRelayToken) "Relay API Key / Token (saved — enter to replace)" else "Relay API Key / Token")
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = glassTextFieldColors(),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = relayBaseUrl,
                            onValueChange = { relayBaseUrl = it },
                            label = { Text("Server URL (optional override)") },
                            placeholder = { Text(relayProvider.defaultBaseUrl) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = glassTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (relayProvider == AliasRelayProvider.AddyIo || relayProvider == AliasRelayProvider.Cloudflare) {
                            OutlinedTextField(
                                value = relayZoneOrDomain,
                                onValueChange = { relayZoneOrDomain = it },
                                label = {
                                    Text(
                                        if (relayProvider == AliasRelayProvider.Cloudflare) "Cloudflare Zone ID (or ZoneID|domain.com)"
                                        else "addy.io Alias Domain (e.g. you.anonaddy.com)"
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = glassTextFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (relayProvider == AliasRelayProvider.Cloudflare) {
                            OutlinedTextField(
                                value = relayForwardTo,
                                onValueChange = { relayForwardTo = it },
                                label = { Text("Forward To Inbox Email") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = glassTextFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        prefs.saveAliasRelayConfig(
                                            relayProvider,
                                            relayBaseUrl,
                                            relayZoneOrDomain,
                                            relayForwardTo,
                                            relayToken.takeIf { it.isNotBlank() }
                                        )
                                        relayToken = ""
                                        statusBanner = "Email relay settings saved."
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Save Relay") }

                            Button(
                                enabled = !testingRelay,
                                onClick = {
                                    testingRelay = true
                                    scope.launch {
                                        prefs.saveAliasRelayConfig(
                                            relayProvider,
                                            relayBaseUrl,
                                            relayZoneOrDomain,
                                            relayForwardTo,
                                            relayToken.takeIf { it.isNotBlank() }
                                        )
                                        relayToken = ""
                                        val res = repo.testAliasRelay()
                                        testingRelay = false
                                        statusBanner = res.fold(
                                            onSuccess = { it },
                                            onFailure = { "Relay test failed: ${it.message}" }
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                if (testingRelay) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Text("Test Relay")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    prefs.saveAliasRelayConfig(AliasRelayProvider.LocalOnly, "", "", "", "")
                                    statusBanner = "Email alias set to local-only mode."
                                }
                            }
                        ) { Text("Save Local-Only Mode") }
                    }
                }
            }

            // 5. Import & Export
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = CyanAurora) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Import & Export Backups", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Import auto-detects PassForge (.enc.json, .json), Proton Pass (.zip/.json), Bitwarden (.json/.csv), 1Password (.1pux/.1pif/.csv), KeePass (.xml/.csv), Chrome, Firefox, Safari, LastPass, Dashlane, and Keeper.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        enabled = !transferBusy,
                        onClick = {
                            repo.suppressNextAutoLock()
                            runCatching { importAnyLauncher.launch(arrayOf("*/*")) }
                                .onFailure { publishStatus("Could not open file picker: ${it.message}", isTransfer = true, isError = true) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (transferBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Download, null, modifier = Modifier.padding(end = 6.dp))
                            Text("Import Passwords / Vault")
                        }
                    }
                    OutlinedButton(
                        enabled = !transferBusy,
                        onClick = { showPasteImportDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Paste Backup / CSV / JSON Text")
                    }
                    val exportBtnPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !transferBusy,
                            onClick = { showExportEncDialog = true },
                            contentPadding = exportBtnPadding,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Export Enc", textAlign = TextAlign.Center, maxLines = 2)
                        }
                        OutlinedButton(
                            enabled = !transferBusy,
                            onClick = { launchExport(ExportFormat.PassForgeJson) },
                            contentPadding = exportBtnPadding,
                            modifier = Modifier.weight(1f)
                        ) { Text("Export JSON", textAlign = TextAlign.Center, maxLines = 2) }
                        OutlinedButton(
                            enabled = !transferBusy,
                            onClick = { launchExport(ExportFormat.Csv) },
                            contentPadding = exportBtnPadding,
                            modifier = Modifier.weight(1f)
                        ) { Text("Export CSV", textAlign = TextAlign.Center, maxLines = 2) }
                    }

                    transferStatus?.let { msg ->
                        GlassBanner(
                            text = msg,
                            accent = if (transferIsError) DangerRed else SuccessGreen
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = aliasDomain,
                            onValueChange = { aliasDomain = it },
                            label = { Text("Default Alias Domain") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = glassTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            scope.launch {
                                prefs.setAliasDefaultDomain(aliasDomain)
                                publishStatus("Alias domain saved.")
                            }
                        }) { Text("Save") }
                    }
                }
            }

            // 6. Appearance & Theme Studio
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Appearance & Themes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Switch between Android 18 Material Expressive, frosted Liquid Glass, dynamic Material Hue 3, and curated color palettes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text("UI Style", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        UiStyle.entries.forEach { style ->
                            FilterChip(
                                selected = settings.uiStyle == style,
                                onClick = { scope.launch { prefs.setUiStyle(style) } },
                                colors = glassChipColors(),
                                modifier = Modifier.testTag("ui_style_${style.name}"),
                                label = { Text(style.label) }
                            )
                        }
                    }

                    Text("Color Theme", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemePalette.entries.forEach { palette ->
                            FilterChip(
                                selected = settings.themePalette == palette,
                                onClick = { scope.launch { prefs.setThemePalette(palette) } },
                                colors = glassChipColors(),
                                modifier = Modifier.testTag("theme_palette_${palette.name}"),
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(palettePreviewColor(palette))
                                    )
                                },
                                label = { Text(palette.label) }
                            )
                        }
                    }

                    Text("Brightness", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { scope.launch { prefs.setThemeMode(mode) } },
                                colors = glassChipColors(),
                                modifier = Modifier.testTag("theme_mode_${mode.name}"),
                                label = { Text(mode.name) }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set App Lock PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it; dialogError = null },
                        label = { Text("PIN (4+ digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = dialogError != null
                    )
                    dialogError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pin.length >= 4) {
                        scope.launch {
                            prefs.savePin(pin)
                            prefs.setLockMode(AppLockMode.PinCode)
                            showPinDialog = false
                            statusBanner = "PIN lock enabled."
                        }
                    } else {
                        dialogError = "PIN must be at least 4 characters."
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (settings.hasPinConfigured) {
                        TextButton(onClick = { scope.launch { prefs.clearPin(); showPinDialog = false } }) { Text("Remove") }
                    }
                    TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (showExtraPwDialog) {
        var extra by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showExtraPwDialog = false },
            title = { Text("Extra Password") },
            text = {
                OutlinedTextField(value = extra, onValueChange = { extra = it }, label = { Text("Extra password (blank removes)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        prefs.setExtraPassword(extra.takeIf { it.isNotBlank() })
                        showExtraPwDialog = false
                        statusBanner = if (extra.isBlank()) "Extra password removed." else "Extra password set."
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showExtraPwDialog = false }) { Text("Cancel") } }
        )
    }

    if (showChangeMasterDialog) {
        var newPw by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangeMasterDialog = false },
            title = { Text("Change Master Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPw,
                        onValueChange = { newPw = it; dialogError = null },
                        label = { Text("New Master Password (8+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = dialogError != null
                    )
                    dialogError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        repo.changeMasterPassword(newPw).onSuccess {
                            showChangeMasterDialog = false
                            statusBanner = "Master password updated."
                        }.onFailure { dialogError = it.message ?: "Failed to update master password." }
                    }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showChangeMasterDialog = false }) { Text("Cancel") } }
        )
    }

    if (showExportEncDialog) {
        var pw by remember { mutableStateOf("") }
        var dialogError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showExportEncDialog = false },
            title = { Text("Encrypted Backup Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it; dialogError = null },
                        label = { Text("Backup encryption password (4+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = dialogError != null
                    )
                    dialogError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pw.length < 4) {
                        dialogError = "Backup password must be at least 4 characters."
                    } else {
                        showExportEncDialog = false
                        launchExport(ExportFormat.PassForgeEncrypted, pw)
                    }
                }) { Text("Export") }
            },
            dismissButton = { TextButton(onClick = { showExportEncDialog = false }) { Text("Cancel") } }
        )
    }

    pendingImportUriString?.let { uriString ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingImportUriString = null },
            title = { Text("Decrypt Backup File") },
            text = {
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text("Backup password") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !transferBusy,
                    onClick = {
                        pendingImportUriString = null
                        transferBusy = true
                        scope.launch {
                            repo.importFromUri(Uri.parse(uriString), primaryVaultId, pw)
                                .onSuccess { publishStatus(it, isTransfer = true, isError = false) }
                                .onFailure { publishStatus("Import failed: ${it.message}", isTransfer = true, isError = true) }
                            transferBusy = false
                        }
                    }
                ) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { pendingImportUriString = null }) { Text("Cancel") } }
        )
    }

    if (showPasteImportDialog) {
        var rawText by remember { mutableStateOf("") }
        var backupPw by remember { mutableStateOf("") }
        var pasteError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPasteImportDialog = false },
            title = { Text("Paste CSV / JSON / Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it; pasteError = null },
                        label = { Text("Paste exported CSV, JSON, or XML") },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(16.dp),
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = backupPw,
                        onValueChange = { backupPw = it; pasteError = null },
                        label = { Text("Password (only for encrypted backups)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = glassTextFieldColors(),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    pasteError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !transferBusy,
                    onClick = {
                        if (rawText.isBlank()) {
                            pasteError = "Paste CSV, JSON, or XML content first."
                            return@TextButton
                        }
                        if (primaryVaultId.isEmpty()) {
                            pasteError = "No target vault available."
                            return@TextButton
                        }
                        transferBusy = true
                        scope.launch {
                            val bytes = rawText.encodeToByteArray()
                            val parsed = ImportExportEngine.importAuto(
                                rawBytes = bytes,
                                targetVaultId = primaryVaultId,
                                password = backupPw.takeIf { it.isNotEmpty() },
                                fileName = null
                            )
                            parsed.fold(
                                onSuccess = { res ->
                                    val encJson = ImportExportEngine.exportJson(res.bundle)
                                    val tempUri = android.net.Uri.fromFile(
                                        java.io.File(context.cacheDir, "paste_import.json").apply { writeText(encJson) }
                                    )
                                    repo.importFromUri(tempUri, primaryVaultId)
                                        .onSuccess {
                                            showPasteImportDialog = false
                                            publishStatus(it, isTransfer = true, isError = false)
                                        }
                                        .onFailure { pasteError = it.message ?: "Import failed" }
                                },
                                onFailure = { err ->
                                    pasteError = err.message ?: "Unrecognized backup or CSV format"
                                }
                            )
                            transferBusy = false
                        }
                    }
                ) { Text("Import Text") }
            },
            dismissButton = { TextButton(onClick = { showPasteImportDialog = false }) { Text("Cancel") } }
        )
    }
}
