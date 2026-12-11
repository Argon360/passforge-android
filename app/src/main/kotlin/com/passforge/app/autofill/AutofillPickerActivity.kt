package com.passforge.app.autofill

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.Presentations
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.passforge.app.PassForgeApp
import com.passforge.app.clipboard.ClipboardHelper
import com.passforge.app.data.VaultAuthState
import com.passforge.app.security.KeystoreHelper
import com.passforge.app.ui.screens.AuthScreen
import com.passforge.app.ui.theme.LiquidGlassRoot
import com.passforge.app.ui.theme.PassForgeTheme
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.VaultItem
import com.passforge.core.totp.TotpEngine
import kotlinx.coroutines.launch

class AutofillPickerActivity : FragmentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PassForgeApp
        val repo = app.repository

        val targetPkg = intent.getStringExtra(EXTRA_PACKAGE)
        val targetDomain = intent.getStringExtra(EXTRA_DOMAIN)
        val usernameId: AutofillId? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_USERNAME_ID, AutofillId::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_USERNAME_ID)
        }
        val passwordId: AutofillId? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PASSWORD_ID, AutofillId::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PASSWORD_ID)
        }

        setContent {
            val authState by repo.authState.collectAsState()
            val settings by app.preferences.settingsFlow.collectAsState(initial = com.passforge.app.data.PassForgeSettings())
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                repo.ensureInitialized()
                repo.checkAutoLockOnResume()
            }
            LaunchedEffect(settings.allowScreenshots) {
                KeystoreHelper.applyScreenshotProtection(this@AutofillPickerActivity, settings.allowScreenshots)
            }

            PassForgeTheme(
                themeMode = settings.themeMode,
                uiStyle = settings.uiStyle,
                themePalette = settings.themePalette
            ) {
                LiquidGlassRoot {
                when (val s = authState) {
                    is VaultAuthState.Unlocked -> {
                        var query by remember { mutableStateOf("") }
                        val matchedIds = remember(s.items, targetPkg, targetDomain) {
                            repo.findAutofillMatches(targetPkg, targetDomain).map { it.id }.toSet()
                        }
                        val logins = remember(s.items, query, matchedIds) {
                            s.items.filter { !it.isTrashed && it.content is ItemContent.Login }
                                .filter {
                                    query.isBlank() || it.title.contains(query, ignoreCase = true) ||
                                        (it.content as ItemContent.Login).email.contains(query, ignoreCase = true) ||
                                        (it.content as ItemContent.Login).username.contains(query, ignoreCase = true) ||
                                        (it.content as ItemContent.Login).websites.any { w -> w.contains(query, ignoreCase = true) }
                                }
                                .sortedByDescending { it.id in matchedIds }
                        }
                        Scaffold(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            topBar = {
                                TopAppBar(
                                    title = { Text("Select Login to Autofill") },
                                    colors = glassTopAppBarColors()
                                )
                            }
                        ) { pad ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(pad)
                                    .padding(16.dp)
                            ) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    label = { Text("Search logins") },
                                    colors = glassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    items(logins, key = { it.id }) { item ->
                                        val login = item.content as ItemContent.Login
                                        val baseSub = login.email.ifBlank { login.username }.ifBlank { "No username" }
                                        val sub = if (item.id in matchedIds) "Matches • $baseSub" else baseSub
                                        ListItem(
                                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                            headlineContent = { Text(item.title) },
                                            supportingContent = { Text(sub) },
                                            modifier = Modifier.clickable {
                                                returnFilledDataset(
                                                    item = item,
                                                    login = login,
                                                    usernameId = usernameId,
                                                    passwordId = passwordId,
                                                    copyTotp = settings.copyTotpOnAutofill,
                                                    clearClipboardSec = settings.clipboardClearSeconds
                                                )
                                            }
                                        )
                                    }
                                }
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

    private fun returnFilledDataset(
        item: VaultItem,
        login: ItemContent.Login,
        usernameId: AutofillId?,
        passwordId: AutofillId?,
        copyTotp: Boolean,
        clearClipboardSec: Int
    ) {
        val pres = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, item.title)
        }
        val builder = Dataset.Builder()
        val user = login.email.ifBlank { login.username }
        var hasAnyField = false
        if (usernameId != null && user.isNotBlank()) {
            setField(builder, usernameId, AutofillValue.forText(user), pres)
            hasAnyField = true
        }
        if (passwordId != null && login.password.isNotBlank()) {
            setField(builder, passwordId, AutofillValue.forText(login.password), pres)
            hasAnyField = true
        }
        if (!hasAnyField) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        if (copyTotp && login.totpUri.isNotBlank()) {
            TotpEngine.generateCode(login.totpUri).onSuccess { code ->
                ClipboardHelper.copy(this, "2FA Code", code.code, true, clearClipboardSec)
            }
        }

        val reply = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, builder.build())
        setResult(Activity.RESULT_OK, reply)
        finish()
    }

    private fun setField(
        builder: Dataset.Builder,
        id: AutofillId,
        value: AutofillValue,
        pres: RemoteViews
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val p = Presentations.Builder().setMenuPresentation(pres).build()
            builder.setField(id, Field.Builder().setValue(value).setPresentations(p).build())
        } else {
            @Suppress("DEPRECATION")
            builder.setValue(id, value, pres)
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "extra_package"
        const val EXTRA_DOMAIN = "extra_domain"
        const val EXTRA_USERNAME_ID = "extra_username_id"
        const val EXTRA_PASSWORD_ID = "extra_password_id"
    }
}
