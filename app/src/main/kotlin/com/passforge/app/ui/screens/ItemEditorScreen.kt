package com.passforge.app.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.passforge.app.data.VaultAuthState
import com.passforge.app.ui.theme.GlassCard
import com.passforge.app.ui.theme.ProtonViolet
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.totp.TotpEngine
import com.passforge.core.totp.TotpSpec
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.alias.RelayAliasResult
import com.passforge.core.domain.AddressDetails
import com.passforge.core.domain.ContactDetails
import com.passforge.core.domain.CreditCardBrand
import com.passforge.core.domain.CustomField
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.ItemCategory
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.PersonalDetails
import com.passforge.core.domain.SshKeyType
import com.passforge.core.domain.VaultItem
import com.passforge.core.domain.WifiSecurityType
import com.passforge.core.domain.WorkDetails
import com.passforge.core.generators.PasswordGenerator
import com.passforge.core.generators.RandomPasswordOptions
import com.passforge.core.generators.SshKeyGenerator
import com.passforge.core.generators.UsernameGenerator
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorScreen(
    existingItem: VaultItem?,
    initialCategory: ItemCategory,
    initialVaultId: String,
    initialFolderId: String?,
    defaultAliasDomain: String,
    unlocked: VaultAuthState.Unlocked,
    onBack: () -> Unit,
    onSave: (VaultItem) -> Unit,
    relayProvider: AliasRelayProvider = AliasRelayProvider.LocalOnly,
    hasRelayToken: Boolean = false,
    onBeforeExternalLaunch: () -> Unit = {},
    onProvisionRelayAlias: (suspend (hint: String, note: String) -> Result<RelayAliasResult>)? = null
) {
    val scope = rememberCoroutineScope()
    val category = existingItem?.content?.category ?: initialCategory
    var title by remember { mutableStateOf(existingItem?.title.orEmpty()) }
    var note by remember { mutableStateOf(existingItem?.note.orEmpty()) }
    var selectedVaultId by remember { mutableStateOf(existingItem?.vaultId ?: initialVaultId) }
    var selectedFolderId by remember { mutableStateOf(existingItem?.folderId ?: initialFolderId) }
    var tagsText by remember { mutableStateOf(existingItem?.tags?.joinToString(", ").orEmpty()) }
    var requireAuthPrompt by remember { mutableStateOf(existingItem?.requireAuthPrompt ?: false) }

    val context = LocalContext.current
    var migrationChoices by remember { mutableStateOf<List<TotpSpec>>(emptyList()) }
    var scanError by remember { mutableStateOf<String?>(null) }

    // Login state
    val initLogin = existingItem?.content as? ItemContent.Login
    var loginEmail by remember { mutableStateOf(initLogin?.email.orEmpty()) }
    var loginUsername by remember { mutableStateOf(initLogin?.username.orEmpty()) }
    var loginPassword by remember { mutableStateOf(initLogin?.password.orEmpty()) }
    var loginWebsites by remember { mutableStateOf(initLogin?.websites?.joinToString("\n").orEmpty()) }
    var loginPackages by remember { mutableStateOf(initLogin?.packageNames?.joinToString(",").orEmpty()) }
    var loginTotp by remember { mutableStateOf(initLogin?.totpUri.orEmpty()) }

    // Alias state
    val initAlias = existingItem?.content as? ItemContent.Alias
    var aliasEmail by remember { mutableStateOf(initAlias?.aliasEmail.orEmpty()) }
    var aliasForward by remember { mutableStateOf(initAlias?.forwardToEmail.orEmpty()) }
    var aliasDomain by remember { mutableStateOf(initAlias?.domain?.ifBlank { defaultAliasDomain } ?: defaultAliasDomain) }
    var aliasEnabled by remember { mutableStateOf(initAlias?.isEnabled ?: true) }
    var aliasRelayProvider by remember { mutableStateOf(initAlias?.relayProvider.orEmpty()) }
    var aliasRelayId by remember { mutableStateOf(initAlias?.relayAliasId.orEmpty()) }
    var relayProvisionBusy by remember { mutableStateOf(false) }
    var relayProvisionMsg by remember { mutableStateOf<String?>(null) }

    // Card state
    val initCard = existingItem?.content as? ItemContent.CreditCard
    var cardHolder by remember { mutableStateOf(initCard?.cardHolder.orEmpty()) }
    var cardNumber by remember { mutableStateOf(initCard?.number.orEmpty()) }
    var cardCvv by remember { mutableStateOf(initCard?.cvv.orEmpty()) }
    var cardPin by remember { mutableStateOf(initCard?.pin.orEmpty()) }
    var cardExp by remember { mutableStateOf(initCard?.expirationDate.orEmpty()) }
    var cardBrand by remember { mutableStateOf(initCard?.brand ?: CreditCardBrand.Visa) }

    // Note state
    val initNote = existingItem?.content as? ItemContent.Note
    var noteBody by remember { mutableStateOf(initNote?.text.orEmpty()) }

    // Identity state
    val initId = existingItem?.content as? ItemContent.Identity
    var idFullName by remember { mutableStateOf(initId?.personal?.fullName.orEmpty()) }
    var idEmail by remember { mutableStateOf(initId?.personal?.email.orEmpty()) }
    var idPhone by remember { mutableStateOf(initId?.personal?.phoneNumber.orEmpty()) }
    var idBirthdate by remember { mutableStateOf(initId?.personal?.birthdate.orEmpty()) }
    var idStreet by remember { mutableStateOf(initId?.address?.streetAddress.orEmpty()) }
    var idCity by remember { mutableStateOf(initId?.address?.city.orEmpty()) }
    var idState by remember { mutableStateOf(initId?.address?.stateOrProvince.orEmpty()) }
    var idZip by remember { mutableStateOf(initId?.address?.zipOrPostalCode.orEmpty()) }
    var idCountry by remember { mutableStateOf(initId?.address?.countryOrRegion.orEmpty()) }
    var idSsn by remember { mutableStateOf(initId?.contact?.socialSecurityNumber.orEmpty()) }
    var idPassport by remember { mutableStateOf(initId?.contact?.passportNumber.orEmpty()) }
    var idCompany by remember { mutableStateOf(initId?.work?.company.orEmpty()) }
    var idJob by remember { mutableStateOf(initId?.work?.jobTitle.orEmpty()) }

    // WiFi state
    val initWifi = existingItem?.content as? ItemContent.WifiNetwork
    var wifiSsid by remember { mutableStateOf(initWifi?.ssid.orEmpty()) }
    var wifiPass by remember { mutableStateOf(initWifi?.password.orEmpty()) }
    var wifiSec by remember { mutableStateOf(initWifi?.securityType ?: WifiSecurityType.WPA2) }
    var wifiHidden by remember { mutableStateOf(initWifi?.isHidden ?: false) }

    // SSH state
    val initSsh = existingItem?.content as? ItemContent.SshKey
    var sshType by remember { mutableStateOf(initSsh?.keyType ?: SshKeyType.Ed25519) }
    var sshPub by remember { mutableStateOf(initSsh?.publicKey.orEmpty()) }
    var sshPriv by remember { mutableStateOf(initSsh?.privateKey.orEmpty()) }
    var sshPass by remember { mutableStateOf(initSsh?.passphrase.orEmpty()) }
    var sshFp by remember { mutableStateOf(initSsh?.fingerprint.orEmpty()) }

    // Custom fields
    val initialCustomFields = when (val c = existingItem?.content) {
        is ItemContent.Login -> c.customFields
        is ItemContent.Alias -> c.customFields
        is ItemContent.CreditCard -> c.customFields
        is ItemContent.Note -> c.customFields
        is ItemContent.WifiNetwork -> c.customFields
        is ItemContent.SshKey -> c.customFields
        is ItemContent.Custom -> c.customFields
        else -> emptyList()
    }
    val customFields = remember { mutableStateListOf<CustomField>().apply { addAll(initialCustomFields) } }

    fun buildAndSave() {
        val cfList = customFields.toList()
        val content: ItemContent = when (category) {
            ItemCategory.Login -> ItemContent.Login(
                email = loginEmail.trim(),
                username = loginUsername.trim(),
                password = loginPassword,
                websites = loginWebsites.lines().map { it.trim() }.filter { it.isNotEmpty() },
                packageNames = loginPackages.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                totpUri = loginTotp.trim(),
                passkeys = initLogin?.passkeys.orEmpty(),
                customFields = cfList
            )
            ItemCategory.Alias -> ItemContent.Alias(
                aliasEmail = aliasEmail.trim().ifEmpty { UsernameGenerator.generateAliasEmail(title, aliasDomain) },
                forwardToEmail = aliasForward.trim(),
                domain = aliasDomain.trim(),
                isEnabled = aliasEnabled,
                customFields = cfList,
                relayProvider = aliasRelayProvider,
                relayAliasId = aliasRelayId
            )
            ItemCategory.CreditCard -> ItemContent.CreditCard(
                cardHolder = cardHolder.trim(),
                number = cardNumber.trim(),
                cvv = cardCvv.trim(),
                pin = cardPin.trim(),
                brand = cardBrand,
                expirationDate = cardExp.trim(),
                customFields = cfList
            )
            ItemCategory.Note -> ItemContent.Note(text = noteBody, customFields = cfList)
            ItemCategory.Identity -> ItemContent.Identity(
                personal = (initId?.personal ?: PersonalDetails()).copy(
                    fullName = idFullName,
                    email = idEmail,
                    phoneNumber = idPhone,
                    birthdate = idBirthdate
                ),
                address = (initId?.address ?: AddressDetails()).copy(
                    streetAddress = idStreet,
                    city = idCity,
                    stateOrProvince = idState,
                    zipOrPostalCode = idZip,
                    countryOrRegion = idCountry
                ),
                contact = (initId?.contact ?: ContactDetails()).copy(
                    socialSecurityNumber = idSsn,
                    passportNumber = idPassport
                ),
                work = (initId?.work ?: WorkDetails()).copy(
                    company = idCompany,
                    jobTitle = idJob
                ),
                extraSections = initId?.extraSections.orEmpty()
            )
            ItemCategory.WifiNetwork -> ItemContent.WifiNetwork(
                ssid = wifiSsid.trim(),
                password = wifiPass,
                securityType = wifiSec,
                isHidden = wifiHidden,
                customFields = cfList
            )
            ItemCategory.SshKey -> ItemContent.SshKey(
                keyType = sshType,
                publicKey = sshPub.trim(),
                privateKey = sshPriv.trim(),
                passphrase = sshPass,
                fingerprint = sshFp.trim(),
                customFields = cfList
            )
            ItemCategory.Custom -> ItemContent.Custom(customFields = cfList)
        }

        val now = System.currentTimeMillis()
        val parsedTags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val item = (existingItem ?: VaultItem(
            id = UUID.randomUUID().toString(),
            vaultId = selectedVaultId,
            folderId = selectedFolderId,
            title = "",
            content = content,
            createdAt = now,
            updatedAt = now
        )).copy(
            vaultId = selectedVaultId,
            folderId = selectedFolderId,
            title = title.trim().ifEmpty { "Untitled ${category.name}" },
            note = note,
            content = content,
            tags = parsedTags,
            requireAuthPrompt = requireAuthPrompt
        )
        onSave(item)
    }

    val qrScannerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scanned = result.data?.getStringExtra(QrScannerActivity.EXTRA_SCANNED_QR).orEmpty()
        if (scanned.isBlank()) return@rememberLauncherForActivityResult
        TotpEngine.parseOtpAuthOrMigration(scanned)
            .onSuccess { specs ->
                scanError = null
                if (specs.size == 1) {
                    loginTotp = specs.first().toOtpAuthUri()
                } else {
                    migrationChoices = specs
                }
            }
            .onFailure { scanError = it.message ?: "Unrecognized QR secret" }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                colors = glassTopAppBarColors(),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = { Text(if (existingItem == null) "New ${category.name}" else "Edit ${category.name}", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { buildAndSave() }) {
                        Icon(Icons.Default.Check, "Save")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VaultAndFolderPicker(
                unlocked = unlocked,
                selectedVaultId = selectedVaultId,
                selectedFolderId = selectedFolderId,
                onSelectVault = { vId -> selectedVaultId = vId; selectedFolderId = null },
                onSelectFolder = { fId -> selectedFolderId = fId }
            )

            val fieldColors = glassTextFieldColors()
            val fieldShape = RoundedCornerShape(16.dp)

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            when (category) {
                ItemCategory.Login -> {
                    OutlinedTextField(value = loginEmail, onValueChange = { loginEmail = it }, label = { Text("Email") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = loginUsername,
                        onValueChange = { loginUsername = it },
                        label = { Text("Username") },
                        shape = fieldShape,
                        colors = fieldColors,
                        trailingIcon = {
                            IconButton(onClick = { loginUsername = UsernameGenerator.generateUsername() }) {
                                Icon(Icons.Default.AutoAwesome, "Generate Username")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = loginPassword,
                        onValueChange = { loginPassword = it },
                        label = { Text("Password") },
                        shape = fieldShape,
                        colors = fieldColors,
                        trailingIcon = {
                            IconButton(onClick = { loginPassword = PasswordGenerator.generateRandom(RandomPasswordOptions(length = 20)) }) {
                                Icon(Icons.Default.AutoAwesome, "Generate Password")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = loginTotp,
                        onValueChange = { loginTotp = it; scanError = null },
                        label = { Text("2FA Secret or otpauth:// URI") },
                        singleLine = true,
                        shape = fieldShape,
                        colors = fieldColors,
                        trailingIcon = {
                            IconButton(onClick = {
                                onBeforeExternalLaunch()
                                qrScannerLauncher.launch(Intent(context, QrScannerActivity::class.java))
                            }) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan 2FA QR")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    scanError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(value = loginWebsites, onValueChange = { loginWebsites = it }, label = { Text("Websites (one per line)") }, minLines = 2, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = loginPackages, onValueChange = { loginPackages = it }, label = { Text("Android Package Names (comma-separated)") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                }

                ItemCategory.Alias -> {
                    if (relayProvider != AliasRelayProvider.LocalOnly && hasRelayToken && onProvisionRelayAlias != null) {
                        Button(
                            enabled = !relayProvisionBusy,
                            onClick = {
                                relayProvisionBusy = true
                                relayProvisionMsg = null
                                scope.launch {
                                    onProvisionRelayAlias(title, note)
                                        .onSuccess { res ->
                                            aliasEmail = res.email
                                            aliasForward = res.forwardToEmail
                                            aliasDomain = res.domain
                                            aliasEnabled = res.enabled
                                            aliasRelayProvider = res.provider.name
                                            aliasRelayId = res.remoteId
                                            relayProvisionMsg = "Provisioned forwarding alias via ${res.provider.label}"
                                        }
                                        .onFailure { relayProvisionMsg = "Relay failed: ${it.message}" }
                                    relayProvisionBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (relayProvisionBusy) "Provisioning Alias..." else "Generate Real Forwarding Alias (${relayProvider.label})")
                        }
                    } else {
                        Text(
                            "Local placeholder mode: emails are only forwarded if your domain has external catch-all routing or a Relay Provider is set in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    relayProvisionMsg?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    OutlinedTextField(value = aliasDomain, onValueChange = { aliasDomain = it }, label = { Text("Alias Domain") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = aliasEmail,
                        onValueChange = { aliasEmail = it },
                        label = { Text("Alias Email") },
                        shape = fieldShape,
                        colors = fieldColors,
                        trailingIcon = {
                            IconButton(onClick = { aliasEmail = UsernameGenerator.generateAliasEmail(title, aliasDomain) }) {
                                Icon(Icons.Default.AutoAwesome, "Generate Alias")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = aliasForward, onValueChange = { aliasForward = it }, label = { Text("Forward To Email") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = aliasEnabled, onCheckedChange = { aliasEnabled = it })
                        Text("Alias Active")
                    }
                }

                ItemCategory.CreditCard -> {
                    EnumDropdown("Card Brand", CreditCardBrand.entries, cardBrand) { cardBrand = it }
                    OutlinedTextField(value = cardHolder, onValueChange = { cardHolder = it }, label = { Text("Cardholder Name") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cardNumber, onValueChange = { cardNumber = it }, label = { Text("Card Number") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = cardExp, onValueChange = { cardExp = it }, label = { Text("MM/YY") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cardCvv, onValueChange = { cardCvv = it }, label = { Text("CVV") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cardPin, onValueChange = { cardPin = it }, label = { Text("PIN") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                    }
                }

                ItemCategory.Note -> {
                    OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Secure Note") }, minLines = 5, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                }

                ItemCategory.Identity -> {
                    OutlinedTextField(value = idFullName, onValueChange = { idFullName = it }, label = { Text("Full Name") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idEmail, onValueChange = { idEmail = it }, label = { Text("Email") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idPhone, onValueChange = { idPhone = it }, label = { Text("Phone") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idBirthdate, onValueChange = { idBirthdate = it }, label = { Text("Birthdate") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idStreet, onValueChange = { idStreet = it }, label = { Text("Street Address") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = idCity, onValueChange = { idCity = it }, label = { Text("City") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = idState, onValueChange = { idState = it }, label = { Text("State") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = idZip, onValueChange = { idZip = it }, label = { Text("Postal Code") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = idCountry, onValueChange = { idCountry = it }, label = { Text("Country") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = idSsn, onValueChange = { idSsn = it }, label = { Text("SSN / National ID") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idPassport, onValueChange = { idPassport = it }, label = { Text("Passport Number") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idCompany, onValueChange = { idCompany = it }, label = { Text("Company") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = idJob, onValueChange = { idJob = it }, label = { Text("Job Title") }, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                }

                ItemCategory.WifiNetwork -> {
                    OutlinedTextField(value = wifiSsid, onValueChange = { wifiSsid = it }, label = { Text("SSID (Network Name)") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    EnumDropdown("Security", WifiSecurityType.entries, wifiSec) { wifiSec = it }
                    OutlinedTextField(value = wifiPass, onValueChange = { wifiPass = it }, label = { Text("Wi-Fi Password") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = wifiHidden, onCheckedChange = { wifiHidden = it })
                        Text("Hidden SSID")
                    }
                }

                ItemCategory.SshKey -> {
                    EnumDropdown("Key Algorithm", SshKeyType.entries, sshType) { sshType = it }
                    OutlinedButton(
                        onClick = {
                            val generated = SshKeyGenerator.generate(sshType, title.ifBlank { "passforge" })
                            sshPub = generated.publicKey
                            sshPriv = generated.privateKeyPem
                            sshFp = generated.fingerprint
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.padding(end = 8.dp))
                        Text("Generate ${sshType.name} Keypair")
                    }
                    OutlinedTextField(value = sshFp, onValueChange = { sshFp = it }, label = { Text("Fingerprint") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sshPub, onValueChange = { sshPub = it }, label = { Text("Public Key") }, minLines = 2, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sshPriv, onValueChange = { sshPriv = it }, label = { Text("Private Key") }, minLines = 4, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sshPass, onValueChange = { sshPass = it }, label = { Text("Key Passphrase (optional)") }, singleLine = true, shape = fieldShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                }

                ItemCategory.Custom -> Unit
            }

            if (category != ItemCategory.Identity) {
                CustomFieldsEditor(customFields)
            }

            OutlinedTextField(
                value = tagsText,
                onValueChange = { tagsText = it },
                label = { Text("Tags (comma-separated, e.g. work, bank)") },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Require Authentication Prompt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Prompt biometric/PIN before viewing or copying this item",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = requireAuthPrompt, onCheckedChange = { requireAuthPrompt = it })
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Extra Notes") },
                minLines = 2,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Button(onClick = { buildAndSave() }, modifier = Modifier.fillMaxWidth()) {
                Text("Save Item")
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (migrationChoices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { migrationChoices = emptyList() },
            title = { Text("Select 2FA Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    migrationChoices.forEach { spec ->
                        OutlinedButton(
                            onClick = {
                                loginTotp = spec.toOtpAuthUri()
                                migrationChoices = emptyList()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(listOf(spec.issuer, spec.label).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { spec.secretBase32.take(12) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { migrationChoices = emptyList() }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultAndFolderPicker(
    unlocked: VaultAuthState.Unlocked,
    selectedVaultId: String,
    selectedFolderId: String?,
    onSelectVault: (String) -> Unit,
    onSelectFolder: (String?) -> Unit
) {
    var vaultExpanded by remember { mutableStateOf(false) }
    var folderExpanded by remember { mutableStateOf(false) }
    val selectedVault = unlocked.vaults.find { it.id == selectedVaultId }
    val folders = unlocked.folders.filter { it.vaultId == selectedVaultId }
    val selectedFolder = folders.find { it.id == selectedFolderId }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        ExposedDropdownMenuBox(expanded = vaultExpanded, onExpandedChange = { vaultExpanded = it }, modifier = Modifier.weight(1f)) {
            OutlinedTextField(
                value = selectedVault?.name ?: "Vault",
                onValueChange = {},
                readOnly = true,
                label = { Text("Vault") },
                shape = RoundedCornerShape(16.dp),
                colors = glassTextFieldColors(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vaultExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = vaultExpanded, onDismissRequest = { vaultExpanded = false }) {
                unlocked.vaults.forEach { v ->
                    DropdownMenuItem(text = { Text(v.name) }, onClick = { onSelectVault(v.id); vaultExpanded = false })
                }
            }
        }

        ExposedDropdownMenuBox(expanded = folderExpanded, onExpandedChange = { folderExpanded = it }, modifier = Modifier.weight(1f)) {
            OutlinedTextField(
                value = selectedFolder?.name ?: "No Folder",
                onValueChange = {},
                readOnly = true,
                label = { Text("Folder") },
                shape = RoundedCornerShape(16.dp),
                colors = glassTextFieldColors(),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = folderExpanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = folderExpanded, onDismissRequest = { folderExpanded = false }) {
                DropdownMenuItem(text = { Text("No Folder") }, onClick = { onSelectFolder(null); folderExpanded = false })
                folders.forEach { f ->
                    DropdownMenuItem(text = { Text(f.name) }, onClick = { onSelectFolder(f.id); folderExpanded = false })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T : Enum<T>> EnumDropdown(
    label: String,
    entries: List<T>,
    selected: T,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected.name,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            shape = RoundedCornerShape(16.dp),
            colors = glassTextFieldColors(),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            entries.forEach { item ->
                DropdownMenuItem(text = { Text(item.name) }, onClick = { onSelect(item); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CustomFieldsEditor(fields: MutableList<CustomField>) {
    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = ProtonViolet) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Custom Fields", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CustomFieldType.entries.forEach { type ->
                        TextButton(onClick = {
                            fields.add(CustomField(id = UUID.randomUUID().toString(), label = type.name, type = type))
                        }) { Text("+${type.name}") }
                    }
                }
            }
            fields.forEachIndexed { idx, field ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = field.label,
                        onValueChange = { fields[idx] = field.copy(label = it) },
                        label = { Text("Label") },
                        shape = RoundedCornerShape(14.dp),
                        colors = glassTextFieldColors(),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = field.textValue,
                        onValueChange = { fields[idx] = field.copy(textValue = it) },
                        label = { Text("Value (${field.type.name})") },
                        shape = RoundedCornerShape(14.dp),
                        colors = glassTextFieldColors(),
                        modifier = Modifier.weight(1.4f),
                        singleLine = true
                    )
                    IconButton(onClick = { fields.removeAt(idx) }) {
                        Icon(Icons.Default.Delete, "Remove")
                    }
                }
            }
        }
    }
}
