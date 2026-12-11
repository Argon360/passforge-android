package com.passforge.core.sync

import com.passforge.core.crypto.EncryptedFolderEnvelope
import com.passforge.core.crypto.EncryptedItemEnvelope
import com.passforge.core.crypto.EncryptedPasswordHistoryEnvelope
import com.passforge.core.crypto.EncryptedVaultEnvelope
import com.passforge.core.crypto.VaultManifest
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

data class GitSyncConfig(
    val remoteUrl: String,
    val branch: String = "main",
    val username: String = "git",
    val token: String = "",
    val authorName: String = "PassForge Sync",
    val authorEmail: String = "sync@passforge.local"
)

data class EncryptedSyncSnapshot(
    val manifest: VaultManifest,
    val vaults: List<EncryptedVaultEnvelope>,
    val folders: List<EncryptedFolderEnvelope>,
    val items: List<EncryptedItemEnvelope>,
    val passwordHistory: EncryptedPasswordHistoryEnvelope? = null,
    val attachmentChunks: Map<String, List<ByteArray>> = emptyMap()
)

data class SyncConflictRecord(
    val itemId: String,
    val localEnvelope: EncryptedItemEnvelope,
    val remoteEnvelope: EncryptedItemEnvelope
)

data class GitSyncResult(
    val pulledFiles: Int,
    val pushedFiles: Int,
    val mergedSnapshot: EncryptedSyncSnapshot,
    val commitMessage: String,
    val conflicts: List<SyncConflictRecord> = emptyList()
)

/**
 * Syncs exclusively AES-256-GCM encrypted envelopes and blobs with a private Git repository.
 * No plaintext vault names, item titles, passwords, or attachments are ever written to Git.
 */
object GitSyncEngine {

    private val syncJson = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun syncWithRemote(
        repoDir: File,
        localSnapshot: EncryptedSyncSnapshot,
        config: GitSyncConfig,
        lastSyncAt: Long = 0L
    ): Result<GitSyncResult> = runCatching {
        val creds = if (config.token.isNotBlank()) {
            UsernamePasswordCredentialsProvider(config.username.ifBlank { "git" }, config.token)
        } else null

        val branchRef = "refs/heads/${config.branch}"
        val git = openOrInitRepo(repoDir, config)
        git.use { g ->
            var pulledCount = 0
            var remoteHeadBefore: ObjectId? = null
            if (hasOriginRemote(g)) {
                val remoteRefId = fetchRemoteBranch(g, config.branch, creds)
                if (remoteRefId != null) {
                    remoteHeadBefore = remoteRefId
                    // Ensure local branch points cleanly to origin/<branch> before merging JSON envelopes in Kotlin,
                    // preventing JGit text-merge conflict markers inside encrypted .enc.json files.
                    checkoutOrResetBranch(g, config.branch, remoteRefId)
                    pulledCount = 1
                } else if (g.repository.resolve("HEAD") != null) {
                    ensureOnBranch(g, config.branch)
                }
            }

            val remoteSnapshot = readSnapshotFromDir(repoDir)
            val conflicts = detectItemConflicts(localSnapshot, remoteSnapshot, lastSyncAt)
            val merged = mergeSnapshots(localSnapshot, remoteSnapshot)
            val written = writeSnapshotToDir(repoDir, merged)

            g.add().addFilepattern(".").call()
            g.add().setUpdate(true).addFilepattern(".").call()
            val status = g.status().call()
            val hasChanges = status.added.isNotEmpty() ||
                status.changed.isNotEmpty() ||
                status.modified.isNotEmpty() ||
                status.untracked.isNotEmpty() ||
                status.removed.isNotEmpty() ||
                status.missing.isNotEmpty()

            val commitMsg = "PassForge encrypted sync (${merged.vaults.size} vaults, ${merged.items.size} items)"
            if (hasChanges) {
                g.commit()
                    .setAuthor(config.authorName, config.authorEmail)
                    .setMessage(commitMsg)
                    .call()
            }

            val localHeadAfter = g.repository.resolve("HEAD")
            val needsPush = hasOriginRemote(g) && localHeadAfter != null && localHeadAfter != remoteHeadBefore
            var pushedCount = if (hasChanges) written else 0

            if (needsPush) {
                val pushCmd = g.push()
                    .setRemote("origin")
                    .setRefSpecs(RefSpec("HEAD:$branchRef"))
                creds?.let { pushCmd.setCredentialsProvider(it) }
                val pushResults = pushCmd.call()
                pushResults.forEach { pr ->
                    pr.remoteUpdates.forEach { update ->
                        val st = update.status
                        if (st != RemoteRefUpdate.Status.OK && st != RemoteRefUpdate.Status.UP_TO_DATE) {
                            error("Git push rejected (${st.name}): ${update.message ?: "check remote/token"}")
                        }
                    }
                }
                if (pushedCount == 0) {
                    pushedCount = written
                }
            }

            GitSyncResult(
                pulledFiles = pulledCount,
                pushedFiles = pushedCount,
                mergedSnapshot = merged,
                commitMessage = commitMsg,
                conflicts = conflicts
            )
        }
    }

    fun cloneSnapshot(repoDir: File, config: GitSyncConfig): Result<EncryptedSyncSnapshot> = runCatching {
        repoDir.deleteRecursively()
        repoDir.mkdirs()
        val creds = if (config.token.isNotBlank()) {
            UsernamePasswordCredentialsProvider(config.username.ifBlank { "git" }, config.token)
        } else null
        val branchRef = "refs/heads/${config.branch}"
        val cloneCmd = Git.cloneRepository()
            .setURI(config.remoteUrl)
            .setDirectory(repoDir)
            .setBranchesToClone(listOf(branchRef))
            .setBranch(branchRef)
        creds?.let { cloneCmd.setCredentialsProvider(it) }
        cloneCmd.call().close()
        readSnapshotFromDir(repoDir)
            ?: error("Remote repository does not contain a PassForge manifest.json")
    }

    private fun openOrInitRepo(repoDir: File, config: GitSyncConfig): Git {
        val gitDir = File(repoDir, ".git")
        val git = if (gitDir.exists()) {
            Git.open(repoDir)
        } else {
            repoDir.mkdirs()
            Git.init()
                .setDirectory(repoDir)
                .setInitialBranch(config.branch)
                .call()
        }
        if (config.remoteUrl.isNotBlank()) {
            git.repository.config.apply {
                setString("remote", "origin", "url", config.remoteUrl)
                save()
            }
        }
        return git
    }

    private fun hasOriginRemote(git: Git): Boolean =
        git.repository.config.getString("remote", "origin", "url")?.isNotBlank() == true

    private fun fetchRemoteBranch(
        git: Git,
        branchName: String,
        creds: UsernamePasswordCredentialsProvider?
    ): ObjectId? {
        val branchRef = "refs/heads/$branchName"
        val lsCmd = git.lsRemote().setRemote("origin").setHeads(true)
        creds?.let { lsCmd.setCredentialsProvider(it) }
        val refs = lsCmd.call()
        if (refs.none { it.name == branchRef }) {
            return null
        }
        val fetchCmd = git.fetch()
            .setRemote("origin")
            .setRefSpecs(RefSpec("+$branchRef:refs/remotes/origin/$branchName"))
        creds?.let { fetchCmd.setCredentialsProvider(it) }
        val fetchRes = fetchCmd.call()
        return fetchRes.getAdvertisedRef(branchRef)?.objectId
            ?: git.repository.resolve("refs/remotes/origin/$branchName")
    }

    private fun checkoutOrResetBranch(git: Git, branchName: String, targetId: ObjectId) {
        git.clean().setCleanDirectories(true).setForce(true).call()
        val branchExists = git.repository.findRef("refs/heads/$branchName") != null
        if (branchExists) {
            if (git.repository.branch != branchName) {
                git.checkout().setName(branchName).setForced(true).call()
            }
            git.reset()
                .setMode(ResetCommand.ResetType.HARD)
                .setRef(targetId.name)
                .call()
        } else {
            git.checkout()
                .setCreateBranch(true)
                .setName(branchName)
                .setStartPoint(targetId.name)
                .setForced(true)
                .call()
        }
    }

    private fun ensureOnBranch(git: Git, branchName: String) {
        if (git.repository.branch != branchName) {
            val branchExists = git.repository.findRef("refs/heads/$branchName") != null
            git.checkout()
                .setCreateBranch(!branchExists)
                .setName(branchName)
                .call()
        }
    }

    fun readSnapshotFromDir(dir: File): EncryptedSyncSnapshot? {
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.exists()) return null
        val manifest = syncJson.decodeFromString(VaultManifest.serializer(), manifestFile.readText())

        val vaults = File(dir, "vaults").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedVaultEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val folders = File(dir, "folders").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedFolderEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val items = File(dir, "items").listFiles { f -> f.extension == "json" }
            ?.map { syncJson.decodeFromString(EncryptedItemEnvelope.serializer(), it.readText()) }
            .orEmpty()

        val historyFile = File(dir, "history/passwords.enc.json")
        val history = if (historyFile.exists()) {
            syncJson.decodeFromString(EncryptedPasswordHistoryEnvelope.serializer(), historyFile.readText())
        } else null

        val attachmentsDir = File(dir, "attachments")
        val chunks = mutableMapOf<String, List<ByteArray>>()
        attachmentsDir.listFiles { f -> f.isDirectory }?.forEach { attDir ->
            val partFiles = attDir.listFiles { f -> f.extension == "enc" }
                ?.sortedBy { it.nameWithoutExtension.toIntOrNull() ?: 0 }
                .orEmpty()
            if (partFiles.isNotEmpty()) {
                chunks[attDir.name] = partFiles.map { it.readBytes() }
            }
        }

        return EncryptedSyncSnapshot(
            manifest = manifest,
            vaults = vaults,
            folders = folders,
            items = items,
            passwordHistory = history,
            attachmentChunks = chunks
        )
    }

    fun writeSnapshotToDir(dir: File, snapshot: EncryptedSyncSnapshot): Int {
        var count = 0
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            syncJson.encodeToString(VaultManifest.serializer(), snapshot.manifest)
        )
        count++

        val vaultsDir = File(dir, "vaults").apply { mkdirs() }
        val expectedVaultFiles = snapshot.vaults.map { "${it.id}.enc.json" }.toSet()
        vaultsDir.listFiles { f -> f.name.endsWith(".enc.json") && f.name !in expectedVaultFiles }?.forEach { it.delete() }
        snapshot.vaults.forEach { v ->
            File(vaultsDir, "${v.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedVaultEnvelope.serializer(), v)
            )
            count++
        }

        val foldersDir = File(dir, "folders").apply { mkdirs() }
        val expectedFolderFiles = snapshot.folders.map { "${it.id}.enc.json" }.toSet()
        foldersDir.listFiles { f -> f.name.endsWith(".enc.json") && f.name !in expectedFolderFiles }?.forEach { it.delete() }
        snapshot.folders.forEach { f ->
            File(foldersDir, "${f.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedFolderEnvelope.serializer(), f)
            )
            count++
        }

        val itemsDir = File(dir, "items").apply { mkdirs() }
        val expectedItemFiles = snapshot.items.map { "${it.id}.enc.json" }.toSet()
        itemsDir.listFiles { f -> f.name.endsWith(".enc.json") && f.name !in expectedItemFiles }?.forEach { it.delete() }
        snapshot.items.forEach { item ->
            File(itemsDir, "${item.id}.enc.json").writeText(
                syncJson.encodeToString(EncryptedItemEnvelope.serializer(), item)
            )
            count++
        }

        val historyFile = File(dir, "history/passwords.enc.json")
        if (snapshot.passwordHistory != null) {
            historyFile.parentFile?.mkdirs()
            historyFile.writeText(
                syncJson.encodeToString(EncryptedPasswordHistoryEnvelope.serializer(), snapshot.passwordHistory)
            )
            count++
        } else if (historyFile.exists()) {
            historyFile.delete()
        }

        val attRoot = File(dir, "attachments").apply { mkdirs() }
        attRoot.listFiles { f -> f.isDirectory && f.name !in snapshot.attachmentChunks }?.forEach { it.deleteRecursively() }
        snapshot.attachmentChunks.forEach { (attachmentId, parts) ->
            val attDir = File(attRoot, attachmentId).apply { mkdirs() }
            parts.forEachIndexed { idx, bytes ->
                File(attDir, "$idx.enc").writeBytes(bytes)
                count++
            }
        }

        return count
    }

    fun mergeSnapshots(
        local: EncryptedSyncSnapshot,
        remote: EncryptedSyncSnapshot?
    ): EncryptedSyncSnapshot {
        if (remote == null) return local

        val mergedVaults = mergeById(local.vaults, remote.vaults, { it.id }, { it.updatedAt })
        val mergedFolders = mergeById(local.folders, remote.folders, { it.id }, { it.updatedAt })
        val mergedItems = mergeById(local.items, remote.items, { it.id }) { item ->
            item.updatedAt
        }
        val mergedHistory = listOfNotNull(local.passwordHistory, remote.passwordHistory)
            .maxByOrNull { it.updatedAt }
        val mergedAttachments = remote.attachmentChunks + local.attachmentChunks
        val mergedManifest = if (local.manifest.updatedAt >= remote.manifest.updatedAt) {
            local.manifest
        } else {
            remote.manifest
        }

        return EncryptedSyncSnapshot(
            manifest = mergedManifest,
            vaults = mergedVaults,
            folders = mergedFolders,
            items = mergedItems,
            passwordHistory = mergedHistory,
            attachmentChunks = mergedAttachments
        )
    }

    fun detectItemConflicts(
        local: EncryptedSyncSnapshot,
        remote: EncryptedSyncSnapshot?,
        lastSyncAt: Long
    ): List<SyncConflictRecord> {
        if (remote == null || lastSyncAt <= 0L) return emptyList()
        val remoteById = remote.items.associateBy { it.id }
        return local.items.mapNotNull { localEnv ->
            val remoteEnv = remoteById[localEnv.id] ?: return@mapNotNull null
            if (!localEnv.deleted && !remoteEnv.deleted &&
                localEnv.updatedAt > lastSyncAt &&
                remoteEnv.updatedAt > lastSyncAt &&
                localEnv.encryptedPayloadBase64 != remoteEnv.encryptedPayloadBase64
            ) {
                SyncConflictRecord(
                    itemId = localEnv.id,
                    localEnvelope = localEnv,
                    remoteEnvelope = remoteEnv
                )
            } else {
                null
            }
        }
    }

    private fun <T> mergeById(
        local: List<T>,
        remote: List<T>,
        idOf: (T) -> String,
        updatedAtOf: (T) -> Long
    ): List<T> {
        val map = linkedMapOf<String, T>()
        remote.forEach { map[idOf(it)] = it }
        local.forEach { item ->
            val id = idOf(item)
            val existing = map[id]
            if (existing == null || updatedAtOf(item) >= updatedAtOf(existing)) {
                map[id] = item
            }
        }
        return map.values.toList()
    }
}
