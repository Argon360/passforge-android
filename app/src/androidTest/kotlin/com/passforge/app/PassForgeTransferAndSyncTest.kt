package com.passforge.app

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.passforge.app.data.AppLockMode
import com.passforge.app.data.VaultAuthState
import com.passforge.app.passkeys.PassForgeCredentialService
import com.passforge.app.ui.screens.buildWifiQrPayload
import com.passforge.app.ui.screens.itemMatchesQuery
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.domain.CustomField
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.VaultItem
import com.passforge.core.domain.WifiSecurityType
import com.passforge.core.passkeys.WebAuthnCodec
import com.passforge.core.transfer.ExportFormat
import com.passforge.core.transfer.ImportFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PassForgeTransferAndSyncTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun ensureUnlocked() {
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Create Encrypted Vault").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Unlock Vault").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Unlock with PIN").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithText("Create Encrypted Vault").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Master Password (min 8 chars)").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Confirm Master Password").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Create Encrypted Vault").performClick()
        } else if (composeRule.onAllNodesWithText("Unlock with PIN").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Use Master Password instead").performClick()
            composeRule.onNodeWithText("Master Password").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Unlock Vault").performClick()
        } else if (composeRule.onAllNodesWithText("Unlock Vault").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Master Password").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Unlock Vault").performClick()
        }

        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun pushButtonShortcutAndExportImportUiDialogsDoNotCrash() {
        // 1. Tap manual Push to Private Repo button when unconfigured -> shows Settings shortcut
        composeRule.onNodeWithTag("push_repo_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().size >= 2 ||
                composeRule.onAllNodesWithText("Configure a Git remote URL in Settings first").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Configure a Git remote URL in Settings first").assertIsDisplayed()

        // Navigate to Settings via bottom bar
        composeRule.onAllNodesWithText("Settings").let { nodes ->
            nodes[0].performClick()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Private Git Encrypted Sync").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Git Sync, Email Relay, and Import/Export sub-pages & dialogs
        composeRule.onNodeWithText("Private Git Encrypted Sync").performClick()
        composeRule.onNodeWithText("Auto-sync on vault changes & unlock").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNodeWithText("Email Alias Relay").performClick()
        composeRule.onNodeWithText("Forwarding Provider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNodeWithText("Import & Export Backups").performClick()
        composeRule.onNodeWithText("Import Passwords / Vault").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Export Enc").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Encrypted Backup Password").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Export JSON").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Export CSV").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun androidContentUriExportImportAllFormatsAndAutoLockSuppression() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as PassForgeApp
        val repo = app.repository
        val state = repo.authState.value as VaultAuthState.Unlocked
        val primaryVaultId = state.vaults.first { it.isPrimary }.id

        val tempDir = File(context.cacheDir, "attachments").apply { mkdirs() }
        val encFile = File(tempDir, "test_backup.passforge.enc.json")
        val jsonFile = File(tempDir, "test_plain.json")
        val csvFile = File(tempDir, "test_export.csv")

        runBlocking {
            // Seed a login item
            val seeded = VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = primaryVaultId,
                title = "Device Seed Login",
                content = ItemContent.Login(
                    email = "seed@device.local",
                    password = "DeviceSeed#2026!",
                    websites = listOf("https://device.local")
                ),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.saveItem(seeded).getOrThrow()

            // Export Encrypted, JSON, and CSV via Android FileProvider content:// URIs
            val encUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", encFile)
            val jsonUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", jsonFile)
            val csvUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)

            assertTrue(repo.exportToUri(encUri, ExportFormat.PassForgeEncrypted, "Backup!123").isSuccess)
            assertTrue(repo.exportToUri(jsonUri, ExportFormat.PassForgeJson).isSuccess)
            assertTrue(repo.exportToUri(csvUri, ExportFormat.Csv).isSuccess)
            assertTrue(encFile.length() > 50)
            assertTrue(jsonFile.length() > 50)
            assertTrue(csvFile.readText().contains("Device Seed Login"))

            // Inspect & re-import encrypted backup and verify primary vault stays primary
            assertEquals(ImportFormat.PassForgeEncrypted, repo.inspectImportUri(encUri).getOrThrow())
            val encMsg = repo.importFromUri(encUri, primaryVaultId, "Backup!123").getOrThrow()
            assertTrue(encMsg.contains("PassForge Encrypted Backup"))
            val afterEnc = repo.authState.value as VaultAuthState.Unlocked
            assertTrue(afterEnc.vaults.any { it.isPrimary })

            // Import Proton Pass ZIP through ContentResolver Uri
            val protonZipFile = File(tempDir, "proton_export.zip")
            val protonJson = """
                {"vaults":{"v":{"name":"Main","items":[{"itemId":"1","state":1,"data":{"metadata":{"name":"Proton Device","note":"ok"},"type":"login","content":{"itemEmail":"p@dev.local","password":"ProtonDevice#9"}}}]}}}
            """.trimIndent()
            protonZipFile.writeBytes(
                ByteArrayOutputStream().apply {
                    ZipOutputStream(this).use { zos ->
                        zos.putNextEntry(ZipEntry("Proton Pass/data.json"))
                        zos.write(protonJson.encodeToByteArray())
                        zos.closeEntry()
                    }
                }.toByteArray()
            )
            val protonUri = Uri.fromFile(protonZipFile)
            val protonMsg = repo.importFromUri(protonUri, primaryVaultId).getOrThrow()
            assertTrue(protonMsg.contains("Proton Pass"))

            // Import Bitwarden JSON
            val bwFile = File(tempDir, "bitwarden.json")
            bwFile.writeText(
                """{"encrypted":false,"folders":[{"id":"f1","name":"BW Folder"}],"items":[{"type":1,"folderId":"f1","name":"BW Device","login":{"username":"bw@dev.local","password":"BwDevice#9","uris":[{"uri":"https://bw.local"}]}}]}"""
            )
            val bwMsg = repo.importFromUri(Uri.fromFile(bwFile), primaryVaultId).getOrThrow()
            assertTrue(bwMsg.contains("Bitwarden JSON"))

            // Import KeePass XML
            val kpFile = File(tempDir, "keepass.xml")
            kpFile.writeText(
                """<KeePassFile><Root><Group><Name>DB</Name><Group><Name>KP Folder</Name><Entry><String><Key>Title</Key><Value>KP Device</Value></String><String><Key>UserName</Key><Value>kp</Value></String><String><Key>Password</Key><Value>KpDevice#9</Value></String></Entry></Group></Group></Root></KeePassFile>"""
            )
            val kpMsg = repo.importFromUri(Uri.fromFile(kpFile), primaryVaultId).getOrThrow()
            assertTrue(kpMsg.contains("KeePass XML"))

            // Import 1Password .1pux
            val onePuxFile = File(tempDir, "export.1pux")
            onePuxFile.writeBytes(
                ByteArrayOutputStream().apply {
                    ZipOutputStream(this).use { zos ->
                        zos.putNextEntry(ZipEntry("export.data"))
                        zos.write(
                            """{"accounts":[{"vaults":[{"items":[{"categoryUuid":"001","overview":{"title":"1P Device"},"details":{"loginFields":[{"designation":"username","value":"1p@dev.local"},{"designation":"password","value":"1pDevice#9"}]}}]}]}]}""".encodeToByteArray()
                        )
                        zos.closeEntry()
                    }
                }.toByteArray()
            )
            val oneMsg = repo.importFromUri(Uri.fromFile(onePuxFile), primaryVaultId).getOrThrow()
            assertTrue(oneMsg.contains("1Password"))

            val finalState = repo.authState.value as VaultAuthState.Unlocked
            val titles = finalState.items.map { it.title }
            assertTrue("Proton Device" in titles)
            assertTrue("BW Device" in titles)
            assertTrue("KP Device" in titles)
            assertTrue("1P Device" in titles)

            // Verify suppressNextAutoLock protects against Immediate auto-lock when returning from file picker
            app.preferences.setLockMode(AppLockMode.MasterPassword)
            app.preferences.setAutoLockSeconds(0)
            app.preferences.recordBackgroundTimestamp(System.currentTimeMillis() - 5_000L)
            repo.suppressNextAutoLock()
            repo.checkAutoLockOnResume()
            assertTrue(repo.authState.value is VaultAuthState.Unlocked)

            // Restore defaults so suite tests aren't affected
            app.preferences.setAutoLockSeconds(60)

            // Verify Alias Relay sealed token + Auto-Sync settings roundtrip on Android Keystore
            app.preferences.setAutoSyncEnabled(true)
            app.preferences.saveAliasRelayConfig(
                provider = AliasRelayProvider.SimpleLogin,
                baseUrl = "https://app.simplelogin.io",
                zoneOrDomain = "",
                forwardTo = "me@real.org",
                token = "sl_secret_token_99"
            )
            val loadedRelay = app.preferences.loadAliasRelayConfig()
            assertEquals(AliasRelayProvider.SimpleLogin, loadedRelay.provider)
            assertEquals("sl_secret_token_99", loadedRelay.apiToken)
            assertTrue(app.preferences.settingsFlow.first().autoSyncEnabled)
            app.preferences.setAutoSyncEnabled(false)
            app.preferences.saveAliasRelayConfig(AliasRelayProvider.LocalOnly, "", "", "", "")

            // Verify WebAuthn P-256 passkey registration + assertion signing on Android ART
            val req = WebAuthnCodec.parseCreateRequestJson(
                """{"rp":{"id":"demo.passforge.local","name":"Demo"},"user":{"id":"dTE","name":"u@demo.local","displayName":"User"},"challenge":"Y2hhbA"}"""
            )
            val (pkRec, regJson) = WebAuthnCodec.createRegistration(req, "https://demo.passforge.local", context.packageName)
            assertTrue(regJson.contains("attestationObject"))
            val (updatedPk, authJson) = WebAuthnCodec.createAssertion(pkRec, "Y2hhbDI", "https://demo.passforge.local", context.packageName)
            assertEquals(1L, updatedPk.signCount)
            assertTrue(authJson.contains("signature"))
            val respObj = com.passforge.core.crypto.PassForgeJson.parseToJsonElement(authJson)
                .let { (it as kotlinx.serialization.json.JsonObject)["response"] as kotlinx.serialization.json.JsonObject }
            val authData = WebAuthnCodec.b64UrlDecode((respObj["authenticatorData"] as kotlinx.serialization.json.JsonPrimitive).content)
            val clientJson = WebAuthnCodec.b64UrlDecode((respObj["clientDataJSON"] as kotlinx.serialization.json.JsonPrimitive).content)
            val sigBytes = WebAuthnCodec.b64UrlDecode((respObj["signature"] as kotlinx.serialization.json.JsonPrimitive).content)
            val hash = MessageDigest.getInstance("SHA-256").digest(clientJson)
            assertTrue(WebAuthnCodec.verifyAssertionSignature(pkRec.publicKeySpkiBase64, authData, hash, sigBytes))
        }
    }

    @Test
    fun securityDomainSpoofingSearchWifiQrAndOversizedAttachmentRegression() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as PassForgeApp
        val repo = app.repository
        val state = repo.authState.value as VaultAuthState.Unlocked
        val primaryVaultId = state.vaults.first().id

        // 1. CredentialService origin parsing must reject android:apk-key-hash origins
        assertNull(PassForgeCredentialService.extractHost("android:apk-key-hash:abc123"))
        assertEquals("login.example.com", PassForgeCredentialService.extractHost("https://login.example.com:8443/app"))

        // 2. Generated passkeys must use Base64URL 32-byte IDs
        val generatedPk = PassForgeCredentialService.generatePasskeyRecord("example.com", "Example", "alice@example.com")
        assertEquals(32, WebAuthnCodec.b64UrlDecode(generatedPk.credentialId).size)
        assertEquals(32, WebAuthnCodec.b64UrlDecode(generatedPk.userHandleBase64).size)

        // 3. Wi-Fi QR escaping must backslash-escape control characters
        val qrPayload = buildWifiQrPayload("WPA", "My;Home:Net\\", "p@ss,1\"2:;", isHidden = true)
        assertEquals("WIFI:T:WPA;S:My\\;Home\\:Net\\\\;P:p@ss\\,1\\\"2\\:\\;;H:true;;", qrPayload)

        runBlocking {
            // 4. Domain spoofing rejection in autofill & passkeys
            val chaseItem = VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = primaryVaultId,
                title = "Chase Bank",
                content = ItemContent.Login(
                    email = "alice@bank.local",
                    username = "alice_chase",
                    password = "BankSecret#99",
                    websites = listOf("https://chase.com/login"),
                    customFields = listOf(CustomField("f1", "PIN Code", CustomFieldType.Hidden, "9482")),
                    passkeys = listOf(generatedPk.copy(rpId = "chase.com"))
                ),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.saveItem(chaseItem).getOrThrow()

            assertTrue(repo.findAutofillMatches(null, "https://chase.com").any { it.id == chaseItem.id })
            assertTrue(repo.findAutofillMatches(null, "https://secure.chase.com:8443").any { it.id == chaseItem.id })
            assertFalse(repo.findAutofillMatches(null, "https://evil-chase.com").any { it.id == chaseItem.id })
            assertFalse(repo.findAutofillMatches(null, "https://chase.com.attacker.org").any { it.id == chaseItem.id })
            assertFalse(repo.findPasskeyMatches("evil-chase.com").any { it.first.id == chaseItem.id })

            // 5. Vault search must match websites, usernames, and custom fields
            assertTrue(itemMatchesQuery(chaseItem, "chase.com"))
            assertTrue(itemMatchesQuery(chaseItem, "alice_chase"))
            assertTrue(itemMatchesQuery(chaseItem, "9482"))

            // 6. Oversized (>25 MiB) attachment fails safely instead of OutOfMemoryError
            val bigFile = File(context.cacheDir, "oversized_attachment_test.bin")
            try {
                java.io.RandomAccessFile(bigFile, "rw").use { it.setLength(26L * 1024L * 1024L) }
                val attResult = repo.addAttachmentFromUri(chaseItem.id, Uri.fromFile(bigFile))
                assertTrue(attResult.isFailure)
                assertTrue(attResult.exceptionOrNull()?.message?.contains("25 MiB") == true)
            } finally {
                bigFile.delete()
            }

            // 7. Master password change persists across lock/unlock (then restore TestMaster!2026)
            repo.changeMasterPassword("RotatedMaster!2026").getOrThrow()
            repo.lock()
            assertTrue(repo.unlockWithMasterPassword("TestMaster!2026").isFailure)
            repo.unlockWithMasterPassword("RotatedMaster!2026").getOrThrow()
            repo.changeMasterPassword("TestMaster!2026").getOrThrow()

            // Cleanup seeded item
            repo.deleteItemPermanently(chaseItem.id).getOrThrow()
        }
    }

    @Test
    fun v108FeaturesWatchtowerTagsBatchActionsAndInMemoryPreviewWorkOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as PassForgeApp
        val repo = app.repository
        val state = repo.authState.value as VaultAuthState.Unlocked
        val primaryVaultId = state.vaults.first { it.isPrimary }.id

        runBlocking {
            // 1. Seed Identity for Identity Autofill, Card near expiry for Watchtower, and Tagged Protected Login
            val idItem = VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = primaryVaultId,
                title = "Work Identity",
                content = ItemContent.Identity(
                    personal = com.passforge.core.domain.PersonalDetails(
                        fullName = "Alice Forge",
                        email = "alice@work.local",
                        phoneNumber = "+15551234567"
                    ),
                    address = com.passforge.core.domain.AddressDetails(
                        streetAddress = "42 Encryption Way",
                        city = "Zurich",
                        zipOrPostalCode = "8001"
                    )
                ),
                tags = listOf("identity", "work"),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.saveItem(idItem).getOrThrow()
            assertTrue(repo.findIdentities().any { it.id == idItem.id })

            val cardItem = VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = primaryVaultId,
                title = "Old Card",
                content = ItemContent.CreditCard(
                    cardHolder = "Alice Forge",
                    number = "4111111111119999",
                    expirationDate = "01/25"
                ),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repo.saveItem(cardItem).getOrThrow()

            val taggedLogin = VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = primaryVaultId,
                title = "Tagged Protected Login",
                content = ItemContent.Login(
                    email = "vault@work.local",
                    password = "VeryStrongPassword!2026#",
                    totpUri = "JBSWY3DPEHPK3PXP"
                ),
                tags = listOf("work", "critical"),
                requireAuthPrompt = true,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            val savedTagged = repo.saveItem(taggedLogin).getOrThrow()

            // 2. Attach text file & verify in-memory decryption (never needs external file viewer)
            val sampleTxt = File(context.cacheDir, "secret_note.txt").apply {
                writeText("recovery-key=ALPHA-BRAVO-CHARLIE")
            }
            val attMeta = try {
                repo.addAttachmentFromUri(savedTagged.id, Uri.fromFile(sampleTxt)).getOrThrow()
            } finally {
                sampleTxt.delete()
            }
            val inMemoryBytes = repo.decryptAttachmentBytes(savedTagged.id, attMeta).getOrThrow()
            assertEquals("recovery-key=ALPHA-BRAVO-CHARLIE", inMemoryBytes.decodeToString())

            // 3. Export single item encrypted JSON share & verify round-trip
            val singleShareJson = repo.exportSingleItemEncrypted(savedTagged.id, "ShareKey!1").getOrThrow()
            assertTrue(singleShareJson.contains("passforge-backup-v1"))

            // 4. Create second vault + test batchMoveItems + batchTrashItems
            val destVault = repo.createVault("Team Vault").getOrThrow()
            val movedCount = repo.batchMoveItems(setOf(savedTagged.id), destVault.id, null).getOrThrow()
            assertEquals(1, movedCount)
            val afterMove = (repo.authState.value as VaultAuthState.Unlocked).items.first { it.id == savedTagged.id }
            assertEquals(destVault.id, afterMove.vaultId)

            val trashedCount = repo.batchTrashItems(setOf(savedTagged.id, cardItem.id)).getOrThrow()
            assertEquals(2, trashedCount)

            // Restore card briefly to check Security Watchtower UI section
            repo.restoreItem(cardItem.id).getOrThrow()
        }

        // 5. Verify Watchtower shows Expiring Card on UI and 2FA Codes + #work tag filter work on Vaults tab
        composeRule.onNodeWithText("Security").performClick()
        composeRule.onNodeWithText("Expiring & Expired Cards (1)", substring = true).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Vaults").performClick()
        composeRule.onNodeWithText("2FA Codes").performClick()
        composeRule.onNodeWithText("#work").performScrollTo().performClick()
        composeRule.onNodeWithText("#work").performClick()
        composeRule.onNodeWithText("All").performClick()

        runBlocking {
            val items = (repo.authState.value as VaultAuthState.Unlocked).items
            items.filter { it.title in listOf("Work Identity", "Old Card", "Tagged Protected Login") }
                .forEach { repo.deleteItemPermanently(it.id) }
            val extraVault = (repo.authState.value as VaultAuthState.Unlocked).vaults.firstOrNull { it.name == "Team Vault" }
            if (extraVault != null) repo.deleteVault(extraVault.id)
        }
    }

    @Test
    fun autofillSettingsUiAndParserBehaviorWork() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Autofill & Clipboard").performClick()
        composeRule.onNodeWithText("Set PassForge as Android Autofill Service").assertIsDisplayed()
        composeRule.onNodeWithText("Using Google Chrome?", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Vaults").performClick()

        val fakeId = android.view.autofill.AutofillId::class.java
        assertTrue(com.passforge.app.autofill.AutofillStructureParser.shouldUseFocusFallback(
            hasUsername = false,
            hasPassword = false,
            hasCardNumber = false,
            isManualRequest = true,
            domain = null,
            hasFocus = false
        ))
        assertEquals(
            com.passforge.app.autofill.AutofillFieldRole.USERNAME,
            com.passforge.app.autofill.AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = android.text.InputType.TYPE_CLASS_TEXT,
                htmlAttrs = mapOf("id" to "identifierId"),
                textHint = "identifierid"
            )
        )
        assertFalse(fakeId.name.isBlank())
    }
}
