package com.passforge.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.passforge.core.crypto.EncryptedFolderEnvelope
import com.passforge.core.crypto.EncryptedItemEnvelope
import com.passforge.core.crypto.EncryptedPasswordHistoryEnvelope
import com.passforge.core.crypto.EncryptedVaultEnvelope
import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.crypto.VaultManifest
import java.io.File

/**
 * Local SQLite database storing AES-256-GCM encrypted envelopes and wrapped keys.
 * Plaintext secrets are never persisted to disk.
 */
class EncryptedVaultDatabase(private val context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE manifest (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE vaults (
                id TEXT PRIMARY KEY,
                wrapped_key TEXT NOT NULL,
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE folders (
                id TEXT PRIMARY KEY,
                vault_id TEXT NOT NULL,
                wrapped_key TEXT NOT NULL,
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE items (
                id TEXT PRIMARY KEY,
                vault_id TEXT NOT NULL,
                folder_id TEXT,
                wrapped_key TEXT NOT NULL,
                payload TEXT NOT NULL,
                revision INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE password_history (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Initial v1 schema
    }

    fun getManifest(): VaultManifest? {
        readableDatabase.rawQuery("SELECT json FROM manifest WHERE id = 1", null).use { c ->
            if (c.moveToFirst()) {
                return PassForgeJson.decodeFromString(VaultManifest.serializer(), c.getString(0))
            }
        }
        return null
    }

    fun saveManifest(manifest: VaultManifest) {
        val cv = ContentValues().apply {
            put("id", 1)
            put("json", PassForgeJson.encodeToString(VaultManifest.serializer(), manifest))
        }
        writableDatabase.insertWithOnConflict("manifest", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllVaults(): List<EncryptedVaultEnvelope> {
        val list = mutableListOf<EncryptedVaultEnvelope>()
        readableDatabase.rawQuery("SELECT id, wrapped_key, payload, updated_at, deleted FROM vaults", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    EncryptedVaultEnvelope(
                        id = c.getString(0),
                        wrappedVaultKeyBase64 = c.getString(1),
                        encryptedPayloadBase64 = c.getString(2),
                        updatedAt = c.getLong(3),
                        deleted = c.getInt(4) != 0
                    )
                )
            }
        }
        return list
    }

    fun upsertVault(env: EncryptedVaultEnvelope) {
        val cv = ContentValues().apply {
            put("id", env.id)
            put("wrapped_key", env.wrappedVaultKeyBase64)
            put("payload", env.encryptedPayloadBase64)
            put("updated_at", env.updatedAt)
            put("deleted", if (env.deleted) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("vaults", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllFolders(): List<EncryptedFolderEnvelope> {
        val list = mutableListOf<EncryptedFolderEnvelope>()
        readableDatabase.rawQuery(
            "SELECT id, vault_id, wrapped_key, payload, updated_at, deleted FROM folders",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    EncryptedFolderEnvelope(
                        id = c.getString(0),
                        vaultId = c.getString(1),
                        wrappedFolderKeyBase64 = c.getString(2),
                        encryptedPayloadBase64 = c.getString(3),
                        updatedAt = c.getLong(4),
                        deleted = c.getInt(5) != 0
                    )
                )
            }
        }
        return list
    }

    fun upsertFolder(env: EncryptedFolderEnvelope) {
        val cv = ContentValues().apply {
            put("id", env.id)
            put("vault_id", env.vaultId)
            put("wrapped_key", env.wrappedFolderKeyBase64)
            put("payload", env.encryptedPayloadBase64)
            put("updated_at", env.updatedAt)
            put("deleted", if (env.deleted) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("folders", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllItems(): List<EncryptedItemEnvelope> {
        val list = mutableListOf<EncryptedItemEnvelope>()
        readableDatabase.rawQuery(
            "SELECT id, vault_id, folder_id, wrapped_key, payload, revision, updated_at, deleted FROM items",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    EncryptedItemEnvelope(
                        id = c.getString(0),
                        vaultId = c.getString(1),
                        folderId = c.getString(2),
                        wrappedItemKeyBase64 = c.getString(3),
                        encryptedPayloadBase64 = c.getString(4),
                        revision = c.getLong(5),
                        updatedAt = c.getLong(6),
                        deleted = c.getInt(7) != 0
                    )
                )
            }
        }
        return list
    }

    fun upsertItem(env: EncryptedItemEnvelope) {
        val cv = ContentValues().apply {
            put("id", env.id)
            put("vault_id", env.vaultId)
            put("folder_id", env.folderId)
            put("wrapped_key", env.wrappedItemKeyBase64)
            put("payload", env.encryptedPayloadBase64)
            put("revision", env.revision)
            put("updated_at", env.updatedAt)
            put("deleted", if (env.deleted) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getPasswordHistory(): EncryptedPasswordHistoryEnvelope? {
        readableDatabase.rawQuery("SELECT payload, updated_at FROM password_history WHERE id = 1", null).use { c ->
            if (c.moveToFirst()) {
                return EncryptedPasswordHistoryEnvelope(
                    encryptedPayloadBase64 = c.getString(0),
                    updatedAt = c.getLong(1)
                )
            }
        }
        return null
    }

    fun savePasswordHistory(env: EncryptedPasswordHistoryEnvelope) {
        val cv = ContentValues().apply {
            put("id", 1)
            put("payload", env.encryptedPayloadBase64)
            put("updated_at", env.updatedAt)
        }
        writableDatabase.insertWithOnConflict("password_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun attachmentsRootDir(): File = File(context.filesDir, "attachments").apply { mkdirs() }

    fun saveAttachmentChunks(attachmentId: String, chunks: List<ByteArray>) {
        val dir = File(attachmentsRootDir(), attachmentId).apply { mkdirs() }
        chunks.forEachIndexed { idx, bytes ->
            File(dir, "$idx.enc").writeBytes(bytes)
        }
    }

    fun loadAttachmentChunks(attachmentId: String): List<ByteArray> {
        val dir = File(attachmentsRootDir(), attachmentId)
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.extension == "enc" }
            ?.sortedBy { it.nameWithoutExtension.toIntOrNull() ?: 0 }
            ?.map { it.readBytes() }
            .orEmpty()
    }

    fun loadAllAttachmentChunks(): Map<String, List<ByteArray>> {
        val out = mutableMapOf<String, List<ByteArray>>()
        attachmentsRootDir().listFiles { f -> f.isDirectory }?.forEach { dir ->
            val chunks = loadAttachmentChunks(dir.name)
            if (chunks.isNotEmpty()) out[dir.name] = chunks
        }
        return out
    }

    fun gitRepoDir(): File = File(context.filesDir, "git_vault_sync").apply { mkdirs() }

    fun runInTransaction(block: () -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun wipeAll() {
        writableDatabase.apply {
            beginTransaction()
            try {
                delete("items", null, null)
                delete("folders", null, null)
                delete("vaults", null, null)
                delete("password_history", null, null)
                delete("manifest", null, null)
                setTransactionSuccessful()
            } finally {
                endTransaction()
            }
        }
        attachmentsRootDir().deleteRecursively()
        gitRepoDir().deleteRecursively()
    }

    companion object {
        private const val DB_NAME = "passforge_encrypted.db"
        private const val DB_VERSION = 1
    }
}
