package com.passforge.app.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.passforge.app.data.VaultAuthState
import com.passforge.app.ui.components.QrCodeImage
import com.passforge.app.ui.theme.CyanAurora
import com.passforge.app.ui.theme.GlassCard
import com.passforge.app.ui.theme.ProtonViolet
import com.passforge.app.ui.theme.categoryColor
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.crypto.DomainMatcher
import com.passforge.core.domain.AttachmentMeta
import com.passforge.core.domain.CustomField
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.ExtraSection
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.ItemRevisionSnapshot
import com.passforge.core.domain.SecurityCheckExclusion
import com.passforge.core.domain.VaultItem
import com.passforge.core.passkeys.WebAuthnCodec
import com.passforge.core.totp.TotpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(
    item: VaultItem,
    unlocked: VaultAuthState.Unlocked,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    onCopy: (label: String, value: String, sensitive: Boolean) -> Unit,
    onAddAttachment: suspend (android.net.Uri) -> Result<AttachmentMeta>,
    onDecryptAttachment: suspend (AttachmentMeta) -> Result<java.io.File>,
    onDecryptAttachmentBytes: (suspend (AttachmentMeta) -> Result<ByteArray>)? = null,
    onExportEncryptedItem: (suspend (String) -> Result<String>)? = null,
    onAuthenticateSensitiveItem: ((onSuccess: () -> Unit, onFailure: (String) -> Unit) -> Unit)? = null,
    onToggleExclusion: (SecurityCheckExclusion) -> Unit,
    onSaveUpdatedItem: (VaultItem) -> Unit,
    onBeforeExternalLaunch: () -> Unit = {},
    onToggleAliasActive: (suspend (VaultItem, Boolean) -> Result<VaultItem>)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showWifiQr by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showExclusions by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var previewPayload by remember { mutableStateOf<Pair<AttachmentMeta, ByteArray>?>(null) }
    var promptVerified by remember(item.id) { mutableStateOf(!item.requireAuthPrompt) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = onAddAttachment(uri)
                statusMessage = res.fold(
                    onSuccess = { "Encrypted & attached ${it.fileName}" },
                    onFailure = { "Attachment error: ${it.message}" }
                )
            }
        }
    }

    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(Unit) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            delay(1000L)
        }
    }

    val vaultName = unlocked.vaults.find { it.id == item.vaultId }?.name ?: "Vault"
    val folderName = item.folderId?.let { fId -> unlocked.folders.find { it.id == fId }?.name }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = glassTopAppBarColors(),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                title = { Text(item.title, maxLines = 1, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            Icons.Default.PushPin,
                            "Pin",
                            tint = if (item.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!item.isTrashed) {
                        IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit") }
                        IconButton(onClick = { onTrash(); onBack() }) { Icon(Icons.Default.Delete, "Move to Trash") }
                    } else {
                        IconButton(onClick = { onRestore(); onBack() }) { Icon(Icons.Default.RestoreFromTrash, "Restore") }
                        IconButton(onClick = { onDeleteForever(); onBack() }) { Icon(Icons.Default.DeleteForever, "Delete Forever") }
                    }
                }
            )
        }
    ) { pad ->
        if (!promptVerified) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                        Text("Protected Item", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Authentication is required before viewing or copying this item.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        statusMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        Button(
                            onClick = {
                                val auth = onAuthenticateSensitiveItem
                                if (auth != null) {
                                    auth({ promptVerified = true; statusMessage = null }, { msg -> statusMessage = msg })
                                } else {
                                    promptVerified = true
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Authenticate & Reveal") }
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tagPart = if (item.tags.isNotEmpty()) " • #${item.tags.joinToString(" #")}" else ""
            Text(
                text = listOfNotNull(item.content.category.name, vaultName, folderName).joinToString(" • ") + tagPart,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            statusMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            }

            when (val c = item.content) {
                is ItemContent.Login -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (c.email.isNotBlank()) DetailFieldRow("Email", c.email, onCopy = { onCopy("Email", c.email, false) })
                            if (c.username.isNotBlank()) DetailFieldRow("Username", c.username, onCopy = { onCopy("Username", c.username, false) })
                            if (c.password.isNotBlank()) DetailFieldRow("Password", c.password, isSecret = true, onCopy = { onCopy("Password", c.password, true) })
                            c.websites.forEachIndexed { idx, site ->
                                DetailFieldRow("Website ${idx + 1}", site, onCopy = { onCopy("Website", site, false) })
                            }
                            if (c.packageNames.isNotEmpty()) {
                                DetailFieldRow("Linked Apps", c.packageNames.joinToString(", "), onCopy = { onCopy("Packages", c.packageNames.joinToString(","), false) })
                            }
                        }
                    }
                    if (c.totpUri.isNotBlank()) {
                        TotpLiveCard(label = "2FA Authenticator", uriOrSecret = c.totpUri, epochSec = nowEpochSec, onCopy = { onCopy("2FA Code", it, true) })
                    }
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = CyanAurora) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Passkeys (${c.passkeys.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                TextButton(onClick = {
                                    val domain = DomainMatcher.extractHost(c.websites.firstOrNull())
                                        ?: item.title.lowercase().replace(" ", "") + ".local"
                                    val user = c.email.ifBlank { c.username }.ifBlank { "user" }
                                    val pk = WebAuthnCodec.generatePasskeyRecord(domain, item.title, user)
                                    onSaveUpdatedItem(item.copy(content = c.copy(passkeys = c.passkeys + pk)))
                                }) {
                                    Icon(Icons.Default.Key, null, modifier = Modifier.size(16.dp).padding(end = 4.dp))
                                    Text("Generate Passkey")
                                }
                            }
                            c.passkeys.forEach { pk ->
                                Text("${pk.rpId} • ${pk.userName}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                }

                is ItemContent.Alias -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            DetailFieldRow("Alias Email", c.aliasEmail, onCopy = { onCopy("Alias", c.aliasEmail, false) })
                            if (c.forwardToEmail.isNotBlank()) DetailFieldRow("Forwards To", c.forwardToEmail, onCopy = { onCopy("Forwarding", c.forwardToEmail, false) })
                            if (c.domain.isNotBlank()) DetailFieldRow("Domain", c.domain)
                            val relayLabel = c.relayProvider.takeIf { it.isNotBlank() }
                                ?: "Local-only (requires catch-all domain or Settings relay for forwarding)"
                            DetailFieldRow("Forwarding Mode", relayLabel)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Status: ${if (c.isEnabled) "Active" else "Disabled"}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (onToggleAliasActive != null) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            onToggleAliasActive(item, !c.isEnabled)
                                                .onSuccess { updated ->
                                                    val next = (updated.content as? ItemContent.Alias)?.isEnabled ?: !c.isEnabled
                                                    statusMessage = if (next) "Alias forwarding enabled." else "Alias forwarding paused."
                                                }
                                                .onFailure { statusMessage = "Toggle failed: ${it.message}" }
                                        }
                                    }) {
                                        Text(if (c.isEnabled) "Pause" else "Activate")
                                    }
                                }
                            }
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                }

                is ItemContent.CreditCard -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            DetailFieldRow("Brand", c.brand.name)
                            if (c.cardHolder.isNotBlank()) DetailFieldRow("Cardholder", c.cardHolder, onCopy = { onCopy("Cardholder", c.cardHolder, false) })
                            if (c.number.isNotBlank()) DetailFieldRow("Card Number", c.number, isSecret = true, onCopy = { onCopy("Card Number", c.number, true) })
                            if (c.expirationDate.isNotBlank()) DetailFieldRow("Expiration", c.expirationDate, onCopy = { onCopy("Expiration", c.expirationDate, false) })
                            if (c.cvv.isNotBlank()) DetailFieldRow("CVV", c.cvv, isSecret = true, onCopy = { onCopy("CVV", c.cvv, true) })
                            if (c.pin.isNotBlank()) DetailFieldRow("PIN", c.pin, isSecret = true, onCopy = { onCopy("PIN", c.pin, true) })
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                }

                is ItemContent.Note -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailFieldRow("Note Content", c.text, onCopy = { onCopy("Note", c.text, true) })
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                }

                is ItemContent.Identity -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Personal", fontWeight = FontWeight.Bold)
                            if (c.personal.fullName.isNotBlank()) DetailFieldRow("Full Name", c.personal.fullName, onCopy = { onCopy("Name", c.personal.fullName, false) })
                            if (c.personal.email.isNotBlank()) DetailFieldRow("Email", c.personal.email, onCopy = { onCopy("Email", c.personal.email, false) })
                            if (c.personal.phoneNumber.isNotBlank()) DetailFieldRow("Phone", c.personal.phoneNumber, onCopy = { onCopy("Phone", c.personal.phoneNumber, false) })
                            if (c.personal.birthdate.isNotBlank()) DetailFieldRow("Birthdate", c.personal.birthdate)
                            HorizontalDivider()
                            Text("Address", fontWeight = FontWeight.Bold)
                            val addr = listOf(c.address.streetAddress, c.address.city, c.address.stateOrProvince, c.address.zipOrPostalCode, c.address.countryOrRegion)
                                .filter { it.isNotBlank() }.joinToString(", ")
                            if (addr.isNotBlank()) DetailFieldRow("Address", addr, onCopy = { onCopy("Address", addr, false) })
                            HorizontalDivider()
                            Text("Contact & Work", fontWeight = FontWeight.Bold)
                            if (c.contact.socialSecurityNumber.isNotBlank()) DetailFieldRow("SSN", c.contact.socialSecurityNumber, isSecret = true, onCopy = { onCopy("SSN", c.contact.socialSecurityNumber, true) })
                            if (c.contact.passportNumber.isNotBlank()) DetailFieldRow("Passport", c.contact.passportNumber, isSecret = true, onCopy = { onCopy("Passport", c.contact.passportNumber, true) })
                            if (c.contact.licenseNumber.isNotBlank()) DetailFieldRow("License", c.contact.licenseNumber, isSecret = true, onCopy = { onCopy("License", c.contact.licenseNumber, true) })
                            if (c.contact.website.isNotBlank()) DetailFieldRow("Website", c.contact.website, onCopy = { onCopy("Website", c.contact.website, false) })
                            if (c.work.company.isNotBlank()) DetailFieldRow("Company", c.work.company)
                            if (c.work.jobTitle.isNotBlank()) DetailFieldRow("Job Title", c.work.jobTitle)
                            if (c.work.workEmail.isNotBlank()) DetailFieldRow("Work Email", c.work.workEmail, onCopy = { onCopy("Work Email", c.work.workEmail, false) })
                            if (c.work.workPhoneNumber.isNotBlank()) DetailFieldRow("Work Phone", c.work.workPhoneNumber, onCopy = { onCopy("Work Phone", c.work.workPhoneNumber, false) })
                        }
                    }
                    val identityCustom = c.personal.customFields + c.address.customFields + c.contact.customFields + c.work.customFields
                    CustomFieldsBlock(identityCustom, nowEpochSec, onCopy)
                    ExtraSectionsBlock(c.extraSections, nowEpochSec, onCopy)
                }

                is ItemContent.WifiNetwork -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            DetailFieldRow("SSID", c.ssid, onCopy = { onCopy("SSID", c.ssid, false) })
                            DetailFieldRow("Security", c.securityType.name)
                            if (c.password.isNotBlank()) DetailFieldRow("Password", c.password, isSecret = true, onCopy = { onCopy("Wi-Fi Password", c.password, true) })
                            Button(onClick = { showWifiQr = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.QrCode2, null, modifier = Modifier.padding(end = 8.dp))
                                Text("Show Wi-Fi QR Code")
                            }
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                    ExtraSectionsBlock(c.extraSections, nowEpochSec, onCopy)
                }

                is ItemContent.SshKey -> {
                    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = categoryColor(item.content.category)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            DetailFieldRow("Key Type", c.keyType.name)
                            if (c.fingerprint.isNotBlank()) DetailFieldRow("Fingerprint", c.fingerprint, onCopy = { onCopy("Fingerprint", c.fingerprint, false) })
                            if (c.publicKey.isNotBlank()) DetailFieldRow("Public Key", c.publicKey, monospace = true, onCopy = { onCopy("Public Key", c.publicKey, false) })
                            if (c.privateKey.isNotBlank()) DetailFieldRow("Private Key", c.privateKey, isSecret = true, monospace = true, onCopy = { onCopy("Private Key", c.privateKey, true) })
                            if (c.passphrase.isNotBlank()) DetailFieldRow("Passphrase", c.passphrase, isSecret = true, onCopy = { onCopy("Passphrase", c.passphrase, true) })
                        }
                    }
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                    ExtraSectionsBlock(c.extraSections, nowEpochSec, onCopy)
                }

                is ItemContent.Custom -> {
                    CustomFieldsBlock(c.customFields, nowEpochSec, onCopy)
                    ExtraSectionsBlock(c.extraSections, nowEpochSec, onCopy)
                }
            }

            if (item.note.isNotBlank()) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        DetailFieldRow("Notes", item.note, onCopy = { onCopy("Note", item.note, false) })
                    }
                }
            }

            // Encrypted Attachments
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = ProtonViolet) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Encrypted Attachments (${item.attachments.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        TextButton(onClick = {
                            onBeforeExternalLaunch()
                            runCatching { attachLauncher.launch(arrayOf("*/*")) }
                                .onFailure { statusMessage = "Could not open file picker: ${it.message}" }
                        }) {
                            Icon(Icons.Default.AttachFile, null, modifier = Modifier.size(16.dp).padding(end = 4.dp))
                            Text("Attach File")
                        }
                    }
                    item.attachments.forEach { meta ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(meta.fileName, style = MaterialTheme.typography.bodyMedium)
                                Text("${meta.sizeBytes} bytes • ${meta.chunkCount} AES-GCM chunk(s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (onDecryptAttachmentBytes != null && isPreviewableAttachment(meta)) {
                                TextButton(onClick = {
                                    scope.launch {
                                        onDecryptAttachmentBytes(meta)
                                            .onSuccess { bytes -> previewPayload = meta to bytes }
                                            .onFailure { statusMessage = "Preview failed: ${it.message}" }
                                    }
                                }) { Text("Preview") }
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    onDecryptAttachment(meta).onSuccess { file ->
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, meta.mimeType)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        onBeforeExternalLaunch()
                                        runCatching { context.startActivity(Intent.createChooser(viewIntent, "Open Attachment")) }
                                            .onFailure { statusMessage = "Decrypted to ${file.name}" }
                                    }.onFailure { statusMessage = "Decrypt failed: ${it.message}" }
                                }
                            }) { Text("Open") }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { showHistory = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.History, null, modifier = Modifier.size(18.dp).padding(end = 6.dp))
                    Text("History (${item.revisions.size})")
                }
                if (item.content is ItemContent.Login) {
                    OutlinedButton(onClick = { showExclusions = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Shield, null, modifier = Modifier.size(18.dp).padding(end = 6.dp))
                        Text("Monitor Checks")
                    }
                }
            }
            if (onExportEncryptedItem != null) {
                OutlinedButton(onClick = { showShareDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp).padding(end = 6.dp))
                    Text("Share Encrypted Item (.passforge.enc.json)")
                }
            }

            Text(
                text = "Revision ${item.revision} • Updated ${DateFormat.getDateTimeInstance().format(Date(item.updatedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showWifiQr && item.content is ItemContent.WifiNetwork) {
        val w = item.content as ItemContent.WifiNetwork
        val enc = when (w.securityType) {
            com.passforge.core.domain.WifiSecurityType.Open -> "nopass"
            com.passforge.core.domain.WifiSecurityType.WEP -> "WEP"
            else -> "WPA"
        }
        val qrPayload = buildWifiQrPayload(
            securityType = enc,
            ssid = w.ssid,
            password = w.password,
            isHidden = w.isHidden
        )
        AlertDialog(
            onDismissRequest = { showWifiQr = false },
            title = { Text("Scan to Join ${w.ssid}") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    QrCodeImage(content = qrPayload)
                }
            },
            confirmButton = { TextButton(onClick = { showWifiQr = false }) { Text("Close") } }
        )
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("Item Revision History") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (item.revisions.isEmpty()) {
                        Text("No prior revisions yet. Edits are automatically snapshotted here.")
                    } else {
                        item.revisions.forEach { rev: ItemRevisionSnapshot ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Rev #${rev.revision}: ${rev.title}", fontWeight = FontWeight.SemiBold)
                                        Text(DateFormat.getDateTimeInstance().format(Date(rev.modifiedAt)), style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(onClick = {
                                        onSaveUpdatedItem(
                                            item.copy(
                                                title = rev.title,
                                                note = rev.note,
                                                content = rev.content,
                                                tags = if (rev.tags.isNotEmpty()) rev.tags else item.tags
                                            )
                                        )
                                        showHistory = false
                                    }) { Text("Restore") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Close") } }
        )
    }

    if (showExclusions) {
        AlertDialog(
            onDismissRequest = { showExclusions = false },
            title = { Text("Exclude from Security Monitor") },
            text = {
                Column {
                    SecurityCheckExclusion.entries.forEach { excl ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(checked = excl in item.exclusions, onCheckedChange = { onToggleExclusion(excl) })
                            Text(excl.name)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExclusions = false }) { Text("Done") } }
        )
    }

    previewPayload?.let { (meta, bytes) ->
        val isImage = meta.mimeType.startsWith("image/", ignoreCase = true) ||
            meta.fileName.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp") }
        AlertDialog(
            onDismissRequest = { previewPayload = null },
            title = { Text("In-Memory Preview: ${meta.fileName}") },
            text = {
                if (isImage) {
                    val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = meta.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp)
                        )
                    } else {
                        Text("Could not decode image data.")
                    }
                } else {
                    val previewText = remember(bytes) { bytes.decodeToString().take(8192) }
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(previewText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { previewPayload = null }) { Text("Close") } }
        )
    }

    if (showShareDialog && onExportEncryptedItem != null) {
        var pw by remember { mutableStateOf("") }
        var shareErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Share Encrypted Item") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Protect \"${item.title}\" with a one-time passphrase so only the recipient can import or decrypt it.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it; shareErr = null },
                        label = { Text("Share passphrase (4+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = shareErr != null
                    )
                    shareErr?.let { err -> Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pw.length < 4) {
                        shareErr = "Passphrase must be at least 4 characters."
                    } else {
                        scope.launch {
                            onExportEncryptedItem(pw).onSuccess { json ->
                                showShareDialog = false
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_SUBJECT, "${item.title}.passforge.enc.json")
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                onBeforeExternalLaunch()
                                runCatching { context.startActivity(Intent.createChooser(sendIntent, "Share Encrypted Item")) }
                                    .onFailure { onCopy("Encrypted Item", json, true) }
                            }.onFailure { shareErr = it.message ?: "Share export failed" }
                        }
                    }
                }) { Text("Share") }
            },
            dismissButton = { TextButton(onClick = { showShareDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DetailFieldRow(
    label: String,
    value: String,
    isSecret: Boolean = false,
    monospace: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    var revealed by remember { mutableStateOf(!isSecret) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = if (revealed) value else "••••••••••••",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default
            )
        }
        if (isSecret) {
            IconButton(onClick = { revealed = !revealed }) {
                Icon(if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle visibility")
            }
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, "Copy")
            }
        }
    }
}

@Composable
private fun TotpLiveCard(
    label: String,
    uriOrSecret: String,
    epochSec: Long,
    onCopy: (String) -> Unit
) {
    val result = remember(uriOrSecret, epochSec) { TotpEngine.generateCode(uriOrSecret, epochSec) }
    GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), accentColor = CyanAurora) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            result.fold(
                onSuccess = { code ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = code.code.chunked(3).joinToString(" "),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${code.remainingSeconds}s", style = MaterialTheme.typography.labelMedium)
                            IconButton(onClick = { onCopy(code.code) }) {
                                Icon(Icons.Default.ContentCopy, "Copy 2FA Code")
                            }
                        }
                    }
                    LinearProgressIndicator(progress = { code.progress }, modifier = Modifier.fillMaxWidth())
                },
                onFailure = { err ->
                    Text("Invalid TOTP: ${err.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            )
        }
    }
}

@Composable
private fun CustomFieldsBlock(
    fields: List<CustomField>,
    epochSec: Long,
    onCopy: (String, String, Boolean) -> Unit
) {
    if (fields.isEmpty()) return
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Custom Fields", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            fields.forEach { field ->
                when (field.type) {
                    CustomFieldType.Text -> DetailFieldRow(field.label, field.textValue, onCopy = { onCopy(field.label, field.textValue, false) })
                    CustomFieldType.Hidden -> DetailFieldRow(field.label, field.textValue, isSecret = true, onCopy = { onCopy(field.label, field.textValue, true) })
                    CustomFieldType.Totp -> TotpLiveCard(field.label, field.textValue, epochSec) { onCopy(field.label, it, true) }
                    CustomFieldType.Date -> {
                        val formatted = field.dateEpochMillis?.let { DateFormat.getDateInstance().format(Date(it)) } ?: field.textValue
                        DetailFieldRow(field.label, formatted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraSectionsBlock(
    sections: List<ExtraSection>,
    epochSec: Long,
    onCopy: (String, String, Boolean) -> Unit
) {
    sections.forEach { sec ->
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sec.title.ifBlank { "Section" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                sec.fields.forEach { f ->
                    when (f.type) {
                        CustomFieldType.Totp -> TotpLiveCard(f.label, f.textValue, epochSec) { onCopy(f.label, it, true) }
                        CustomFieldType.Hidden -> DetailFieldRow(f.label, f.textValue, isSecret = true, onCopy = { onCopy(f.label, f.textValue, true) })
                        else -> DetailFieldRow(f.label, f.textValue, onCopy = { onCopy(f.label, f.textValue, false) })
                    }
                }
            }
        }
    }
}

internal fun isPreviewableAttachment(meta: AttachmentMeta): Boolean {
    val mime = meta.mimeType.lowercase()
    val name = meta.fileName.lowercase()
    return mime.startsWith("image/") ||
        mime.startsWith("text/") ||
        mime == "application/json" ||
        listOf(".png", ".jpg", ".jpeg", ".webp", ".txt", ".json", ".csv", ".pem", ".pub", ".md", ".log").any { name.endsWith(it) }
}

internal fun escapeWifiQrField(value: String): String = buildString(value.length) {
    for (ch in value) {
        if (ch == '\\' || ch == ';' || ch == ',' || ch == '"' || ch == ':') {
            append('\\')
        }
        append(ch)
    }
}

internal fun buildWifiQrPayload(
    securityType: String,
    ssid: String,
    password: String,
    isHidden: Boolean
): String {
    val s = escapeWifiQrField(ssid)
    val p = escapeWifiQrField(password)
    return "WIFI:T:$securityType;S:$s;P:$p;H:$isHidden;;"
}
