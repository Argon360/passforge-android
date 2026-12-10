package com.passforge.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.passforge.app.data.ConflictDecision
import com.passforge.app.data.ResolvedSyncConflict
import com.passforge.app.data.VaultAuthState
import com.passforge.app.ui.theme.DangerRed
import com.passforge.app.ui.theme.FloatingGlassFab
import com.passforge.app.ui.theme.GlassBanner
import com.passforge.app.ui.theme.GlassCard
import com.passforge.app.ui.theme.GlassIconOrb
import com.passforge.app.ui.theme.LocalBottomDockPadding
import com.passforge.app.ui.theme.LocalIsDarkTheme
import com.passforge.app.ui.theme.categoryColor
import com.passforge.app.ui.theme.glassChipColors
import com.passforge.app.ui.theme.glassTextFieldColors
import com.passforge.app.ui.theme.glassTopAppBarColors
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.Folder
import com.passforge.core.domain.ItemCategory
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import com.passforge.core.totp.TotpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface VaultScopeSelection {
    data object AllVaults : VaultScopeSelection
    data class SingleVault(val vaultId: String) : VaultScopeSelection
    data class SingleFolder(val vaultId: String, val folderId: String) : VaultScopeSelection
    data object Trash : VaultScopeSelection
}

enum class ItemSortMode(val label: String) {
    Newest("Newest first"),
    Alphabetical("A–Z"),
    RecentlyUsed("Recently used")
}

fun categoryIcon(category: ItemCategory): ImageVector = when (category) {
    ItemCategory.Login -> Icons.Default.Key
    ItemCategory.Alias -> Icons.Default.AlternateEmail
    ItemCategory.CreditCard -> Icons.Default.CreditCard
    ItemCategory.Note -> Icons.Default.Description
    ItemCategory.Identity -> Icons.Default.Badge
    ItemCategory.WifiNetwork -> Icons.Default.Wifi
    ItemCategory.SshKey -> Icons.Default.Terminal
    ItemCategory.Custom -> Icons.Default.Tune
}

fun itemSubtitle(item: VaultItem): String = when (val c = item.content) {
    is ItemContent.Login -> c.email.ifBlank { c.username }.ifBlank { c.websites.firstOrNull().orEmpty() }
    is ItemContent.Alias -> c.aliasEmail
    is ItemContent.CreditCard -> listOf(c.brand.name, c.number.takeLast(4).takeIf { it.isNotEmpty() }?.let { "•••• $it" }.orEmpty())
        .filter { it.isNotBlank() }.joinToString(" • ")
    is ItemContent.Note -> c.text.lineSequence().firstOrNull().orEmpty()
    is ItemContent.Identity -> c.personal.fullName.ifBlank { c.personal.email }.ifBlank { c.work.company }
    is ItemContent.WifiNetwork -> "${c.ssid} (${c.securityType.name})"
    is ItemContent.SshKey -> "${c.keyType.name} • ${c.fingerprint.take(20)}"
    is ItemContent.Custom -> "${c.customFields.size} custom field(s)"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultsHomeScreen(
    unlocked: VaultAuthState.Unlocked,
    onOpenItem: (String) -> Unit,
    onCreateItem: (ItemCategory, String, String?) -> Unit,
    onCreateVault: (String) -> Unit,
    onDeleteVault: (String) -> Unit,
    onCreateFolder: (String, String, String?) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onEmptyTrash: () -> Unit,
    onCopyQuickSecret: (String, String) -> Unit,
    onLockApp: () -> Unit,
    isSyncingGit: Boolean = false,
    showAppIcons: Boolean = true,
    authenticatorShortcutTrigger: Int = 0,
    syncConflicts: List<ResolvedSyncConflict> = emptyList(),
    onResolveConflict: (String, ConflictDecision) -> Unit = { _, _ -> },
    onBatchTrash: (Set<String>) -> Unit = {},
    onBatchMove: (Set<String>, String, String?) -> Unit = { _, _, _ -> },
    onModalOverlayChanged: (Boolean) -> Unit = {},
    onPushToRepo: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val bottomDockPadding = LocalBottomDockPadding.current

    var selection by remember { mutableStateOf<VaultScopeSelection>(VaultScopeSelection.AllVaults) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ItemCategory?>(null) }
    var authenticatorOnly by remember { mutableStateOf(false) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(ItemSortMode.Newest) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateItemSheet by remember { mutableStateOf(false) }
    var showCreateVaultDialog by remember { mutableStateOf(false) }
    var createFolderForVault by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var showConflictDialog by remember { mutableStateOf(false) }

    LaunchedEffect(authenticatorShortcutTrigger) {
        if (authenticatorShortcutTrigger > 0) {
            authenticatorOnly = true
            selectedCategory = null
        }
    }

    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    val hasAnyTotp = remember(unlocked.items) { unlocked.items.any { !it.isTrashed && itemTotpUri(it) != null } }
    LaunchedEffect(hasAnyTotp) {
        if (hasAnyTotp) {
            while (true) {
                nowEpochSec = System.currentTimeMillis() / 1000L
                delay(1000L)
            }
        }
    }

    BackHandler(enabled = selectedIds.isNotEmpty()) {
        selectedIds = emptySet()
    }

    LaunchedEffect(drawerState.targetValue, drawerState.isOpen, showCreateItemSheet) {
        onModalOverlayChanged(drawerState.isOpen || drawerState.targetValue == DrawerValue.Open || showCreateItemSheet)
    }

    val primaryVaultId = unlocked.vaults.firstOrNull { it.isPrimary }?.id ?: unlocked.vaults.firstOrNull()?.id.orEmpty()
    val activeVaultId = when (val sel = selection) {
        is VaultScopeSelection.SingleVault -> sel.vaultId
        is VaultScopeSelection.SingleFolder -> sel.vaultId
        else -> primaryVaultId
    }
    val activeFolderId = (selection as? VaultScopeSelection.SingleFolder)?.folderId

    val headerTitle = when (val sel = selection) {
        VaultScopeSelection.AllVaults -> "All Vaults"
        VaultScopeSelection.Trash -> "Trash"
        is VaultScopeSelection.SingleVault -> unlocked.vaults.find { it.id == sel.vaultId }?.name ?: "Vault"
        is VaultScopeSelection.SingleFolder -> unlocked.folders.find { it.id == sel.folderId }?.name ?: "Folder"
    }

    val availableTags = remember(unlocked.items) {
        unlocked.items.filter { !it.isTrashed }.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }
    }

    val filteredItems = remember(unlocked.items, selection, searchQuery, selectedCategory, authenticatorOnly, selectedTag, sortMode) {
        val base = when (val sel = selection) {
            VaultScopeSelection.AllVaults -> unlocked.items.filter { !it.isTrashed }
            VaultScopeSelection.Trash -> unlocked.items.filter { it.isTrashed }
            is VaultScopeSelection.SingleVault -> unlocked.items.filter { !it.isTrashed && it.vaultId == sel.vaultId }
            is VaultScopeSelection.SingleFolder -> unlocked.items.filter { !it.isTrashed && it.folderId == sel.folderId }
        }
        val byCat = when {
            authenticatorOnly -> base.filter { itemTotpUri(it) != null }
            selectedCategory != null -> base.filter { it.content.category == selectedCategory }
            else -> base
        }
        val byTag = if (selectedTag != null) {
            byCat.filter { item -> item.tags.any { it.equals(selectedTag, ignoreCase = true) } }
        } else {
            byCat
        }
        val byQuery = if (searchQuery.isBlank()) {
            byTag
        } else {
            val q = searchQuery.trim().lowercase()
            byTag.filter { itemMatchesQuery(it, q) }
        }
        when (sortMode) {
            ItemSortMode.Newest -> byQuery.sortedByDescending { it.updatedAt }
            ItemSortMode.Alphabetical -> byQuery.sortedBy { it.title.lowercase() }
            ItemSortMode.RecentlyUsed -> byQuery.sortedByDescending { it.lastUsedAt ?: it.updatedAt }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = if (isDark) Color(0xF0131024) else Color(0xF5F6F8FF),
                drawerContentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Vaults & Folders", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { showCreateVaultDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "New Vault")
                        }
                    }

                    NavigationDrawerItem(
                        label = { Text("All Vaults (${unlocked.items.count { !it.isTrashed }})") },
                        selected = selection == VaultScopeSelection.AllVaults,
                        onClick = {
                            selection = VaultScopeSelection.AllVaults
                            scope.launch { drawerState.close() }
                        }
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(unlocked.vaults, key = { it.id }) { vault ->
                            val count = unlocked.items.count { !it.isTrashed && it.vaultId == vault.id }
                            NavigationDrawerItem(
                                label = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("${vault.name} ($count)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Row {
                                            IconButton(
                                                onClick = { createFolderForVault = vault.id to null },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Default.Folder, contentDescription = "Add Folder", modifier = Modifier.size(16.dp))
                                            }
                                            if (!vault.isPrimary && unlocked.vaults.size > 1) {
                                                IconButton(
                                                    onClick = {
                                                        if (selection is VaultScopeSelection.SingleVault &&
                                                            (selection as VaultScopeSelection.SingleVault).vaultId == vault.id
                                                        ) {
                                                            selection = VaultScopeSelection.AllVaults
                                                        }
                                                        onDeleteVault(vault.id)
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(Icons.Default.Delete, contentDescription = "Delete Vault", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                },
                                selected = selection == VaultScopeSelection.SingleVault(vault.id),
                                onClick = {
                                    selection = VaultScopeSelection.SingleVault(vault.id)
                                    scope.launch { drawerState.close() }
                                }
                            )

                            val vaultFolders = unlocked.folders.filter { it.vaultId == vault.id }
                            vaultFolders.forEach { folder ->
                                val fCount = unlocked.items.count { !it.isTrashed && it.folderId == folder.id }
                                NavigationDrawerItem(
                                    modifier = Modifier.padding(start = 20.dp),
                                    icon = { Icon(Icons.Default.Folder, null, modifier = Modifier.size(18.dp)) },
                                    label = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("${folder.name} ($fCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            IconButton(
                                                onClick = {
                                                    if (selection == VaultScopeSelection.SingleFolder(vault.id, folder.id)) {
                                                        selection = VaultScopeSelection.SingleVault(vault.id)
                                                    }
                                                    onDeleteFolder(folder.id)
                                                },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete Folder", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    },
                                    selected = selection == VaultScopeSelection.SingleFolder(vault.id, folder.id),
                                    onClick = {
                                        selection = VaultScopeSelection.SingleFolder(vault.id, folder.id)
                                        scope.launch { drawerState.close() }
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Delete, null) },
                        label = { Text("Trash (${unlocked.items.count { it.isTrashed }})") },
                        selected = selection == VaultScopeSelection.Trash,
                        onClick = {
                            selection = VaultScopeSelection.Trash
                            scope.launch { drawerState.close() }
                        }
                    )
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                if (selectedIds.isNotEmpty()) {
                    TopAppBar(
                        colors = glassTopAppBarColors(),
                        navigationIcon = {
                            IconButton(onClick = { selectedIds = emptySet() }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear Selection")
                            }
                        },
                        title = { Text("${selectedIds.size} selected", fontWeight = FontWeight.Bold) },
                        actions = {
                            IconButton(onClick = {
                                selectedIds = filteredItems.map { it.id }.toSet()
                            }) {
                                Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                            }
                            IconButton(onClick = { showBatchMoveDialog = true }) {
                                Icon(Icons.Default.DriveFileMove, contentDescription = "Move Selected")
                            }
                            IconButton(onClick = {
                                onBatchTrash(selectedIds)
                                selectedIds = emptySet()
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Trash Selected")
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        colors = glassTopAppBarColors(),
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "Vaults")
                            }
                        },
                        title = { Text(headerTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                        actions = {
                            if (selection == VaultScopeSelection.Trash && filteredItems.isNotEmpty()) {
                                TextButton(onClick = onEmptyTrash) { Text("Empty") }
                            }
                            IconButton(
                                onClick = onPushToRepo,
                                enabled = !isSyncingGit,
                                modifier = Modifier.testTag("push_repo_button")
                            ) {
                                if (isSyncingGit) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Default.CloudUpload, contentDescription = "Push to Private Repo")
                                }
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                                }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    ItemSortMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(mode.label) },
                                            onClick = { sortMode = mode; showSortMenu = false }
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = onLockApp) {
                                Icon(Icons.Default.Lock, contentDescription = "Lock Vault")
                            }
                        }
                    )
                }
            },
            floatingActionButton = {
                if (selection != VaultScopeSelection.Trash && activeVaultId.isNotEmpty()) {
                    FloatingGlassFab(
                        icon = Icons.Default.Add,
                        contentDescription = "New Item",
                        onClick = { showCreateItemSheet = true },
                        modifier = Modifier.padding(bottom = bottomDockPadding)
                    )
                }
            }
        ) { pad ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding())
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search items, URLs, usernames...") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(26.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                if (syncConflicts.isNotEmpty()) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        GlassBanner(
                            text = "${syncConflicts.size} sync conflict(s) detected — tap here to review",
                            accent = DangerRed,
                            modifier = Modifier.clickable { showConflictDialog = true }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null && !authenticatorOnly,
                        onClick = { selectedCategory = null; authenticatorOnly = false },
                        shape = RoundedCornerShape(18.dp),
                        colors = glassChipColors(),
                        label = { Text("All") }
                    )
                    FilterChip(
                        selected = authenticatorOnly,
                        onClick = {
                            authenticatorOnly = !authenticatorOnly
                            if (authenticatorOnly) selectedCategory = null
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = glassChipColors(),
                        label = { Text("2FA Codes") }
                    )
                    ItemCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat && !authenticatorOnly,
                            onClick = {
                                authenticatorOnly = false
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = glassChipColors(),
                            label = { Text(cat.name) }
                        )
                    }
                }

                if (availableTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTags.forEach { tag ->
                            FilterChip(
                                selected = selectedTag.equals(tag, ignoreCase = true),
                                onClick = {
                                    selectedTag = if (selectedTag.equals(tag, ignoreCase = true)) null else tag
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = glassChipColors(),
                                label = { Text("#$tag") }
                            )
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (selection == VaultScopeSelection.Trash) "Trash is empty" else "No items yet",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            if (selection != VaultScopeSelection.Trash) {
                                Text(
                                    text = "Tap + to add Logins, Aliases, Cards, Notes, Wi-Fi, SSH Keys & more",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    val pinned = filteredItems.filter { it.isPinned && selection != VaultScopeSelection.Trash }
                    val regular = if (selection == VaultScopeSelection.Trash) filteredItems else filteredItems.filter { !it.isPinned }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (pinned.isNotEmpty()) {
                            item {
                                Text(
                                    "Pinned",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            items(pinned, key = { "pin_${it.id}" }) { item ->
                                VaultItemRow(
                                    item = item,
                                    isSelected = item.id in selectedIds,
                                    showAppIcons = showAppIcons,
                                    authenticatorMode = authenticatorOnly,
                                    epochSec = nowEpochSec,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            onOpenItem(item.id)
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                    },
                                    onCopyQuickSecret = onCopyQuickSecret
                                )
                            }
                            item { Spacer(Modifier.height(4.dp)) }
                        }

                        if (regular.isNotEmpty()) {
                            if (pinned.isNotEmpty()) {
                                item {
                                    Text(
                                        "Items",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            items(regular, key = { it.id }) { item ->
                                VaultItemRow(
                                    item = item,
                                    isSelected = item.id in selectedIds,
                                    showAppIcons = showAppIcons,
                                    authenticatorMode = authenticatorOnly,
                                    epochSec = nowEpochSec,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            onOpenItem(item.id)
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                    },
                                    onCopyQuickSecret = onCopyQuickSecret
                                )
                            }
                        }
                        item { Spacer(Modifier.height(bottomDockPadding + 92.dp)) }
                    }
                }
            }
        }
    }

    if (showCreateItemSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateItemSheet = false },
            containerColor = if (isDark) Color(0xF0151228) else Color(0xF5F7F9FF),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Create Item", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                ItemCategory.entries.forEach { cat ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            GlassIconOrb(
                                icon = categoryIcon(cat),
                                accent = categoryColor(cat),
                                size = 38.dp,
                                iconSize = 20.dp,
                                shape = CircleShape
                            )
                        },
                        headlineContent = { Text(cat.name) },
                        modifier = Modifier
                            .testTag("create_category_${cat.name}")
                            .clickable {
                            showCreateItemSheet = false
                            onCreateItem(cat, activeVaultId, activeFolderId)
                        }
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showCreateVaultDialog) {
        var newVaultName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateVaultDialog = false },
            title = { Text("Create New Vault") },
            text = {
                OutlinedTextField(
                    value = newVaultName,
                    onValueChange = { newVaultName = it },
                    label = { Text("Vault Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newVaultName.isNotBlank()) {
                            onCreateVault(newVaultName)
                            showCreateVaultDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateVaultDialog = false }) { Text("Cancel") }
            }
        )
    }

    createFolderForVault?.let { (vId, parentId) ->
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { createFolderForVault = null },
            title = { Text("Create Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (folderName.isNotBlank()) {
                            onCreateFolder(vId, folderName, parentId)
                            createFolderForVault = null
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createFolderForVault = null }) { Text("Cancel") }
            }
        )
    }

    if (showBatchMoveDialog && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchMoveDialog = false },
            title = { Text("Move ${selectedIds.size} item(s) to Vault") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    unlocked.vaults.forEach { vault ->
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                onBatchMove(selectedIds, vault.id, null)
                                selectedIds = emptySet()
                                showBatchMoveDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(vault.name) }
                        unlocked.folders.filter { it.vaultId == vault.id }.forEach { folder ->
                            TextButton(
                                onClick = {
                                    onBatchMove(selectedIds, vault.id, folder.id)
                                    selectedIds = emptySet()
                                    showBatchMoveDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("${vault.name} / ${folder.name}") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchMoveDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showConflictDialog && syncConflicts.isNotEmpty()) {
        val conflict = syncConflicts.first()
        AlertDialog(
            onDismissRequest = { showConflictDialog = false },
            title = { Text("Resolve Sync Conflict (${syncConflicts.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(conflict.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Both this device and the remote repository modified this item offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    conflict.localItem?.let {
                        Text("Local title: ${it.title} (${it.updatedAt})", style = MaterialTheme.typography.labelSmall)
                    }
                    conflict.remoteItem?.let {
                        Text("Remote title: ${it.title} (${it.updatedAt})", style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            onResolveConflict(conflict.itemId, ConflictDecision.KeepLocal)
                            if (syncConflicts.size <= 1) showConflictDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Keep Local Version") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            onResolveConflict(conflict.itemId, ConflictDecision.KeepRemote)
                            if (syncConflicts.size <= 1) showConflictDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Keep Remote Version") }
                    androidx.compose.material3.Button(
                        onClick = {
                            onResolveConflict(conflict.itemId, ConflictDecision.KeepBoth)
                            if (syncConflicts.size <= 1) showConflictDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Keep Both Copies") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConflictDialog = false }) { Text("Close") }
            }
        )
    }
}

private fun itemTotpUri(item: VaultItem): String? = when (val c = item.content) {
    is ItemContent.Login -> c.totpUri.takeIf { it.isNotBlank() }
        ?: c.customFields.firstOrNull { it.type == CustomFieldType.Totp && it.textValue.isNotBlank() }?.textValue
    is ItemContent.Custom -> c.customFields.firstOrNull { it.type == CustomFieldType.Totp && it.textValue.isNotBlank() }?.textValue
    else -> null
}

@Composable
private fun rememberAppIconBitmap(packageName: String?, enabled: Boolean): ImageBitmap? {
    if (!enabled || packageName.isNullOrBlank()) return null
    val context = LocalContext.current
    return remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toBitmap(width = 88, height = 88).asImageBitmap()
        }.getOrNull()
    }
}

@Composable
private fun VaultItemRow(
    item: VaultItem,
    isSelected: Boolean = false,
    showAppIcons: Boolean = true,
    authenticatorMode: Boolean = false,
    epochSec: Long = System.currentTimeMillis() / 1000L,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onCopyQuickSecret: (String, String) -> Unit
) {
    val accent = if (isSelected) MaterialTheme.colorScheme.primary else categoryColor(item.content.category)
    val totpUri = itemTotpUri(item)
    val liveTotp = remember(totpUri, epochSec, authenticatorMode, item.requireAuthPrompt) {
        if (totpUri != null && !item.requireAuthPrompt) TotpEngine.generateCode(totpUri, epochSec).getOrNull() else null
    }
    val quickSecret: Pair<String, String>? = when {
        authenticatorMode && liveTotp != null -> "2FA Code" to liveTotp.code
        item.requireAuthPrompt -> null
        else -> when (val c = item.content) {
            is ItemContent.Login -> c.password.takeIf { it.isNotBlank() }?.let { "Password" to it }
            is ItemContent.Alias -> c.aliasEmail.takeIf { it.isNotBlank() }?.let { "Alias" to it }
            is ItemContent.CreditCard -> c.number.takeIf { it.isNotBlank() }?.let { "Card Number" to it }
            is ItemContent.WifiNetwork -> c.password.takeIf { it.isNotBlank() }?.let { "Wi-Fi Password" to it }
            is ItemContent.SshKey -> c.publicKey.takeIf { it.isNotBlank() }?.let { "Public Key" to it }
            else -> null
        }
    }
    val hasTotp = totpUri != null
    val firstPkg = (item.content as? ItemContent.Login)?.packageNames?.firstOrNull()
    val appIcon = rememberAppIconBitmap(firstPkg, showAppIcons)

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        accentColor = if (isSelected) accent else null,
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                isSelected -> GlassIconOrb(
                    icon = Icons.Default.CheckCircle,
                    accent = MaterialTheme.colorScheme.primary,
                    size = 44.dp,
                    iconSize = 24.dp,
                    shape = RoundedCornerShape(14.dp)
                )
                appIcon != null -> Image(
                    bitmap = appIcon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                else -> GlassIconOrb(
                    icon = categoryIcon(item.content.category),
                    accent = accent,
                    size = 44.dp,
                    iconSize = 22.dp,
                    shape = RoundedCornerShape(14.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.requireAuthPrompt) Icon(Icons.Default.Lock, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    if (item.isPinned) Icon(Icons.Default.PushPin, null, modifier = Modifier.size(14.dp), tint = accent)
                    if (hasTotp) Icon(Icons.Default.QrCode2, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                    if (item.attachments.isNotEmpty()) Icon(Icons.Default.AttachFile, null, modifier = Modifier.size(14.dp))
                }
                if (authenticatorMode && liveTotp != null) {
                    Text(
                        text = "${liveTotp.code.chunked(3).joinToString(" ")}  •  ${liveTotp.remainingSeconds}s",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    val sub = listOfNotNull(
                        itemSubtitle(item).takeIf { it.isNotBlank() },
                        item.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
                    ).joinToString(" • ")
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (quickSecret != null && !isSelected) {
                IconButton(onClick = { onCopyQuickSecret(quickSecret.first, quickSecret.second) }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy ${quickSecret.first}", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

internal fun itemMatchesQuery(item: VaultItem, normalizedQuery: String): Boolean {
    if (normalizedQuery.isBlank()) return true
    if (item.title.contains(normalizedQuery, ignoreCase = true) ||
        item.note.contains(normalizedQuery, ignoreCase = true) ||
        item.tags.any { it.contains(normalizedQuery, ignoreCase = true) } ||
        itemSubtitle(item).contains(normalizedQuery, ignoreCase = true)
    ) {
        return true
    }
    return when (val c = item.content) {
        is ItemContent.Login -> {
            c.email.contains(normalizedQuery, ignoreCase = true) ||
                c.username.contains(normalizedQuery, ignoreCase = true) ||
                c.websites.any { it.contains(normalizedQuery, ignoreCase = true) } ||
                c.packageNames.any { it.contains(normalizedQuery, ignoreCase = true) } ||
                c.customFields.any {
                    it.label.contains(normalizedQuery, ignoreCase = true) ||
                        it.textValue.contains(normalizedQuery, ignoreCase = true)
                }
        }
        is ItemContent.Alias -> {
            c.aliasEmail.contains(normalizedQuery, ignoreCase = true) ||
                c.forwardToEmail.contains(normalizedQuery, ignoreCase = true) ||
                c.domain.contains(normalizedQuery, ignoreCase = true)
        }
        is ItemContent.CreditCard -> {
            c.cardHolder.contains(normalizedQuery, ignoreCase = true) ||
                c.brand.name.contains(normalizedQuery, ignoreCase = true) ||
                c.number.takeLast(4).contains(normalizedQuery, ignoreCase = true) ||
                c.customFields.any {
                    it.label.contains(normalizedQuery, ignoreCase = true) ||
                        it.textValue.contains(normalizedQuery, ignoreCase = true)
                }
        }
        is ItemContent.Identity -> {
            listOf(
                c.personal.fullName, c.personal.firstName, c.personal.lastName,
                c.personal.email, c.personal.phoneNumber,
                c.address.organization, c.address.city, c.address.countryOrRegion,
                c.work.company, c.work.jobTitle, c.work.workEmail,
                c.contact.website, c.contact.xHandle
            ).any { it.contains(normalizedQuery, ignoreCase = true) } ||
                c.personal.customFields.any { it.label.contains(normalizedQuery, ignoreCase = true) || it.textValue.contains(normalizedQuery, ignoreCase = true) } ||
                c.extraSections.any { sec ->
                    sec.title.contains(normalizedQuery, ignoreCase = true) ||
                        sec.fields.any { it.label.contains(normalizedQuery, ignoreCase = true) || it.textValue.contains(normalizedQuery, ignoreCase = true) }
                }
        }
        is ItemContent.WifiNetwork -> c.ssid.contains(normalizedQuery, ignoreCase = true)
        is ItemContent.SshKey -> c.keyType.name.contains(normalizedQuery, ignoreCase = true) || c.publicKey.contains(normalizedQuery, ignoreCase = true)
        is ItemContent.Custom -> {
            c.customFields.any { it.label.contains(normalizedQuery, ignoreCase = true) || it.textValue.contains(normalizedQuery, ignoreCase = true) } ||
                c.extraSections.any { sec ->
                    sec.title.contains(normalizedQuery, ignoreCase = true) ||
                        sec.fields.any { it.label.contains(normalizedQuery, ignoreCase = true) || it.textValue.contains(normalizedQuery, ignoreCase = true) }
                }
        }
        is ItemContent.Note -> false
    }
}
