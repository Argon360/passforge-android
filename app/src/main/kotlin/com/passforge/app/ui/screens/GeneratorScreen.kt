package com.passforge.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.passforge.app.ui.theme.CyanAurora
import com.passforge.app.ui.theme.DangerRed
import com.passforge.app.ui.theme.GlassCard
import com.passforge.app.ui.theme.LocalBottomDockPadding
import com.passforge.app.ui.theme.ProtonViolet
import com.passforge.app.ui.theme.SuccessGreen
import com.passforge.app.ui.theme.WarningAmber
import com.passforge.app.ui.theme.glassChipColors
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.domain.PasswordHistoryEntry
import com.passforge.core.domain.SshKeyType
import com.passforge.core.generators.PassphraseOptions
import com.passforge.core.generators.PasswordGenerator
import com.passforge.core.generators.RandomPasswordOptions
import com.passforge.core.generators.SshKeyGenerator
import com.passforge.core.generators.UsernameGenerator
import com.passforge.core.generators.WordSeparator
import com.passforge.core.security.PasswordScore
import com.passforge.core.security.PasswordStrengthAnalyzer
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorScreen(
    defaultAliasDomain: String,
    passwordHistory: List<PasswordHistoryEntry>,
    onCopy: (label: String, value: String, sensitive: Boolean) -> Unit,
    onSavePasswordToHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    relayProvider: AliasRelayProvider = AliasRelayProvider.LocalOnly,
    hasRelayToken: Boolean = false,
    onProvisionRelayAlias: (suspend (String) -> Result<String>)? = null
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val bottomDockPadding = LocalBottomDockPadding.current

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("Generators", fontWeight = FontWeight.Bold) },
                colors = glassTopAppBarColors()
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding(), bottom = bottomDockPadding)
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Password") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("User / Alias") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("SSH Key") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("History") })
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> PasswordGeneratorTab(onCopy, onSavePasswordToHistory)
                    1 -> UsernameAliasTab(defaultAliasDomain, onCopy, relayProvider, hasRelayToken, onProvisionRelayAlias)
                    2 -> SshKeyTab(onCopy)
                    3 -> PasswordHistoryTab(passwordHistory, onCopy, onClearHistory)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PasswordGeneratorTab(
    onCopy: (String, String, Boolean) -> Unit,
    onSaveToHistory: (String) -> Unit
) {
    var memorableMode by remember { mutableStateOf(false) }
    var length by remember { mutableIntStateOf(20) }
    var includeUpper by remember { mutableStateOf(true) }
    var includeNumbers by remember { mutableStateOf(true) }
    var includeSymbols by remember { mutableStateOf(true) }
    var wordCount by remember { mutableIntStateOf(5) }
    var capitalizeWords by remember { mutableStateOf(true) }
    var separator by remember { mutableStateOf(WordSeparator.Hyphen) }

    fun generateNext(): String = if (memorableMode) {
        PasswordGenerator.generatePassphrase(PassphraseOptions(wordCount, separator, capitalizeWords, includeNumbers))
    } else {
        PasswordGenerator.generateRandom(RandomPasswordOptions(length, includeUpper, includeNumbers, includeSymbols))
    }

    var generated by remember { mutableStateOf(generateNext()) }
    val score = remember(generated) { PasswordStrengthAnalyzer.score(generated) }
    val color = when (score) {
        PasswordScore.Vulnerable -> DangerRed
        PasswordScore.Weak -> WarningAmber
        PasswordScore.Strong -> SuccessGreen
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !memorableMode,
            onClick = { memorableMode = false; generated = generateNext() },
            colors = glassChipColors(),
            label = { Text("Random") }
        )
        FilterChip(
            selected = memorableMode,
            onClick = { memorableMode = true; generated = generateNext() },
            colors = glassChipColors(),
            label = { Text("Memorable Passphrase") }
        )
    }

    GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), accentColor = color) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = generated,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            LinearProgressIndicator(
                progress = {
                    when (score) {
                        PasswordScore.Vulnerable -> 0.33f
                        PasswordScore.Weak -> 0.66f
                        PasswordScore.Strong -> 1f
                    }
                },
                color = color,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Strength: ${score.name}", style = MaterialTheme.typography.labelSmall, color = color)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { generated = generateNext() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.padding(end = 6.dp))
                    Text("Regenerate")
                }
                Button(
                    onClick = {
                        onSaveToHistory(generated)
                        onCopy("Generated Password", generated, true)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.padding(end = 6.dp))
                    Text("Copy")
                }
            }
        }
    }

    if (!memorableMode) {
        Text("Length: $length characters")
        Slider(
            value = length.toFloat(),
            onValueChange = { length = it.roundToInt(); generated = generateNext() },
            valueRange = 8f..64f
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeUpper, onCheckedChange = { includeUpper = it; generated = generateNext() })
            Text("Capital letters (A-Z)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeNumbers, onCheckedChange = { includeNumbers = it; generated = generateNext() })
            Text("Numbers (0-9)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeSymbols, onCheckedChange = { includeSymbols = it; generated = generateNext() })
            Text("Special characters (!@#\$...)")
        }
    } else {
        Text("Words: $wordCount")
        Slider(
            value = wordCount.toFloat(),
            onValueChange = { wordCount = it.roundToInt(); generated = generateNext() },
            valueRange = 3f..12f
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = capitalizeWords, onCheckedChange = { capitalizeWords = it; generated = generateNext() })
            Text("Capitalize words")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeNumbers, onCheckedChange = { includeNumbers = it; generated = generateNext() })
            Text("Include numbers")
        }
        Text("Word Separator", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WordSeparator.entries.forEach { sep ->
                FilterChip(
                    selected = separator == sep,
                    onClick = { separator = sep; generated = generateNext() },
                    colors = glassChipColors(),
                    label = { Text(sep.label) }
                )
            }
        }
    }
}

@Composable
private fun UsernameAliasTab(
    defaultDomain: String,
    onCopy: (String, String, Boolean) -> Unit,
    relayProvider: AliasRelayProvider = AliasRelayProvider.LocalOnly,
    hasRelayToken: Boolean = false,
    onProvisionRelayAlias: (suspend (String) -> Result<String>)? = null
) {
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf(UsernameGenerator.generateUsername()) }
    var aliasHint by remember { mutableStateOf("shopping") }
    var aliasDomain by remember(defaultDomain) { mutableStateOf(defaultDomain) }
    var generatedAlias by remember(defaultDomain) { mutableStateOf(UsernameGenerator.generateAliasEmail("shopping", defaultDomain)) }
    var relayBusy by remember { mutableStateOf(false) }
    var relayStatus by remember { mutableStateOf<String?>(null) }

    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = ProtonViolet) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Username Generator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(username, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { username = UsernameGenerator.generateUsername() }, modifier = Modifier.weight(1f)) {
                    Text("Regenerate")
                }
                Button(onClick = { onCopy("Username", username, false) }, modifier = Modifier.weight(1f)) {
                    Text("Copy")
                }
            }
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = CyanAurora) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Email Alias Generator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (relayProvider != AliasRelayProvider.LocalOnly && hasRelayToken) {
                Text(
                    "Relay active: ${relayProvider.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SuccessGreen
                )
            } else {
                Text(
                    "Local placeholder only — configure SimpleLogin, addy.io, or Cloudflare in Settings for real forwarding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningAmber
                )
            }
            OutlinedTextField(value = aliasHint, onValueChange = { aliasHint = it }, label = { Text("Prefix / Site hint") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = glassTextFieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = aliasDomain, onValueChange = { aliasDomain = it }, label = { Text("Alias Domain") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = glassTextFieldColors(), modifier = Modifier.fillMaxWidth())
            Text(generatedAlias, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
            relayStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { generatedAlias = UsernameGenerator.generateAliasEmail(aliasHint, aliasDomain) },
                    modifier = Modifier.weight(1f)
                ) { Text("Local") }
                Button(
                    onClick = { onCopy("Alias Email", generatedAlias, false) },
                    modifier = Modifier.weight(1f)
                ) { Text("Copy") }
            }
            if (relayProvider != AliasRelayProvider.LocalOnly && hasRelayToken && onProvisionRelayAlias != null) {
                Button(
                    enabled = !relayBusy,
                    onClick = {
                        relayBusy = true
                        relayStatus = null
                        scope.launch {
                            onProvisionRelayAlias(aliasHint)
                                .onSuccess { email ->
                                    generatedAlias = email
                                    relayStatus = "Created forwarding alias via ${relayProvider.label}"
                                }
                                .onFailure { relayStatus = "Relay error: ${it.message}" }
                            relayBusy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (relayBusy) "Provisioning..." else "Provision Forwarding Alias (${relayProvider.label})")
                }
            }
        }
    }
}

@Composable
private fun SshKeyTab(onCopy: (String, String, Boolean) -> Unit) {
    var keyType by remember { mutableStateOf(SshKeyType.Ed25519) }
    var comment by remember { mutableStateOf("passforge@android") }
    var pair by remember { mutableStateOf(SshKeyGenerator.generate(SshKeyType.Ed25519, "passforge@android")) }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SshKeyType.entries.forEach { type ->
            FilterChip(selected = keyType == type, onClick = { keyType = type }, colors = glassChipColors(), label = { Text(type.name) })
        }
    }
    OutlinedTextField(value = comment, onValueChange = { comment = it }, label = { Text("Comment") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = glassTextFieldColors(), modifier = Modifier.fillMaxWidth())
    Button(onClick = { pair = SshKeyGenerator.generate(keyType, comment) }, modifier = Modifier.fillMaxWidth()) {
        Text("Generate ${keyType.name} Keypair")
    }
    GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = SuccessGreen) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Fingerprint: ${pair.fingerprint}", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
            Text("Public Key", fontWeight = FontWeight.Bold)
            Text(pair.publicKey, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onCopy("Public Key", pair.publicKey, false) }, modifier = Modifier.weight(1f)) {
                    Text("Copy Public")
                }
                Button(onClick = { onCopy("Private Key", pair.privateKeyPem, true) }, modifier = Modifier.weight(1f)) {
                    Text("Copy Private")
                }
            }
        }
    }
}

@Composable
private fun PasswordHistoryTab(
    entries: List<PasswordHistoryEntry>,
    onCopy: (String, String, Boolean) -> Unit,
    onClearHistory: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Stored encrypted for 14 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (entries.isNotEmpty()) {
            TextButton(onClick = onClearHistory) {
                Icon(Icons.Default.Delete, null, modifier = Modifier.padding(end = 4.dp))
                Text("Clear")
            }
        }
    }
    if (entries.isEmpty()) {
        Text("No generated password history yet.")
    } else {
        entries.forEach { entry ->
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.password, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                        Text(DateFormat.getDateTimeInstance().format(Date(entry.createdAt)), style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = { onCopy("Password", entry.password, true) }) {
                        Icon(Icons.Default.ContentCopy, "Copy")
                    }
                }
            }
        }
    }
}
