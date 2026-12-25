package com.passforge.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.content.FileProvider
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class PassForgeAllButtonsUiTest {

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
    fun verifyEveryInteractiveButtonThemeOptionAndRealImportExportUi() {
        // --- 1. VaultsHomeScreen buttons, drawer, search, chips, sort, quick copy ---
        composeRule.onNodeWithContentDescription("New Item").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("create_category_Login").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("create_category_Login").performClick()

        val targetCtx = InstrumentationRegistry.getInstrumentation().targetContext
        val pfApp = targetCtx.applicationContext as PassForgeApp
        runBlocking { pfApp.preferences.setAllowScreenshots(true) }
        composeRule.waitForIdle()
        fun saveShot(name: String) {
            composeRule.waitForIdle()
            val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            if (bmp != null) {
                File(targetCtx.cacheDir, "$name.png").also { f ->
                    FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                }
                bmp.recycle()
            }
        }
        saveShot("screen_editor")

        composeRule.onNodeWithText("Title").performTextInput("AllButtons Login")
        composeRule.onNodeWithContentDescription("Generate Username").performClick()
        composeRule.onNodeWithContentDescription("Generate Password").performClick()
        composeRule.onNodeWithText("+Text").performScrollTo().performClick()
        composeRule.onNodeWithText("Label").performScrollTo().performTextClearance()
        composeRule.onNodeWithText("Label").performTextInput("Env")
        composeRule.onNodeWithText("Value (Text)").performScrollTo().performTextInput("prod")
        composeRule.onNodeWithContentDescription("Save").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Monitor Checks").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Toggle visibility").performScrollTo().performClick()
        composeRule.onNodeWithText("Monitor Checks").performScrollTo().performClick()
        composeRule.onNodeWithText("SkipWeakPassword").performClick()
        composeRule.onNodeWithText("Done").performClick()
        composeRule.onNodeWithText("History (0)").performScrollTo().performClick()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("All Vaults").fetchSemanticsNodes().isNotEmpty()
        }

        // Sort menu + Search + Clear search + Category chip filter + Quick copy
        composeRule.onNodeWithContentDescription("Sort").performClick()
        composeRule.onNodeWithText("A–Z").performClick()
        composeRule.onNodeWithContentDescription("Sort").performClick()
        composeRule.onNodeWithText("Newest first").performClick()

        composeRule.onNodeWithText("Search items, URLs, usernames...").performTextInput("AllButtons")
        composeRule.onNodeWithText("AllButtons Login").assertIsDisplayed()
        saveShot("screen_vaults_glass_dark")
        composeRule.onNodeWithContentDescription("Clear search").performClick()

        composeRule.onNodeWithText("Login").performClick()
        composeRule.onNodeWithText("All").performClick()

        composeRule.onAllNodesWithContentDescription("Copy Password").onFirst().performClick()

        // Drawer New Vault Cancel
        composeRule.onNodeWithContentDescription("Vaults").performClick()
        composeRule.onNodeWithContentDescription("New Vault").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onAllNodesWithText("All Vaults (", substring = true).onFirst().performClick()

        // --- 2. Security Center buttons ---
        composeRule.onNodeWithText("Security").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Security Center").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Run Compromised Password Check (HIBP)").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Run Compromised Password Check (HIBP)").fetchSemanticsNodes().isNotEmpty()
        }

        // --- 3. Generator buttons across all 4 tabs ---
        composeRule.onNodeWithText("Generate").performClick()
        composeRule.onNodeWithText("Memorable Passphrase").performClick()
        composeRule.onNodeWithText("Underscore", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithText("Random").performClick()
        composeRule.onNodeWithText("Regenerate").performClick()
        composeRule.onNodeWithText("Copy").performClick()

        composeRule.onNodeWithText("User / Alias").performClick()
        composeRule.onAllNodesWithText("Regenerate").onFirst().performClick()
        composeRule.onAllNodesWithText("Copy").onFirst().performClick()
        composeRule.onNodeWithText("Local").performClick()

        composeRule.onNodeWithText("SSH Key").performClick()
        composeRule.onNodeWithText("Rsa2048").performClick()
        composeRule.onNodeWithText("Generate Rsa2048 Keypair").performClick()
        composeRule.onNodeWithText("Ed25519").performClick()
        composeRule.onNodeWithText("Generate Ed25519 Keypair").performClick()
        composeRule.onNodeWithText("Copy Public").performClick()
        composeRule.onNodeWithText("Copy Private").performClick()

        composeRule.onNodeWithText("History").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Stored encrypted for 14 days").fetchSemanticsNodes().isNotEmpty()
        }
        if (composeRule.onAllNodesWithText("Clear").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Clear").performClick()
        }

        // --- 4. Settings: grouped Hub + sub-screens, switches, dialogs, Theme Studio & REAL Import/Export ---
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Private Git Encrypted Sync").fetchSemanticsNodes().isNotEmpty()
        }
        saveShot("screen_settings_glass_dark")

        // 4a. Private Git Encrypted Sync sub-page
        composeRule.onNodeWithText("Private Git Encrypted Sync").performClick()
        composeRule.onNodeWithText("Save Config").performScrollTo().performClick()
        composeRule.onNodeWithText("Auto-sync on vault changes & unlock").performScrollTo().performClick()
        composeRule.onNodeWithText("Auto-sync on vault changes & unlock").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 4b. Security & App Lock sub-page + inline validation
        composeRule.onNodeWithText("Security & App Lock").performClick()
        composeRule.onNodeWithText("Set PIN").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Change Master Password").performScrollTo().performClick()
        composeRule.onNodeWithText("Update").performClick()
        composeRule.onNodeWithText("Master password must be at least 8 characters", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Set Extra Password").performScrollTo().performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("5 min").performScrollTo().performClick()
        composeRule.onNodeWithText("1 min").performScrollTo().performClick()
        composeRule.onNodeWithText("Hide Screen in App Switcher").performScrollTo().performClick()
        composeRule.onNodeWithText("Hide Screen in App Switcher").performClick()
        composeRule.onNodeWithText("5").performScrollTo().performClick()
        composeRule.onNodeWithText("Off").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 4c. Autofill & Clipboard sub-page
        composeRule.onNodeWithText("Autofill & Clipboard").performClick()
        composeRule.onNodeWithText("Autosave prompt on login").performScrollTo().performClick()
        composeRule.onNodeWithText("Autosave prompt on login").performClick()
        composeRule.onNodeWithText("3 min").performScrollTo().performClick()
        composeRule.onNodeWithText("1 min").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 4d. Email Alias Relay sub-page
        composeRule.onNodeWithText("Email Alias Relay").performClick()
        composeRule.onNodeWithText("Cloudflare Email Routing").performScrollTo().performClick()
        composeRule.onNodeWithText("Local Catch-All / Placeholder").performScrollTo().performClick()
        composeRule.onNodeWithText("Save Local-Only Mode").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 4e. Import & Export Backups sub-page: REAL document picker + Export + Paste Import
        composeRule.onNodeWithText("Import & Export Backups").performClick()

        // REAL Import Passwords / Vault button via Document Picker intent stubbing + Export + Paste Import
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val importCsvFile = File(cacheDir, "chrome_buttons_import.csv").apply {
            writeText("name,url,username,password,note,totp\nButtonCsvSite,https://buttoncsv.local,btn@local,BtnSecret#2026,ok,\n")
        }
        val exportOutFile = File(cacheDir, "ui_btn_export.out")
        val importUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", importCsvFile)
        val exportUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exportOutFile)

        Intents.init()
        try {
            Intents.intending(IntentMatchers.hasAction(Intent.ACTION_OPEN_DOCUMENT))
                .respondWith(
                    Instrumentation.ActivityResult(
                        Activity.RESULT_OK,
                        Intent().setData(importUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                )
            Intents.intending(IntentMatchers.hasAction(Intent.ACTION_CREATE_DOCUMENT))
                .respondWith(
                    Instrumentation.ActivityResult(
                        Activity.RESULT_OK,
                        Intent().setData(exportUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    )
                )

            composeRule.onNodeWithText("Import Passwords / Vault").performScrollTo().performClick()
            runCatching {
                composeRule.waitUntil(timeoutMillis = 12_000) {
                    composeRule.onAllNodesWithText("Imported 1 item(s)", substring = true).fetchSemanticsNodes().isNotEmpty()
                }
            }.onFailure { err ->
                throw AssertionError("Import did not show Imported 1 item(s). Semantics tree:\n${composeRule.onRoot().printToString()}", err)
            }

            composeRule.onNodeWithText("Export JSON").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithText("JSON (.json)", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(exportOutFile.readText().contains("ButtonCsvSite"))

            composeRule.onNodeWithText("Export CSV").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithText("CSV (.csv)", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(exportOutFile.readText().contains("ButtonCsvSite"))

            composeRule.onNodeWithText("Export Enc").performScrollTo().performClick()
            composeRule.onNodeWithText("Backup encryption password (4+ chars)").performTextInput("12")
            composeRule.onAllNodesWithText("Export").onLast().performClick()
            composeRule.onNodeWithText("Backup password must be at least 4 characters.").assertIsDisplayed()
            composeRule.onNodeWithText("Backup encryption password (4+ chars)").performTextInput("34")
            composeRule.onAllNodesWithText("Export").onLast().performClick()
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithText("Encrypted (.passforge.enc.json)", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(exportOutFile.readText().contains("passforge-backup-v1"))
        } finally {
            Intents.release()
            importCsvFile.delete()
            exportOutFile.delete()
        }

        // Paste Backup / CSV / JSON Text dialog
        composeRule.onNodeWithText("Paste Backup / CSV / JSON Text").performScrollTo().performClick()
        composeRule.onNodeWithText("Paste exported CSV, JSON, or XML").performTextInput(
            "name,url,username,password\nPastedButtonSite,https://pasted.local,paste@local,PasteSecret#99"
        )
        composeRule.onNodeWithText("Import Text").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Paste CSV / JSON / Backup").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 4f. Appearance & Themes sub-page: cycle all UI Styles, Palettes (including Material Hue 3), and Brightness
        composeRule.onNodeWithText("Appearance & Themes").performClick()
        listOf(
            "ui_style_Android18",
            "ui_style_Minimal",
            "ui_style_LiquidGlass",
            "theme_palette_Tesseract",
            "theme_palette_MaterialHue3",
            "theme_palette_CobaltIce",
            "theme_palette_EmeraldJade",
            "theme_palette_CrimsonEmber",
            "theme_palette_MonochromeSlate",
            "theme_palette_AuroraViolet",
            "theme_mode_Light",
            "theme_mode_Dark"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().performClick()
        }
        saveShot("screen_settings_appearance")

        composeRule.onNodeWithTag("ui_style_Android18").performScrollTo().performClick()
        composeRule.onNodeWithTag("theme_palette_MaterialHue3").performScrollTo().performClick()
        composeRule.onNodeWithText("Show Installed App Icons").performScrollTo().performClick()
        composeRule.onNodeWithText("Show Installed App Icons").performClick()

        // Verify imported items actually appear in Vaults list
        composeRule.onNodeWithText("Vaults").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("ButtonCsvSite").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("PastedButtonSite").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("ButtonCsvSite").assertIsDisplayed()
        composeRule.onNodeWithText("PastedButtonSite").assertIsDisplayed()
        saveShot("screen_vaults_android18_hue3")

        // Switch to Light Liquid Glass for screenshot then restore Dark Liquid Glass AuroraViolet
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Appearance & Themes").performClick()
        composeRule.onNodeWithTag("ui_style_LiquidGlass").performScrollTo().performClick()
        composeRule.onNodeWithTag("theme_palette_AuroraViolet").performScrollTo().performClick()
        composeRule.onNodeWithTag("theme_mode_Light").performScrollTo().performClick()
        composeRule.onNodeWithText("Vaults").performClick()
        composeRule.waitForIdle()
        saveShot("screen_vaults_glass_light")

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Appearance & Themes").performClick()
        composeRule.onNodeWithTag("theme_mode_Dark").performScrollTo().performClick()
        runBlocking { pfApp.preferences.setAllowScreenshots(false) }
    }
}
