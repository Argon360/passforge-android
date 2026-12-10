package com.passforge.cli

import com.passforge.core.crypto.EncryptionKey
import com.passforge.core.crypto.VaultCrypto
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import com.passforge.core.generators.PassphraseOptions
import com.passforge.core.generators.PasswordGenerator
import com.passforge.core.generators.RandomPasswordOptions
import com.passforge.core.security.SecurityAnalyzer
import com.passforge.core.sync.EncryptedSyncSnapshot
import com.passforge.core.sync.GitSyncConfig
import com.passforge.core.sync.GitSyncEngine
import com.passforge.core.totp.TotpEngine
import java.io.File
import java.util.UUID

data class CliVaultState(
    val snapshot: EncryptedSyncSnapshot,
    val rootKey: EncryptionKey,
    val vaults: List<Vault>,
    val vaultKeys: Map<String, EncryptionKey>,
    val items: List<VaultItem>
)

class PassForgeCliEngine(private val vaultDir: File) {

    fun initVault(masterPassword: CharArray, vaultName: String = "Personal"): CliVaultState {
        val (manifest, rootKey) = VaultCrypto.initializeVaultSystem(masterPassword)
        val now = System.currentTimeMillis()
        val vault = Vault(
            id = UUID.randomUUID().toString(),
            name = vaultName,
            isPrimary = true,
            createdAt = now,
            updatedAt = now
        )
        val (vaultEnv, vaultKey) = VaultCrypto.encryptVault(rootKey, vault)
        val snapshot = EncryptedSyncSnapshot(
            manifest = manifest,
            vaults = listOf(vaultEnv),
            folders = emptyList(),
            items = emptyList()
        )
        GitSyncEngine.writeSnapshotToDir(vaultDir, snapshot)
        return CliVaultState(
            snapshot = snapshot,
            rootKey = rootKey,
            vaults = listOf(vault),
            vaultKeys = mapOf(vault.id to vaultKey),
            items = emptyList()
        )
    }

    fun unlock(masterPassword: CharArray): CliVaultState {
        val snapshot = GitSyncEngine.readSnapshotFromDir(vaultDir)
            ?: error("No PassForge vault found in ${vaultDir.absolutePath}")
        val rootKey = VaultCrypto.unlockRootKey(masterPassword, snapshot.manifest)
        val vaults = mutableListOf<Vault>()
        val vaultKeys = mutableMapOf<String, EncryptionKey>()
        snapshot.vaults.filter { !it.deleted }.forEach { env ->
            runCatching { VaultCrypto.decryptVault(rootKey, env) }.onSuccess { (v, k) ->
                vaults.add(v)
                vaultKeys[v.id] = k
            }
        }
        val folderKeys = mutableMapOf<String, EncryptionKey>()
        snapshot.folders.filter { !it.deleted }.forEach { env ->
            val vKey = vaultKeys[env.vaultId] ?: return@forEach
            runCatching { VaultCrypto.decryptFolder(vKey, env) }.onSuccess { (f, k) ->
                folderKeys[f.id] = k
            }
        }
        val items = snapshot.items.filter { !it.deleted }.mapNotNull { env ->
            val parentKey = env.folderId?.let { folderKeys[it] } ?: vaultKeys[env.vaultId] ?: return@mapNotNull null
            runCatching { VaultCrypto.decryptItem(parentKey, env).first }.getOrNull()
        }
        return CliVaultState(snapshot, rootKey, vaults, vaultKeys, items)
    }

    fun addLogin(
        masterPassword: CharArray,
        title: String,
        username: String = "",
        email: String = "",
        password: String = PasswordGenerator.generateRandom(RandomPasswordOptions()),
        url: String = "",
        totpUri: String = "",
        tags: List<String> = emptyList()
    ): VaultItem {
        val state = unlock(masterPassword)
        val targetVault = state.vaults.firstOrNull { it.isPrimary } ?: state.vaults.firstOrNull()
            ?: error("No vault available")
        val vKey = state.vaultKeys[targetVault.id] ?: error("Vault key missing")
        val now = System.currentTimeMillis()
        val item = VaultItem(
            id = UUID.randomUUID().toString(),
            vaultId = targetVault.id,
            title = title,
            content = ItemContent.Login(
                email = email,
                username = username,
                password = password,
                websites = listOfNotNull(url.takeIf { it.isNotBlank() }),
                totpUri = totpUri
            ),
            tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            createdAt = now,
            updatedAt = now
        )
        val (itemEnv, _) = VaultCrypto.encryptItem(vKey, item)
        val updated = state.snapshot.copy(items = state.snapshot.items + itemEnv)
        GitSyncEngine.writeSnapshotToDir(vaultDir, updated)
        return item
    }

    fun syncRemote(config: GitSyncConfig, lastSyncAt: Long = 0L): String {
        val local = GitSyncEngine.readSnapshotFromDir(vaultDir)
            ?: error("Initialize or unlock a vault before syncing")
        val res = GitSyncEngine.syncWithRemote(vaultDir, local, config, lastSyncAt).getOrThrow()
        val conflictNote = if (res.conflicts.isNotEmpty()) " (${res.conflicts.size} conflict(s) detected)" else ""
        return "Synced: pulled ${res.pulledFiles}, pushed ${res.pushedFiles} file(s)$conflictNote"
    }
}

fun main(args: Array<String>) {
    if (args.isEmpty()) {
        printUsage()
        return
    }
    val dirPath = System.getenv("PASSFORGE_DIR")
        ?: File(System.getProperty("user.home"), ".passforge").absolutePath
    val engine = PassForgeCliEngine(File(dirPath))

    when (args[0].lowercase()) {
        "generate" -> {
            val passphrase = args.contains("--passphrase")
            val pw = if (passphrase) {
                PasswordGenerator.generatePassphrase(PassphraseOptions())
            } else {
                PasswordGenerator.generateRandom(RandomPasswordOptions())
            }
            println(pw)
        }
        "init" -> {
            val pw = promptPassword("New Master Password: ")
            engine.initVault(pw)
            println("Initialized encrypted vault at $dirPath")
        }
        "list" -> {
            val pw = promptPassword("Master Password: ")
            val state = engine.unlock(pw)
            state.items.filter { !it.isTrashed }.forEach { item ->
                val tagSuffix = if (item.tags.isNotEmpty()) " [${item.tags.joinToString(",")}]" else ""
                println("${item.content.category}\t${item.title}$tagSuffix")
            }
        }
        "get" -> {
            val query = args.drop(1).joinToString(" ").trim()
            val pw = promptPassword("Master Password: ")
            val state = engine.unlock(pw)
            val match = state.items.firstOrNull { !it.isTrashed && it.title.contains(query, ignoreCase = true) }
                ?: error("No item matching '$query'")
            println("Title: ${match.title}")
            when (val c = match.content) {
                is ItemContent.Login -> {
                    println("Email: ${c.email}")
                    println("Username: ${c.username}")
                    println("Password: ${c.password}")
                    if (c.totpUri.isNotBlank()) {
                        TotpEngine.generateCode(c.totpUri).onSuccess {
                            println("2FA TOTP: ${it.code} (${it.remainingSeconds}s left)")
                        }
                    }
                }
                else -> println("Category: ${c.category}")
            }
        }
        "totp" -> {
            val query = args.drop(1).joinToString(" ").trim()
            val pw = promptPassword("Master Password: ")
            val state = engine.unlock(pw)
            val login = state.items
                .filter { !it.isTrashed }
                .firstOrNull { it.title.contains(query, ignoreCase = true) && it.content is ItemContent.Login }
                ?.content as? ItemContent.Login ?: error("No login matching '$query'")
            val code = TotpEngine.generateCode(login.totpUri).getOrThrow()
            println("${code.code} (${code.remainingSeconds}s)")
        }
        "watchtower" -> {
            val pw = promptPassword("Master Password: ")
            val state = engine.unlock(pw)
            val report = SecurityAnalyzer.analyze(state.items)
            println("Vulnerable: ${report.vulnerableItems.size}, Weak: ${report.weakItems.size}, Reused groups: ${report.reusedGroups.size}, Missing 2FA: ${report.missing2faItems.size}, Stale: ${report.stalePasswords.size}, Expiring cards: ${report.expiringCards.size}, Expiring dates: ${report.expiringDates.size}")
        }
        "sync" -> {
            val remote = flagValue(args, "--remote") ?: error("Pass --remote <https://...>")
            val branch = flagValue(args, "--branch") ?: "main"
            val user = flagValue(args, "--user") ?: "git"
            val token = flagValue(args, "--token") ?: System.getenv("PASSFORGE_GIT_TOKEN").orEmpty()
            println(engine.syncRemote(GitSyncConfig(remote, branch, user, token)))
        }
        else -> printUsage()
    }
}

private fun flagValue(args: Array<String>, flag: String): String? {
    val idx = args.indexOf(flag)
    return if (idx >= 0 && idx + 1 < args.size) args[idx + 1] else null
}

private fun promptPassword(prompt: String): CharArray {
    System.getenv("PASSFORGE_MASTER_PASSWORD")?.let { if (it.isNotEmpty()) return it.toCharArray() }
    val console = System.console()
    return console?.readPassword(prompt) ?: run {
        print(prompt)
        System.out.flush()
        readlnOrNull().orEmpty().toCharArray()
    }
}

private fun printUsage() {
    println(
        """
        PassForge Companion CLI
        Commands:
          init                    Initialize local encrypted vault
          list                    List unlocked vault items
          get <title>             Show login secret & 2FA code
          totp <title>            Show current TOTP code
          generate [--passphrase] Generate random password or passphrase
          watchtower              Inspect security & expiry report
          sync --remote <url> [--branch main] [--user git] [--token PAT]
        """.trimIndent()
    )
}
