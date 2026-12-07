package com.passforge.core.transfer

import com.passforge.core.crypto.AesGcmCipher
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.EncryptionTag
import com.passforge.core.crypto.KdfConfigDto
import com.passforge.core.crypto.KdfParams
import com.passforge.core.crypto.KeyDerivation
import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.domain.Folder
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class PlainBackupBundle(
    val exportedAt: Long,
    val vaults: List<Vault>,
    val folders: List<Folder>,
    val items: List<VaultItem>
)

@Serializable
data class EncryptedBackupFile(
    val format: String = "passforge-backup-v1",
    val kdf: KdfConfigDto,
    val ciphertextBase64: String
)

object ImportExportEngine {

    fun exportEncrypted(
        bundle: PlainBackupBundle,
        backupPassword: CharArray
    ): String {
        val params = KdfParams.createDefault()
        val key = KeyDerivation.deriveMasterKey(backupPassword, params)
        return try {
            val json = PassForgeJson.encodeToString(PlainBackupBundle.serializer(), bundle)
            val encrypted = AesGcmCipher.encrypt(key, json.encodeToByteArray(), EncryptionTag.VaultContent)
            val file = EncryptedBackupFile(
                kdf = KdfConfigDto.from(params),
                ciphertextBase64 = Base64Codec.encode(encrypted)
            )
            PassForgeJson.encodeToString(EncryptedBackupFile.serializer(), file)
        } finally {
            key.clear()
        }
    }

    fun importEncrypted(
        fileContent: String,
        backupPassword: CharArray
    ): Result<PlainBackupBundle> = runCatching {
        val file = PassForgeJson.decodeFromString(EncryptedBackupFile.serializer(), fileContent)
        val key = KeyDerivation.deriveMasterKey(backupPassword, file.kdf.toParams())
        try {
            val decrypted = AesGcmCipher.decrypt(
                key,
                Base64Codec.decode(file.ciphertextBase64),
                EncryptionTag.VaultContent
            )
            PassForgeJson.decodeFromString(PlainBackupBundle.serializer(), decrypted.decodeToString())
        } finally {
            key.clear()
        }
    }

    /**
     * Imports standard password manager CSV rows:
     * name,url,username,password,note,totp (header optional/flexible).
     */
    fun importCsv(csvText: String, targetVaultId: String, nowMillis: Long = System.currentTimeMillis()): List<VaultItem> {
        val rows = parseCsvRows(csvText)
        if (rows.isEmpty()) return emptyList()

        val firstLower = rows.first().map { it.trim().lowercase() }
        val hasHeader = firstLower.any { it in setOf("name", "title", "url", "username", "password") }
        val header = if (hasHeader) firstLower else listOf("name", "url", "username", "password", "note", "totp")
        val dataRows = if (hasHeader) rows.drop(1) else rows

        val idxName = header.indexOfFirst { it in setOf("name", "title") }.takeIf { it >= 0 } ?: 0
        val idxUrl = header.indexOfFirst { it in setOf("url", "website", "websites") }.takeIf { it >= 0 } ?: 1
        val idxUser = header.indexOfFirst { it in setOf("username", "user", "login_username") }.takeIf { it >= 0 } ?: 2
        val idxPass = header.indexOfFirst { it in setOf("password", "login_password") }.takeIf { it >= 0 } ?: 3
        val idxNote = header.indexOfFirst { it in setOf("note", "notes", "extra") }.takeIf { it >= 0 } ?: 4
        val idxTotp = header.indexOfFirst { it in setOf("totp", "otp", "login_totp") }.takeIf { it >= 0 } ?: 5

        return dataRows.mapNotNull { cols ->
            if (cols.all { it.isBlank() }) return@mapNotNull null
            val title = cols.getOrNull(idxName)?.trim().orEmpty().ifEmpty {
                cols.getOrNull(idxUrl)?.trim().orEmpty().ifEmpty { "Imported Login" }
            }
            val url = cols.getOrNull(idxUrl)?.trim().orEmpty()
            val user = cols.getOrNull(idxUser)?.trim().orEmpty()
            val pass = cols.getOrNull(idxPass).orEmpty()
            val note = cols.getOrNull(idxNote).orEmpty()
            val totp = cols.getOrNull(idxTotp)?.trim().orEmpty()
            val isEmail = user.contains("@")

            VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = targetVaultId,
                title = title,
                note = note,
                content = ItemContent.Login(
                    email = if (isEmail) user else "",
                    username = if (!isEmail) user else "",
                    password = pass,
                    websites = if (url.isNotBlank()) listOf(url) else emptyList(),
                    totpUri = totp
                ),
                createdAt = nowMillis,
                updatedAt = nowMillis
            )
        }
    }

    fun exportCsv(items: List<VaultItem>): String = buildString {
        appendLine("name,url,username,password,note,totp")
        items.filter { !it.isTrashed && it.content is ItemContent.Login }.forEach { item ->
            val login = item.content as ItemContent.Login
            val user = login.email.ifBlank { login.username }
            val url = login.websites.firstOrNull().orEmpty()
            appendLine(
                listOf(item.title, url, user, login.password, item.note, login.totpUri)
                    .joinToString(",") { csvEscape(it) }
            )
        }
    }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"$escaped\""
        } else {
            escaped
        }
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(cell.toString())
                    cell.setLength(0)
                }
                ch == '\n' -> {
                    currentRow.add(cell.toString())
                    rows.add(currentRow.toList())
                    currentRow.clear()
                    cell.setLength(0)
                }
                ch == '\r' -> Unit
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString())
            rows.add(currentRow.toList())
        }
        return rows
    }
}
