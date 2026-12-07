package com.passforge.core.crypto

import com.passforge.core.domain.AttachmentMeta
import com.passforge.core.domain.Folder
import com.passforge.core.domain.PasswordHistoryEntry
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

val PassForgeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

@Serializable
data class KdfConfigDto(
    val algorithm: String,
    val saltBase64: String,
    val iterations: Int,
    val memoryKb: Int,
    val parallelism: Int
) {
    fun toParams() = KdfParams(algorithm, saltBase64, iterations, memoryKb, parallelism)

    companion object {
        fun from(params: KdfParams) = KdfConfigDto(
            algorithm = params.algorithm,
            saltBase64 = params.saltBase64,
            iterations = params.iterations,
            memoryKb = params.memoryKb,
            parallelism = params.parallelism
        )
    }
}

@Serializable
data class VaultManifest(
    val formatVersion: Int = 1,
    val kdf: KdfConfigDto,
    val keyVerifier: String,
    val encryptedRootKeyBase64: String,
    val extraPasswordVerifier: String? = null,
    val updatedAt: Long
)

@Serializable
data class EncryptedVaultEnvelope(
    val id: String,
    val wrappedVaultKeyBase64: String,
    val encryptedPayloadBase64: String,
    val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
data class EncryptedFolderEnvelope(
    val id: String,
    val vaultId: String,
    val wrappedFolderKeyBase64: String,
    val encryptedPayloadBase64: String,
    val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
data class EncryptedItemEnvelope(
    val id: String,
    val vaultId: String,
    val folderId: String? = null,
    val wrappedItemKeyBase64: String,
    val encryptedPayloadBase64: String,
    val revision: Long,
    val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
data class EncryptedPasswordHistoryEnvelope(
    val encryptedPayloadBase64: String,
    val updatedAt: Long
)

/**
 * Implements Proton Pass's multi-tier key hierarchy:
 * MasterPassword -> (Argon2id) -> MasterKey -> wraps RootKey
 * RootKey -> wraps VaultKey -> wraps FolderKey / ItemKey
 * ItemKey -> encrypts serialized VaultItem payload
 * FileKey (wrapped by ItemKey) -> encrypts chunked attachment bytes with FileDataV2 AAD.
 */
object VaultCrypto {

    const val ATTACHMENT_CHUNK_BYTES = 1024 * 1024 // 1 MiB

    fun initializeVaultSystem(
        masterPassword: CharArray,
        kdfParams: KdfParams = KdfParams.createDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<VaultManifest, EncryptionKey> {
        val masterKey = KeyDerivation.deriveMasterKey(masterPassword, kdfParams)
        return try {
            val rootKey = EncryptionKey.generate()
            val wrappedRootKey = AesGcmCipher.encrypt(masterKey, rootKey.bytes(), EncryptionTag.RootKey)
            val manifest = VaultManifest(
                formatVersion = 1,
                kdf = KdfConfigDto.from(kdfParams),
                keyVerifier = KeyDerivation.computeKeyVerifier(masterKey),
                encryptedRootKeyBase64 = Base64Codec.encode(wrappedRootKey),
                updatedAt = nowMillis
            )
            manifest to rootKey
        } finally {
            masterKey.clear()
        }
    }

    fun unlockRootKey(masterPassword: CharArray, manifest: VaultManifest): EncryptionKey {
        val masterKey = KeyDerivation.deriveMasterKey(masterPassword, manifest.kdf.toParams())
        return try {
            val verifier = KeyDerivation.computeKeyVerifier(masterKey)
            if (!MessageDigest.isEqual(verifier.encodeToByteArray(), manifest.keyVerifier.encodeToByteArray())) {
                throw BadAuthTagException("Master password verification failed")
            }
            val rawRoot = AesGcmCipher.decrypt(
                masterKey,
                Base64Codec.decode(manifest.encryptedRootKeyBase64),
                EncryptionTag.RootKey
            )
            EncryptionKey(rawRoot)
        } finally {
            masterKey.clear()
        }
    }

    fun changeMasterPassword(
        newPassword: CharArray,
        rootKey: EncryptionKey,
        oldManifest: VaultManifest,
        nowMillis: Long = System.currentTimeMillis()
    ): VaultManifest {
        val newParams = KdfParams.createDefault()
        val newMasterKey = KeyDerivation.deriveMasterKey(newPassword, newParams)
        return try {
            val wrappedRootKey = AesGcmCipher.encrypt(newMasterKey, rootKey.bytes(), EncryptionTag.RootKey)
            oldManifest.copy(
                kdf = KdfConfigDto.from(newParams),
                keyVerifier = KeyDerivation.computeKeyVerifier(newMasterKey),
                encryptedRootKeyBase64 = Base64Codec.encode(wrappedRootKey),
                updatedAt = nowMillis
            )
        } finally {
            newMasterKey.clear()
        }
    }

    fun encryptVault(
        rootKey: EncryptionKey,
        vault: Vault,
        existingVaultKey: EncryptionKey? = null
    ): Pair<EncryptedVaultEnvelope, EncryptionKey> {
        val vaultKey = existingVaultKey ?: EncryptionKey.generate()
        val wrappedKey = AesGcmCipher.encrypt(rootKey, vaultKey.bytes(), EncryptionTag.VaultKey)
        val jsonBytes = PassForgeJson.encodeToString(Vault.serializer(), vault).encodeToByteArray()
        val encryptedPayload = AesGcmCipher.encrypt(vaultKey, jsonBytes, EncryptionTag.VaultContent)
        val envelope = EncryptedVaultEnvelope(
            id = vault.id,
            wrappedVaultKeyBase64 = Base64Codec.encode(wrappedKey),
            encryptedPayloadBase64 = Base64Codec.encode(encryptedPayload),
            updatedAt = vault.updatedAt
        )
        return envelope to vaultKey
    }

    fun decryptVault(rootKey: EncryptionKey, envelope: EncryptedVaultEnvelope): Pair<Vault, EncryptionKey> {
        val rawKey = AesGcmCipher.decrypt(
            rootKey,
            Base64Codec.decode(envelope.wrappedVaultKeyBase64),
            EncryptionTag.VaultKey
        )
        val vaultKey = EncryptionKey(rawKey)
        val payloadBytes = AesGcmCipher.decrypt(
            vaultKey,
            Base64Codec.decode(envelope.encryptedPayloadBase64),
            EncryptionTag.VaultContent
        )
        val vault = PassForgeJson.decodeFromString(Vault.serializer(), payloadBytes.decodeToString())
        return vault to vaultKey
    }

    fun encryptFolder(
        vaultKey: EncryptionKey,
        folder: Folder,
        existingFolderKey: EncryptionKey? = null
    ): Pair<EncryptedFolderEnvelope, EncryptionKey> {
        val folderKey = existingFolderKey ?: EncryptionKey.generate()
        val wrappedKey = AesGcmCipher.encrypt(vaultKey, folderKey.bytes(), EncryptionTag.FolderKey)
        val jsonBytes = PassForgeJson.encodeToString(Folder.serializer(), folder).encodeToByteArray()
        val encryptedPayload = AesGcmCipher.encrypt(folderKey, jsonBytes, EncryptionTag.FolderContent)
        val envelope = EncryptedFolderEnvelope(
            id = folder.id,
            vaultId = folder.vaultId,
            wrappedFolderKeyBase64 = Base64Codec.encode(wrappedKey),
            encryptedPayloadBase64 = Base64Codec.encode(encryptedPayload),
            updatedAt = folder.updatedAt
        )
        return envelope to folderKey
    }

    fun decryptFolder(vaultKey: EncryptionKey, envelope: EncryptedFolderEnvelope): Pair<Folder, EncryptionKey> {
        val rawKey = AesGcmCipher.decrypt(
            vaultKey,
            Base64Codec.decode(envelope.wrappedFolderKeyBase64),
            EncryptionTag.FolderKey
        )
        val folderKey = EncryptionKey(rawKey)
        val payloadBytes = AesGcmCipher.decrypt(
            folderKey,
            Base64Codec.decode(envelope.encryptedPayloadBase64),
            EncryptionTag.FolderContent
        )
        val folder = PassForgeJson.decodeFromString(Folder.serializer(), payloadBytes.decodeToString())
        return folder to folderKey
    }

    fun encryptItem(
        parentKey: EncryptionKey,
        item: VaultItem,
        existingItemKey: EncryptionKey? = null
    ): Pair<EncryptedItemEnvelope, EncryptionKey> {
        val itemKey = existingItemKey ?: EncryptionKey.generate()
        val wrappedKey = AesGcmCipher.encrypt(parentKey, itemKey.bytes(), EncryptionTag.ItemKey)
        val jsonBytes = PassForgeJson.encodeToString(VaultItem.serializer(), item).encodeToByteArray()
        val encryptedPayload = AesGcmCipher.encrypt(itemKey, jsonBytes, EncryptionTag.ItemContent)
        val envelope = EncryptedItemEnvelope(
            id = item.id,
            vaultId = item.vaultId,
            folderId = item.folderId,
            wrappedItemKeyBase64 = Base64Codec.encode(wrappedKey),
            encryptedPayloadBase64 = Base64Codec.encode(encryptedPayload),
            revision = item.revision,
            updatedAt = item.updatedAt
        )
        return envelope to itemKey
    }

    fun decryptItem(parentKey: EncryptionKey, envelope: EncryptedItemEnvelope): Pair<VaultItem, EncryptionKey> {
        val rawKey = AesGcmCipher.decrypt(
            parentKey,
            Base64Codec.decode(envelope.wrappedItemKeyBase64),
            EncryptionTag.ItemKey
        )
        val itemKey = EncryptionKey(rawKey)
        val payloadBytes = AesGcmCipher.decrypt(
            itemKey,
            Base64Codec.decode(envelope.encryptedPayloadBase64),
            EncryptionTag.ItemContent
        )
        val item = PassForgeJson.decodeFromString(VaultItem.serializer(), payloadBytes.decodeToString())
        return item to itemKey
    }

    fun encryptAttachmentBytes(
        itemKey: EncryptionKey,
        fileName: String,
        mimeType: String,
        inputBytes: ByteArray,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<AttachmentMeta, List<ByteArray>> {
        val fileKey = EncryptionKey.generate()
        return try {
            val wrappedFileKey = AesGcmCipher.encrypt(itemKey, fileKey.bytes(), EncryptionTag.FileKey)
            val chunks = if (inputBytes.isEmpty()) {
                listOf(ByteArray(0))
            } else {
                inputBytes.toList().chunked(ATTACHMENT_CHUNK_BYTES).map { it.toByteArray() }
            }
            val encryptedChunks = chunks.mapIndexed { index, chunk ->
                AesGcmCipher.encrypt(fileKey, chunk, EncryptionTag.FileDataV2(index, chunks.size))
            }
            val meta = AttachmentMeta(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = inputBytes.size.toLong(),
                chunkCount = encryptedChunks.size,
                encryptedFileKeyBase64 = Base64Codec.encode(wrappedFileKey),
                createdAt = nowMillis
            )
            meta to encryptedChunks
        } finally {
            fileKey.clear()
        }
    }

    fun decryptAttachmentBytes(
        itemKey: EncryptionKey,
        meta: AttachmentMeta,
        encryptedChunks: List<ByteArray>
    ): ByteArray {
        val rawFileKey = AesGcmCipher.decrypt(
            itemKey,
            Base64Codec.decode(meta.encryptedFileKeyBase64),
            EncryptionTag.FileKey
        )
        val fileKey = EncryptionKey(rawFileKey)
        return try {
            val decryptedParts = encryptedChunks.mapIndexed { index, chunk ->
                AesGcmCipher.decrypt(fileKey, chunk, EncryptionTag.FileDataV2(index, encryptedChunks.size))
            }
            val totalSize = decryptedParts.sumOf { it.size }
            ByteArray(totalSize).also { out ->
                var offset = 0
                decryptedParts.forEach { part ->
                    System.arraycopy(part, 0, out, offset, part.size)
                    offset += part.size
                }
            }
        } finally {
            fileKey.clear()
        }
    }

    fun encryptPasswordHistory(
        rootKey: EncryptionKey,
        entries: List<PasswordHistoryEntry>,
        nowMillis: Long = System.currentTimeMillis()
    ): EncryptedPasswordHistoryEnvelope {
        val json = PassForgeJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(PasswordHistoryEntry.serializer()),
            entries
        )
        return EncryptedPasswordHistoryEnvelope(
            encryptedPayloadBase64 = AesGcmCipher.encryptString(rootKey, json, EncryptionTag.PasswordHistory),
            updatedAt = nowMillis
        )
    }

    fun decryptPasswordHistory(
        rootKey: EncryptionKey,
        envelope: EncryptedPasswordHistoryEnvelope
    ): List<PasswordHistoryEntry> {
        val json = AesGcmCipher.decryptString(rootKey, envelope.encryptedPayloadBase64, EncryptionTag.PasswordHistory)
        return PassForgeJson.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(PasswordHistoryEntry.serializer()),
            json
        )
    }
}
