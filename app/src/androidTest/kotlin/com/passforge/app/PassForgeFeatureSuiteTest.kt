package com.passforge.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PassForgeFeatureSuiteTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun ensureUnlockedVault() {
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

    private fun waitAndClickTag(tag: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Create Item").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun backToVaultsHome() {
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithContentDescription("New Item").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun testAllEightItemTypesRevisionHistoryAndQr() {
        // 1. Login + TOTP + Passkey + Edit -> Revision History
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Login")
        composeRule.onNodeWithText("Title").performTextInput("Corp Portal")
        composeRule.onNodeWithText("Email").performTextInput("dev@corp.io")
        composeRule.onNodeWithText("Password").performTextInput("weak123")
        composeRule.onNodeWithText("2FA Secret or otpauth:// URI").performTextInput("JBSWY3DPEHPK3PXP")
        composeRule.onNodeWithContentDescription("Save").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("2FA Authenticator").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Generate Passkey").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Passkeys (1)").fetchSemanticsNodes().isNotEmpty()
        }
        // Edit to create Revision History entry
        composeRule.onNodeWithContentDescription("Edit").performClick()
        composeRule.onNodeWithText("Title").performTextClearance()
        composeRule.onNodeWithText("Title").performTextInput("Corp Portal v2")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("History (2)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("History (2)").performScrollTo().performClick()
        composeRule.onNodeWithText("Item Revision History").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        backToVaultsHome()

        // 2. Alias
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Alias")
        composeRule.onNodeWithText("Title").performTextInput("Newsletter Alias")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Alias Email").fetchSemanticsNodes().isNotEmpty()
        }
        backToVaultsHome()

        // 3. CreditCard
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_CreditCard")
        composeRule.onNodeWithText("Title").performTextInput("Travel Visa")
        composeRule.onNodeWithText("Cardholder Name").performScrollTo().performTextInput("Alice Test")
        composeRule.onNodeWithText("Card Number").performScrollTo().performTextInput("4111111111114242")
        composeRule.onNodeWithText("MM/YY").performScrollTo().performTextInput("12/29")
        composeRule.onNodeWithText("CVV").performScrollTo().performTextInput("987")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Cardholder").fetchSemanticsNodes().isNotEmpty()
        }
        backToVaultsHome()

        // 4. Note
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Note")
        composeRule.onNodeWithText("Title").performTextInput("Recovery Codes")
        composeRule.onNodeWithText("Secure Note").performTextInput("Backup code: ABC-123-XYZ")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Note Content").fetchSemanticsNodes().isNotEmpty()
        }
        backToVaultsHome()

        // 5. Identity
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Identity")
        composeRule.onNodeWithText("Title").performTextInput("My Identity")
        composeRule.onNodeWithText("Full Name").performTextInput("Alice Forge")
        composeRule.onNodeWithText("Email").performTextInput("alice@forge.dev")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Personal").fetchSemanticsNodes().isNotEmpty()
        }
        backToVaultsHome()

        // 6. WifiNetwork + QR Code modal
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_WifiNetwork")
        composeRule.onNodeWithText("Title").performTextInput("Home WiFi")
        composeRule.onNodeWithText("SSID (Network Name)").performScrollTo().performTextInput("ForgeNet5G")
        composeRule.onNodeWithText("Wi-Fi Password").performScrollTo().performTextInput("SuperWifiPass!99")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Show Wi-Fi QR Code").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Show Wi-Fi QR Code").performClick()
        composeRule.onNodeWithText("Scan to Join ForgeNet5G").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        backToVaultsHome()

        // 7. SshKey + Ed25519 generator
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_SshKey")
        composeRule.onNodeWithText("Title").performTextInput("Prod Server SSH")
        composeRule.onNodeWithText("Generate Ed25519 Keypair").performClick()
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Fingerprint").fetchSemanticsNodes().isNotEmpty()
        }
        backToVaultsHome()

        // 8. Custom Item + Custom Fields
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Custom")
        composeRule.onNodeWithText("Title").performTextInput("API Keys")
        composeRule.onNodeWithText("+Hidden").performScrollTo().performClick()
        composeRule.onNodeWithText("Value (Hidden)").performTextInput("sk_live_secret_123")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Custom Fields").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun testVaultsFoldersPinningTrashSearchSecurityGeneratorAndPinLock() {
        // Create a Note to test Pin, Search, and Trash/Restore
        composeRule.onNodeWithContentDescription("New Item").performClick()
        waitAndClickTag("create_category_Note")
        composeRule.onNodeWithText("Title").performTextInput("Trashable Note")
        composeRule.onNodeWithText("Secure Note").performTextInput("Testing pin & trash")
        composeRule.onNodeWithContentDescription("Save").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Note Content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Pin").performClick()
        composeRule.onNodeWithContentDescription("Move to Trash").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Vaults Drawer -> Create Vault, Create Folder, open Trash & Restore
        composeRule.onNodeWithContentDescription("Vaults").performClick()
        composeRule.onNodeWithContentDescription("New Vault").performClick()
        composeRule.onNodeWithText("Vault Name").performTextInput("Work Vault")
        composeRule.onNodeWithText("Create").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Work Vault (0)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithContentDescription("Add Folder").onLast().performClick()
        composeRule.onNodeWithText("Folder Name").performTextInput("DevOps")
        composeRule.onNodeWithText("Create").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("DevOps (0)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Trash (", substring = true).onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Trashable Note").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Trashable Note").performClick()
        composeRule.onNodeWithContentDescription("Restore").performClick()

        // Switch back to All Vaults via drawer
        composeRule.onNodeWithContentDescription("Vaults").performClick()
        composeRule.onAllNodesWithText("All Vaults", substring = true).onLast().performClick()

        // Search filter
        composeRule.onNodeWithText("Search items, URLs, usernames...").performTextInput("Trashable")
        composeRule.onNodeWithText("Trashable Note").assertIsDisplayed()

        // Generator: all 4 sub-tabs
        composeRule.onNodeWithText("Generate").performClick()
        composeRule.onNodeWithText("Regenerate").performClick()
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("copied", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Memorable Passphrase").performClick()
        composeRule.onNodeWithText("User / Alias").performClick()
        composeRule.onNodeWithText("Username Generator").assertIsDisplayed()
        composeRule.onNodeWithText("SSH Key").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Generate Ed25519 Keypair").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Generate Ed25519 Keypair").assertIsDisplayed()
        composeRule.onNodeWithText("History").performClick()
        composeRule.onNodeWithText("Stored encrypted for 14 days").assertIsDisplayed()

        // Settings: Set PIN & Lock/Unlock with PIN
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Security & App Lock").performClick()
        composeRule.onNodeWithText("Change Master Password").performScrollTo()
        composeRule.onNodeWithText("Set PIN").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("PIN (4+ digits)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("PIN (4+ digits)").performTextInput("2468")
        composeRule.onAllNodesWithText("Save").onLast().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Change PIN").fetchSemanticsNodes().isNotEmpty()
        }

        // Lock via Vaults tab and unlock with PIN
        composeRule.onNodeWithText("Vaults").performClick()
        composeRule.onNodeWithContentDescription("Lock Vault").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Unlock with PIN").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Enter PIN Code").performTextInput("2468")
        composeRule.onNodeWithText("Unlock with PIN").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
