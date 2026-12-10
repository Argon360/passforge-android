package com.passforge.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.passforge.app.clipboard.ClipboardHelper
import com.passforge.app.data.PassForgeSettings
import com.passforge.app.data.ThemeMode
import com.passforge.app.data.VaultAuthState
import com.passforge.app.security.KeystoreHelper
import com.passforge.app.ui.screens.AuthScreen
import com.passforge.app.ui.screens.GeneratorScreen
import com.passforge.app.ui.screens.ItemDetailScreen
import com.passforge.app.ui.screens.ItemEditorScreen
import com.passforge.app.ui.screens.SecurityCenterScreen
import com.passforge.app.ui.screens.SettingsScreen
import com.passforge.app.ui.screens.VaultsHomeScreen
import com.passforge.app.ui.theme.FloatingGlassDock
import com.passforge.app.ui.theme.GlassNavDestination
import com.passforge.app.ui.theme.LiquidGlassRoot
import com.passforge.app.ui.theme.PassForgeTheme
import com.passforge.core.domain.ItemCategory
import kotlinx.coroutines.launch

private sealed interface AppRoute {
    data object MainTabs : AppRoute
    data class ItemDetail(val itemId: String) : AppRoute
    data class ItemEditor(
        val existingItemId: String?,
        val category: ItemCategory,
        val vaultId: String,
        val folderId: String?
    ) : AppRoute
}

class MainActivity : FragmentActivity() {

    private val app by lazy { application as PassForgeApp }
    private var pendingShortcutAction by mutableStateOf<String?>(null)

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            app.repository.checkAutoLockOnResume()
        }
    }

    override fun onStop() {
        super.onStop()
        lifecycleScope.launch {
            app.preferences.recordBackgroundTimestamp(System.currentTimeMillis())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcutAction = intent.getStringExtra("passforge_shortcut")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingShortcutAction = intent?.getStringExtra("passforge_shortcut")

        setContent {
            val authState by app.repository.authState.collectAsState()
            val breachCounts by app.repository.breachCounts.collectAsState()
            val syncConflicts by app.repository.syncConflicts.collectAsState()
            val settings by app.preferences.settingsFlow.collectAsState(initial = PassForgeSettings())
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }
            var showPrivacyCover by remember { mutableStateOf(false) }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, settings.coverRecentsBlur) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_PAUSE -> {
                            if (!isFinishing && !isDestroyed && settings.coverRecentsBlur) {
                                showPrivacyCover = true
                            }
                        }
                        Lifecycle.Event.ON_RESUME, Lifecycle.Event.ON_DESTROY -> {
                            showPrivacyCover = false
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(settings.allowScreenshots) {
                if (settings.allowScreenshots) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE
                    )
                }
            }

            suspend fun showFeedback(
                message: String,
                actionLabel: String? = null,
                duration: SnackbarDuration = SnackbarDuration.Short
            ): SnackbarResult {
                snackbarHostState.currentSnackbarData?.dismiss()
                return snackbarHostState.showSnackbar(
                    message = message,
                    actionLabel = actionLabel,
                    duration = duration
                )
            }

            fun copyWithToast(label: String, value: String, sensitive: Boolean) {
                ClipboardHelper.copy(
                    context = this,
                    label = label,
                    text = value,
                    isSensitive = sensitive,
                    clearAfterSeconds = settings.clipboardClearSeconds
                )
                scope.launch {
                    val note = if (sensitive && settings.clipboardClearSeconds > 0) {
                        "$label copied (clears in ${settings.clipboardClearSeconds}s)"
                    } else {
                        "$label copied"
                    }
                    showFeedback(note)
                }
            }

            val sysDark = isSystemInDarkTheme()
            val effectiveDark = when (settings.themeMode) {
                ThemeMode.System -> sysDark
                ThemeMode.Dark -> true
                ThemeMode.Light -> false
            }
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            PassForgeTheme(
                themeMode = settings.themeMode,
                uiStyle = settings.uiStyle,
                themePalette = settings.themePalette
            ) {
                var currentTab by rememberSaveable { mutableIntStateOf(0) }
                var route by remember { mutableStateOf<AppRoute>(AppRoute.MainTabs) }
                var isPushingGit by remember { mutableStateOf(false) }
                var hideDockForModal by remember { mutableStateOf(false) }
                var authenticatorTrigger by remember { mutableIntStateOf(0) }

                LaunchedEffect(pendingShortcutAction, authState) {
                    val act = pendingShortcutAction
                    val unlockedState = authState as? VaultAuthState.Unlocked
                    if (act != null && unlockedState != null) {
                        pendingShortcutAction = null
                        when (act) {
                            "generate" -> {
                                route = AppRoute.MainTabs
                                currentTab = 2
                            }
                            "authenticator" -> {
                                route = AppRoute.MainTabs
                                currentTab = 0
                                authenticatorTrigger++
                            }
                            "new_login" -> {
                                val targetVaultId = unlockedState.vaults.firstOrNull { it.isPrimary }?.id
                                    ?: unlockedState.vaults.firstOrNull()?.id.orEmpty()
                                if (targetVaultId.isNotEmpty()) {
                                    route = AppRoute.ItemEditor(null, ItemCategory.Login, targetVaultId, null)
                                }
                            }
                            "lock" -> app.repository.lockVault()
                        }
                    }
                }

                LaunchedEffect(currentTab, route) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                }

                val showMainDock = authState is VaultAuthState.Unlocked && route is AppRoute.MainTabs && !hideDockForModal
                val dockDestinations = remember {
                    listOf(
                        GlassNavDestination("Vaults", Icons.Default.Lock),
                        GlassNavDestination("Security", Icons.Default.Shield),
                        GlassNavDestination("Generate", Icons.Default.AutoAwesome),
                        GlassNavDestination("Settings", Icons.Default.Settings)
                    )
                }

                LiquidGlassRoot(
                    bottomDockPadding = if (authState is VaultAuthState.Unlocked && route is AppRoute.MainTabs) 92.dp else 0.dp,
                    overlay = {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    bottom = if (showMainDock) 96.dp else 20.dp,
                                    start = 16.dp,
                                    end = 16.dp
                                )
                        ) {
                            SnackbarHost(snackbarHostState)
                        }
                        AnimatedVisibility(
                            visible = showMainDock,
                            enter = fadeIn() + slideInVertically { it },
                            exit = fadeOut() + slideOutVertically { it },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        ) {
                            FloatingGlassDock(
                                destinations = dockDestinations,
                                selectedIndex = currentTab,
                                onSelect = { currentTab = it }
                            )
                        }
                        val coverBg = MaterialTheme.colorScheme.background
                        val coverActive = showPrivacyCover && authState is VaultAuthState.Unlocked
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    if (coverActive) drawRect(coverBg)
                                }
                        )
                    }
                ) {
                    when (val s = authState) {
                        is VaultAuthState.Unlocked -> {
                            when (val r = route) {
                                AppRoute.MainTabs -> {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        when (currentTab) {
                                            0 -> VaultsHomeScreen(
                                                unlocked = s,
                                                onOpenItem = { itemId -> route = AppRoute.ItemDetail(itemId) },
                                                onCreateItem = { cat, vId, fId ->
                                                    route = AppRoute.ItemEditor(null, cat, vId, fId)
                                                },
                                                onCreateVault = { name -> scope.launch { app.repository.createVault(name) } },
                                                onDeleteVault = { id -> scope.launch { app.repository.deleteVault(id) } },
                                                onCreateFolder = { vId, name, parentId ->
                                                    scope.launch { app.repository.createFolder(vId, name, parentId) }
                                                },
                                                onDeleteFolder = { fId -> scope.launch { app.repository.deleteFolder(fId) } },
                                                onEmptyTrash = { scope.launch { app.repository.emptyTrash() } },
                                                onCopyQuickSecret = { label, value -> copyWithToast(label, value, true) },
                                                onLockApp = { scope.launch { app.repository.lock() } },
                                                isSyncingGit = isPushingGit,
                                                showAppIcons = settings.showAppIcons,
                                                authenticatorShortcutTrigger = authenticatorTrigger,
                                                syncConflicts = syncConflicts,
                                                onResolveConflict = { itemId, decision ->
                                                    scope.launch { app.repository.resolveSyncConflict(itemId, decision) }
                                                },
                                                onBatchTrash = { ids ->
                                                    scope.launch {
                                                        app.repository.batchTrashItems(ids).onSuccess { count ->
                                                            showFeedback("Moved $count item(s) to Trash")
                                                        }
                                                    }
                                                },
                                                onBatchMove = { ids, vId, fId ->
                                                    scope.launch {
                                                        app.repository.batchMoveItems(ids, vId, fId).onSuccess { count ->
                                                            showFeedback("Moved $count item(s)")
                                                        }
                                                    }
                                                },
                                                onModalOverlayChanged = { hideDockForModal = it },
                                                onPushToRepo = {
                                                    if (!isPushingGit) {
                                                        isPushingGit = true
                                                        scope.launch {
                                                            val res = app.repository.syncWithGit()
                                                            isPushingGit = false
                                                            res.fold(
                                                                onSuccess = { msg ->
                                                                    showFeedback(msg)
                                                                },
                                                                onFailure = { err ->
                                                                    val errMsg = err.message ?: "Push failed"
                                                                    if (errMsg.contains("Configure", ignoreCase = true)) {
                                                                        val action = showFeedback(
                                                                            message = errMsg,
                                                                            actionLabel = "Settings",
                                                                            duration = SnackbarDuration.Long
                                                                        )
                                                                        if (action == SnackbarResult.ActionPerformed) {
                                                                            currentTab = 3
                                                                        }
                                                                    } else {
                                                                        showFeedback("Push failed: $errMsg")
                                                                    }
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            )

                                            1 -> SecurityCenterScreen(
                                                unlocked = s,
                                                breachCounts = breachCounts,
                                                onRunBreachCheck = { app.repository.runBreachChecks() },
                                                onOpenItem = { itemId -> route = AppRoute.ItemDetail(itemId) }
                                            )

                                            2 -> GeneratorScreen(
                                                defaultAliasDomain = settings.aliasDefaultDomain,
                                                passwordHistory = s.passwordHistory,
                                                onCopy = ::copyWithToast,
                                                onSavePasswordToHistory = { pw ->
                                                    scope.launch { app.repository.recordGeneratedPassword(pw) }
                                                },
                                                onClearHistory = {
                                                    scope.launch { app.repository.clearPasswordHistory() }
                                                },
                                                relayProvider = settings.aliasRelayProvider,
                                                hasRelayToken = settings.hasAliasRelayToken,
                                                onProvisionRelayAlias = { hint ->
                                                    app.repository.createForwardedAlias(hint).map { it.email }
                                                }
                                            )

                                            3 -> SettingsScreen(
                                                settings = settings,
                                                unlocked = s,
                                                prefs = app.preferences,
                                                repo = app.repository,
                                                onShowMessage = { msg ->
                                                    scope.launch { showFeedback(msg) }
                                                },
                                                onDismissMessage = {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                }
                                            )
                                        }
                                    }
                                }

                            is AppRoute.ItemDetail -> {
                                val item = s.items.find { it.id == r.itemId }
                                if (item == null) {
                                    route = AppRoute.MainTabs
                                } else {
                                    ItemDetailScreen(
                                        item = item,
                                        unlocked = s,
                                        onBack = { route = AppRoute.MainTabs },
                                        onEdit = {
                                            route = AppRoute.ItemEditor(
                                                existingItemId = item.id,
                                                category = item.content.category,
                                                vaultId = item.vaultId,
                                                folderId = item.folderId
                                            )
                                        },
                                        onTogglePin = { scope.launch { app.repository.togglePin(item.id) } },
                                        onTrash = { scope.launch { app.repository.trashItem(item.id) } },
                                        onRestore = { scope.launch { app.repository.restoreItem(item.id) } },
                                        onDeleteForever = { scope.launch { app.repository.deleteItemPermanently(item.id) } },
                                        onCopy = ::copyWithToast,
                                        onAddAttachment = { uri -> app.repository.addAttachmentFromUri(item.id, uri) },
                                        onDecryptAttachment = { meta -> app.repository.decryptAttachmentToCache(item.id, meta) },
                                        onDecryptAttachmentBytes = { meta -> app.repository.decryptAttachmentBytes(item.id, meta) },
                                        onExportEncryptedItem = { pw -> app.repository.exportSingleItemEncrypted(item.id, pw) },
                                        onAuthenticateSensitiveItem = { onOk, onErr ->
                                            if (KeystoreHelper.isBiometricAvailable(this)) {
                                                KeystoreHelper.promptBiometric(
                                                    activity = this,
                                                    title = "Unlock Protected Item",
                                                    subtitle = item.title,
                                                    onSuccess = onOk,
                                                    onError = onErr
                                                )
                                            } else {
                                                onOk()
                                            }
                                        },
                                        onToggleExclusion = { excl ->
                                            scope.launch { app.repository.toggleSecurityExclusion(item.id, excl) }
                                        },
                                        onSaveUpdatedItem = { updated -> scope.launch { app.repository.saveItem(updated) } },
                                        onBeforeExternalLaunch = { app.repository.suppressNextAutoLock() },
                                        onToggleAliasActive = { aliasItem, targetEnabled ->
                                            app.repository.toggleAliasActive(aliasItem, targetEnabled)
                                        }
                                    )
                                }
                            }

                            is AppRoute.ItemEditor -> {
                                val existing = r.existingItemId?.let { id -> s.items.find { it.id == id } }
                                ItemEditorScreen(
                                    existingItem = existing,
                                    initialCategory = r.category,
                                    initialVaultId = r.vaultId,
                                    initialFolderId = r.folderId,
                                    defaultAliasDomain = settings.aliasDefaultDomain,
                                    unlocked = s,
                                    onBack = {
                                        route = if (existing != null) AppRoute.ItemDetail(existing.id) else AppRoute.MainTabs
                                    },
                                    onSave = { item ->
                                        scope.launch {
                                            app.repository.saveItem(item)
                                            route = AppRoute.ItemDetail(item.id)
                                        }
                                    },
                                    relayProvider = settings.aliasRelayProvider,
                                    hasRelayToken = settings.hasAliasRelayToken,
                                    onProvisionRelayAlias = { hint, noteText ->
                                        app.repository.createForwardedAlias(hint, noteText)
                                    }
                                )
                            }
                        }
                    }

                    else -> {
                        AuthScreen(
                            authState = s,
                            activity = this,
                            onSetupNew = { pw, name, onResult ->
                                scope.launch { onResult(app.repository.setupNewVault(pw, name)) }
                            },
                            onSetupGit = { cfg, pw, onResult ->
                                scope.launch { onResult(app.repository.setupFromGitRemote(cfg, pw)) }
                            },
                            onUnlockMaster = { pw, extra, onResult ->
                                scope.launch { onResult(app.repository.unlockWithMasterPassword(pw, extra)) }
                            },
                            onUnlockPin = { pin, onResult ->
                                scope.launch { onResult(app.repository.unlockWithPin(pin)) }
                            },
                            onUnlockBiometric = { onResult ->
                                scope.launch { onResult(app.repository.unlockWithBiometricSuccess()) }
                            }
                        )
                    }
                }
                }
            }
        }
    }
}
