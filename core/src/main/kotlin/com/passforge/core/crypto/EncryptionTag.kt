package com.passforge.core.crypto

/**
 * Domain-separated Additional Authenticated Data (AAD) tags for AES-256-GCM.
 * Mirrors Proton Pass's context-binding tags so ciphertext from one domain
 * (e.g. a vault key) cannot be replayed or substituted in another (e.g. an item key).
 */
sealed class EncryptionTag(val bytes: ByteArray, val label: String) {
    data object RootKey : EncryptionTag("rootkey.passforge".encodeToByteArray(), "RootKey")
    data object VaultKey : EncryptionTag("vaultkey.passforge".encodeToByteArray(), "VaultKey")
    data object VaultContent : EncryptionTag("vaultcontent".encodeToByteArray(), "VaultContent")
    data object FolderKey : EncryptionTag("key.folder.pass.proton".encodeToByteArray(), "FolderKey")
    data object FolderContent : EncryptionTag("content.folder.pass.proton".encodeToByteArray(), "FolderContent")
    data object ItemKey : EncryptionTag("itemkey".encodeToByteArray(), "ItemKey")
    data object ItemContent : EncryptionTag("itemcontent".encodeToByteArray(), "ItemContent")
    data object FileKey : EncryptionTag("filekey".encodeToByteArray(), "FileKey")
    data object FileMetadata : EncryptionTag("v2;filemetadata.item.pass.proton".encodeToByteArray(), "FileMetadata")
    data object PasswordHistory : EncryptionTag("passwordhistory.passforge".encodeToByteArray(), "PasswordHistory")

    class FileDataV2(chunkIndex: Int, numChunks: Int) : EncryptionTag(
        "v2;$chunkIndex;$numChunks;filedata.item.pass.proton".encodeToByteArray(),
        "FileDataV2"
    )
}
