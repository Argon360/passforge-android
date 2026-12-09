package com.passforge.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PassForgeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun setupVaultCreateLoginAndVerifyTabs() {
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

            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
            }
        } else if (composeRule.onAllNodesWithText("Unlock with PIN").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Use Master Password instead").performClick()
            composeRule.onNodeWithText("Master Password").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Unlock Vault").performClick()
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
            }
        } else if (composeRule.onAllNodesWithText("Unlock Vault").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Master Password").performTextInput("TestMaster!2026")
            composeRule.onNodeWithText("Unlock Vault").performClick()
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
            }
        }

        composeRule.onNodeWithText("All Vaults").assertIsDisplayed()

        // Create a Login item with weak password and TOTP secret
        composeRule.onNodeWithContentDescription("New Item").performClick()
        composeRule.onNodeWithTag("create_category_Login").performClick()
        composeRule.onNodeWithText("Title").performTextInput("GitHub Test")
        composeRule.onNodeWithText("Email").performTextInput("alice@example.com")
        composeRule.onNodeWithText("Password").performTextInput("weak123")
        composeRule.onNodeWithText("2FA Secret or otpauth:// URI").performTextInput("JBSWY3DPEHPK3PXP")
        composeRule.onNodeWithContentDescription("Save").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("2FA Authenticator").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("GitHub Test").assertIsDisplayed()
        composeRule.onNodeWithText("2FA Authenticator").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Security Center flags the weak password
        composeRule.onNodeWithText("Security").performClick()
        composeRule.onNodeWithText("Security Center").assertIsDisplayed()
        composeRule.onNodeWithText("Vulnerable & Weak Passwords (", substring = true).assertIsDisplayed()

        // Verify Generator tab
        composeRule.onNodeWithText("Generate").performClick()
        composeRule.onNodeWithText("Generators").assertIsDisplayed()
        composeRule.onNodeWithText("Memorable Passphrase").performClick()

        // Verify Settings & Git Sync tab
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Private Git Encrypted Sync").assertIsDisplayed()
    }
}
