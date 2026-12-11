package com.passforge.app.autofill

import android.os.Bundle
import androidx.activity.compose.setContent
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
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.passforge.app.PassForgeApp
import com.passforge.app.data.VaultAuthState
import com.passforge.app.security.KeystoreHelper
import com.passforge.app.ui.theme.LiquidGlassRoot
import com.passforge.app.ui.theme.PassForgeTheme
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.VaultItem
import kotlinx.coroutines.launch
import java.util.UUID

class AutoSaveActivity : FragmentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PassForgeApp
        val repo = app.repository
        val pkg = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val domain = intent.getStringExtra(EXTRA_DOMAIN).orEmpty()
        val initialUser = intent.getStringExtra(EXTRA_USERNAME).orEmpty()
        val initialPass = intent.getStringExtra(EXTRA_PASSWORD).orEmpty()

        setContent {
            val authState by repo.authState.collectAsState()
            val settings by app.preferences.settingsFlow.collectAsState(initial = com.passforge.app.data.PassForgeSettings())
            val scope = rememberCoroutineScope()

            LaunchedEffect(settings.allowScreenshots) {
                KeystoreHelper.applyScreenshotProtection(this@AutoSaveActivity, settings.allowScreenshots)
            }

            PassForgeTheme(
                themeMode = settings.themeMode,
                uiStyle = settings.uiStyle,
                themePalette = settings.themePalette
            ) {
                var title by remember { mutableStateOf(domain.ifBlank { pkg.ifBlank { "Saved Login" } }) }
                var username by remember { mutableStateOf(initialUser) }
                var password by remember { mutableStateOf(initialPass) }

                LiquidGlassRoot {
                    Scaffold(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        topBar = {
                            TopAppBar(
                                title = { Text("Save Login to PassForge") },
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
                            if (authState !is VaultAuthState.Unlocked) {
                                Text("Unlock PassForge first to save credentials.")
                                Button(onClick = { finish() }) { Text("Close") }
                            } else {
                                val unlocked = authState as VaultAuthState.Unlocked
                                val defaultVault = unlocked.vaults.firstOrNull { it.isPrimary } ?: unlocked.vaults.first()
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    label = { Text("Title") },
                                    colors = glassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Email or Username") },
                                    colors = glassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Password") },
                                    colors = glassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(
                                    onClick = { finish() },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Cancel") }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val isEmail = username.contains("@")
                                            val now = System.currentTimeMillis()
                                            val item = VaultItem(
                                                id = UUID.randomUUID().toString(),
                                                vaultId = defaultVault.id,
                                                title = title.ifBlank { "Saved Login" },
                                                content = ItemContent.Login(
                                                    email = if (isEmail) username else "",
                                                    username = if (!isEmail) username else "",
                                                    password = password,
                                                    websites = if (domain.isNotBlank()) listOf("https://$domain") else emptyList(),
                                                    packageNames = if (pkg.isNotBlank()) listOf(pkg) else emptyList()
                                                ),
                                                createdAt = now,
                                                updatedAt = now
                                            )
                                            repo.saveItem(item)
                                            finish()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Save") }
                            }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_PACKAGE = "extra_package"
        const val EXTRA_DOMAIN = "extra_domain"
        const val EXTRA_USERNAME = "extra_username"
        const val EXTRA_PASSWORD = "extra_password"
    }
}
