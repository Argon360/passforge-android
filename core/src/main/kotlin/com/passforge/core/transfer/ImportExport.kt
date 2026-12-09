package com.passforge.core.transfer

import com.passforge.core.crypto.AesGcmCipher
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.EncryptionTag
import com.passforge.core.crypto.KdfConfigDto
import com.passforge.core.crypto.KdfParams
import com.passforge.core.crypto.KeyDerivation
import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.domain.AddressDetails
import com.passforge.core.domain.ContactDetails
import com.passforge.core.domain.CreditCardBrand
import com.passforge.core.domain.CustomField
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.Folder
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.PersonalDetails
import com.passforge.core.domain.SshKeyType
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import com.passforge.core.domain.WifiSecurityType
import com.passforge.core.domain.WorkDetails
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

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

enum class ImportFormat(val displayName: String, val requiresPassword: Boolean = false) {
    PassForgeEncrypted("PassForge Encrypted Backup", requiresPassword = true),
    PassForgeJson("PassForge JSON Backup"),
    ProtonPassJson("Proton Pass Export (JSON/ZIP)"),
    BitwardenJson("Bitwarden JSON"),
    OnePassword1Pux("1Password Export (.1pux/.1pif)"),
    KeePassXml("KeePass XML"),
    GenericCsv("CSV (Chrome/Firefox/Bitwarden/1Password/LastPass/Apple/KeePass/Dashlane)")
}

enum class ExportFormat(
    val extensionLabel: String,
    val mimeType: String,
    val defaultFileName: String
) {
    PassForgeEncrypted("Encrypted (.passforge.enc.json)", "application/json", "passforge-backup.passforge.enc.json"),
    PassForgeJson("JSON (.json)", "application/json", "passforge-export.json"),
    Csv("CSV (.csv)", "text/csv", "passforge-export.csv")
}

data class ImportResult(
    val format: ImportFormat,
    val bundle: PlainBackupBundle
)

object ImportExportEngine {

    private const val MAX_ZIP_UNCOMPRESSED_BYTES = 32 * 1024 * 1024
    private const val MAX_TEXT_BYTES = 25 * 1024 * 1024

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

    fun exportJson(bundle: PlainBackupBundle): String =
        PassForgeJson.encodeToString(PlainBackupBundle.serializer(), bundle)

    fun importEncrypted(
        fileContent: String,
        backupPassword: CharArray
    ): Result<PlainBackupBundle> = runCatching {
        val clean = stripBom(fileContent).trim()
        val file = PassForgeJson.decodeFromString(EncryptedBackupFile.serializer(), clean)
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
     * Inspects raw file bytes (handling ZIP containers cleanly) to determine whether
     * a decryption password is needed before running [importAuto].
     */
    fun inspectNeedsPassword(rawBytes: ByteArray, fileName: String? = null): Result<ImportFormat> = runCatching {
        val payload = extractPayload(rawBytes, fileName)
        detectPayloadFormat(payload)
    }

    /**
     * Auto-detects and parses password exports from PassForge, Proton Pass, Bitwarden,
     * 1Password, KeePass XML, Chrome/Edge/Brave/Firefox, Apple Passwords, LastPass,
     * Dashlane, Keeper, and generic CSV/TSV/semicolon files.
     */
    fun importAuto(
        rawBytes: ByteArray,
        targetVaultId: String,
        password: String? = null,
        fileName: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<ImportResult> = runCatching {
        require(rawBytes.isNotEmpty()) { "Selected file is empty" }
        require(rawBytes.size <= MAX_ZIP_UNCOMPRESSED_BYTES) { "File exceeds 32 MiB limit" }

        val payload = extractPayload(rawBytes, fileName)
        val format = detectPayloadFormat(payload)
        val bundle = when (format) {
            ImportFormat.PassForgeEncrypted -> {
                val pw = password?.takeIf { it.isNotEmpty() }
                    ?: error("Backup decryption password is required")
                importEncrypted(payload.text, pw.toCharArray()).getOrThrow()
            }
            ImportFormat.PassForgeJson -> {
                PassForgeJson.decodeFromString(PlainBackupBundle.serializer(), payload.text)
            }
            ImportFormat.ProtonPassJson -> {
                importProtonPassJson(payload.text, targetVaultId, nowMillis)
            }
            ImportFormat.BitwardenJson -> {
                importBitwardenJson(payload.text, targetVaultId, nowMillis)
            }
            ImportFormat.OnePassword1Pux -> {
                importOnePassword(payload.text, targetVaultId, nowMillis)
            }
            ImportFormat.KeePassXml -> {
                importKeePassXml(payload.text, targetVaultId, nowMillis)
            }
            ImportFormat.GenericCsv -> {
                importUniversalCsvBundle(payload.text, targetVaultId, nowMillis)
            }
        }
        ImportResult(format = format, bundle = bundle)
    }

    /**
     * Imports standard or flexible password manager CSV rows into [targetVaultId].
     */
    fun importCsv(csvText: String, targetVaultId: String, nowMillis: Long = System.currentTimeMillis()): List<VaultItem> =
        importUniversalCsvBundle(csvText, targetVaultId, nowMillis).items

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

    private data class ResolvedPayload(val entryName: String?, val text: String)

    private fun extractPayload(rawBytes: ByteArray, fileName: String?): ResolvedPayload {
        if (isKdbxMagic(rawBytes)) {
            error("Binary .kdbx databases cannot be imported directly. Export as KeePass XML (.xml) or CSV from KeePassXC / KeePassDX first.")
        }
        if (isZipArchive(rawBytes, fileName)) {
            val entry = extractSupportedZipEntry(rawBytes)
            return ResolvedPayload(entry.first, stripBom(entry.second))
        }
        require(rawBytes.size <= MAX_TEXT_BYTES) { "Text file exceeds 25 MiB limit" }
        val text = stripBom(rawBytes.decodeToString())
        require(text.isNotBlank()) { "Selected file has no readable content" }
        return ResolvedPayload(fileName, text)
    }

    private fun isKdbxMagic(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0x03.toByte() &&
            bytes[1] == 0xD9.toByte() &&
            bytes[2] == 0xA2.toByte() &&
            bytes[3] == 0x9A.toByte()

    private fun isZipArchive(bytes: ByteArray, fileName: String?): Boolean {
        val pkHeader = bytes.size >= 4 &&
            bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())
        val zipExt = fileName?.lowercase()?.let { it.endsWith(".zip") || it.endsWith(".1pux") } == true
        return pkHeader || zipExt
    }

    private fun extractSupportedZipEntry(zipBytes: ByteArray): Pair<String, String> {
        val candidates = mutableListOf<Pair<String, String>>()
        var totalBytes = 0
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val lower = entry.name.lowercase()
                    if (lower.endsWith("data.json") ||
                        lower.endsWith("export.data") ||
                        lower.endsWith(".json") ||
                        lower.endsWith(".csv") ||
                        lower.endsWith(".xml") ||
                        lower.endsWith(".1pif")
                    ) {
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            require(totalBytes <= MAX_ZIP_UNCOMPRESSED_BYTES) {
                                "Archive uncompressed size exceeds 32 MiB limit"
                            }
                            out.write(buf, 0, n)
                        }
                        candidates.add(entry.name to out.toByteArray().decodeToString())
                    }
                }
                zis.closeEntry()
            }
        }
        val preferred = candidates.firstOrNull { it.first.equals("export.data", ignoreCase = true) }
            ?: candidates.firstOrNull { it.first.endsWith("data.json", ignoreCase = true) }
            ?: candidates.firstOrNull { it.first.endsWith(".json", ignoreCase = true) }
            ?: candidates.firstOrNull { it.first.endsWith(".xml", ignoreCase = true) }
            ?: candidates.firstOrNull { it.first.endsWith(".csv", ignoreCase = true) }
            ?: candidates.firstOrNull()
        return preferred ?: error("No supported .json, .csv, .xml, or 1Password export.data found inside archive")
    }

    private fun detectPayloadFormat(payload: ResolvedPayload): ImportFormat {
        val trimmed = payload.text.trimStart()
        val nameLower = payload.entryName?.lowercase().orEmpty()

        if (trimmed.startsWith("<")) {
            if (trimmed.contains("<KeePassFile", ignoreCase = true) || nameLower.endsWith(".xml")) {
                return ImportFormat.KeePassXml
            }
        }

        if (trimmed.startsWith("{") || trimmed.startsWith("[") || nameLower.endsWith(".1pif") || nameLower.endsWith("export.data")) {
            if (nameLower.endsWith(".1pif") || is1PifLines(trimmed)) {
                return ImportFormat.OnePassword1Pux
            }
            val parsed = runCatching { PassForgeJson.parseToJsonElement(trimmed) }.getOrNull()
            if (parsed is JsonObject) {
                if (parsed["format"]?.jsonPrimitive?.contentOrNull == "passforge-backup-v1" &&
                    parsed.containsKey("ciphertextBase64")
                ) {
                    return ImportFormat.PassForgeEncrypted
                }
                if (parsed["encrypted"]?.jsonPrimitive?.booleanOrNull == true &&
                    (parsed.containsKey("items") || parsed.containsKey("data") || parsed.containsKey("encKeyValidation_DO_NOT_EDIT"))
                ) {
                    error("Password-protected Bitwarden JSON cannot be decrypted directly here. Export unencrypted Bitwarden JSON or CSV instead.")
                }
                if (parsed.containsKey("accounts") && parsed["accounts"] is JsonArray) {
                    return ImportFormat.OnePassword1Pux
                }
                if (parsed["vaults"] is JsonObject) {
                    return ImportFormat.ProtonPassJson
                }
                if (parsed["vaults"] is JsonArray && parsed["items"] is JsonArray && parsed.containsKey("exportedAt")) {
                    return ImportFormat.PassForgeJson
                }
                if (parsed["items"] is JsonArray) {
                    return ImportFormat.BitwardenJson
                }
            }
            if (parsed is JsonArray) {
                return ImportFormat.BitwardenJson
            }
        }

        return ImportFormat.GenericCsv
    }

    private fun is1PifLines(trimmed: String): Boolean {
        val firstLine = trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return firstLine.startsWith("{") && firstLine.contains("\"uuid\"") && trimmed.contains("***")
    }

    // -------------------------------------------------------------------------
    // Proton Pass JSON (data.json inside ZIP export or standalone JSON)
    // -------------------------------------------------------------------------
    private fun importProtonPassJson(text: String, targetVaultId: String, nowMillis: Long): PlainBackupBundle {
        val root = PassForgeJson.parseToJsonElement(text).jsonObject
        val vaultsObj = root["vaults"]?.jsonObject ?: return PlainBackupBundle(nowMillis, emptyList(), emptyList(), emptyList())
        val items = mutableListOf<VaultItem>()

        vaultsObj.entries.forEach { (_, vaultElem) ->
            val vObj = vaultElem.jsonObject
            val itemArr = vObj["items"] as? JsonArray ?: return@forEach
            itemArr.forEach { itemElem ->
                val obj = itemElem.jsonObject
                if (obj["state"]?.jsonPrimitive?.intOrNull == 2) return@forEach // skip trashed unless wanted
                val data = obj["data"]?.jsonObject ?: return@forEach
                val meta = data["metadata"]?.jsonObject
                val title = meta?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Imported Item" }
                val note = meta?.get("note")?.jsonPrimitive?.contentOrNull.orEmpty()
                val type = data["type"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val contentObj = data["content"]?.jsonObject ?: JsonObject(emptyMap())
                val extraFields = parseProtonExtraFields(data["extraFields"] as? JsonArray)

                val itemContent: ItemContent = when (type) {
                    "login" -> {
                        val email = contentObj["itemEmail"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val user = contentObj["itemUsername"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val pw = contentObj["password"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val totp = contentObj["totpUri"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val urls = (contentObj["urls"] as? JsonArray)
                            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                            ?.filter { it.isNotBlank() }
                            .orEmpty()
                        ItemContent.Login(
                            email = email,
                            username = user,
                            password = pw,
                            websites = urls,
                            totpUri = totp,
                            customFields = extraFields
                        )
                    }
                    "alias" -> {
                        val aliasEmail = obj["aliasEmail"]?.jsonPrimitive?.contentOrNull
                            ?: contentObj["aliasEmail"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        ItemContent.Alias(aliasEmail = aliasEmail, note = note, customFields = extraFields)
                    }
                    "creditcard" -> {
                        ItemContent.CreditCard(
                            cardHolder = contentObj["cardholderName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            number = contentObj["number"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            cvv = contentObj["verificationNumber"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            pin = contentObj["pin"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            brand = guessCardBrand(contentObj["number"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                            expirationDate = contentObj["expirationDate"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            customFields = extraFields
                        )
                    }
                    "identity" -> {
                        ItemContent.Identity(
                            personal = PersonalDetails(
                                fullName = contentObj["fullName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                firstName = contentObj["firstName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                middleName = contentObj["middleName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                lastName = contentObj["lastName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                birthdate = contentObj["birthdate"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                gender = contentObj["gender"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                email = contentObj["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                phoneNumber = contentObj["phoneNumber"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            ),
                            address = AddressDetails(
                                organization = contentObj["organization"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                streetAddress = contentObj["streetAddress"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                zipOrPostalCode = contentObj["zipOrPostalCode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                city = contentObj["city"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                stateOrProvince = contentObj["stateOrProvince"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                countryOrRegion = contentObj["countryOrRegion"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            ),
                            contact = ContactDetails(
                                socialSecurityNumber = contentObj["socialSecurityNumber"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                passportNumber = contentObj["passportNumber"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                licenseNumber = contentObj["licenseNumber"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                website = contentObj["website"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            ),
                            work = WorkDetails(
                                company = contentObj["company"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                jobTitle = contentObj["jobTitle"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                workEmail = contentObj["workEmail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                workPhoneNumber = contentObj["workPhoneNumber"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            )
                        )
                    }
                    "wifi" -> {
                        val sec = when (contentObj["security"]?.jsonPrimitive?.intOrNull) {
                            1 -> WifiSecurityType.WPA
                            2 -> WifiSecurityType.WPA2
                            3 -> WifiSecurityType.WPA3
                            4 -> WifiSecurityType.WEP
                            0 -> WifiSecurityType.Open
                            else -> WifiSecurityType.WPA2
                        }
                        ItemContent.WifiNetwork(
                            ssid = contentObj["ssid"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            password = contentObj["password"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            securityType = sec,
                            customFields = extraFields
                        )
                    }
                    "sshkey" -> {
                        ItemContent.SshKey(
                            keyType = SshKeyType.Ed25519,
                            publicKey = contentObj["publicKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            privateKey = contentObj["privateKey"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            customFields = extraFields
                        )
                    }
                    "note" -> ItemContent.Note(text = note, customFields = extraFields)
                    else -> {
                        val sections = contentObj["sections"] as? JsonArray
                        val sectionFields = sections?.flatMap { sec ->
                            parseProtonExtraFields(sec.jsonObject["fields"] as? JsonArray)
                        }.orEmpty()
                        ItemContent.Custom(customFields = extraFields + sectionFields)
                    }
                }

                items.add(
                    VaultItem(
                        id = UUID.randomUUID().toString(),
                        vaultId = targetVaultId,
                        title = title,
                        note = note,
                        content = itemContent,
                        createdAt = nowMillis,
                        updatedAt = nowMillis
                    )
                )
            }
        }
        return PlainBackupBundle(nowMillis, emptyList(), emptyList(), items)
    }

    private fun parseProtonExtraFields(arr: JsonArray?): List<CustomField> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["fieldName"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
            val data = obj["data"]?.jsonObject
            val valStr = data?.get("content")?.jsonPrimitive?.contentOrNull
                ?: data?.get("totpUri")?.jsonPrimitive?.contentOrNull
                ?: ""
            val fieldType = when (typeStr) {
                "hidden" -> CustomFieldType.Hidden
                "totp" -> CustomFieldType.Totp
                else -> CustomFieldType.Text
            }
            CustomField(UUID.randomUUID().toString(), name, fieldType, valStr)
        }
    }

    // -------------------------------------------------------------------------
    // Bitwarden JSON & Flat JSON Login Arrays
    // -------------------------------------------------------------------------
    private fun importBitwardenJson(text: String, targetVaultId: String, nowMillis: Long): PlainBackupBundle {
        val elem = PassForgeJson.parseToJsonElement(text)
        if (elem is JsonArray) {
            val items = elem.mapNotNull { row -> parseFlatJsonLogin(row as? JsonObject, targetVaultId, nowMillis) }
            return PlainBackupBundle(nowMillis, emptyList(), emptyList(), items)
        }

        val root = elem.jsonObject
        val folders = mutableListOf<Folder>()
        val folderIdMap = mutableMapOf<String, String>()
        (root["folders"] as? JsonArray)?.forEach { fElem ->
            val fObj = fElem.jsonObject
            val oldId = fObj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val name = fObj["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { null } ?: return@forEach
            val newId = UUID.randomUUID().toString()
            folderIdMap[oldId] = newId
            folders.add(Folder(newId, targetVaultId, null, name, nowMillis, nowMillis))
        }

        val items = mutableListOf<VaultItem>()
        (root["items"] as? JsonArray)?.forEach { itemElem ->
            val obj = itemElem.jsonObject
            val title = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Imported Item" }
            val note = obj["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val bwFolderId = obj["folderId"]?.jsonPrimitive?.contentOrNull
            val mappedFolderId = bwFolderId?.let { folderIdMap[it] }
            val favorite = obj["favorite"]?.jsonPrimitive?.booleanOrNull == true
            val fields = parseBitwardenFields(obj["fields"] as? JsonArray)

            val content: ItemContent = when (obj["type"]?.jsonPrimitive?.intOrNull ?: 1) {
                2 -> ItemContent.Note(text = note, customFields = fields)
                3 -> {
                    val card = obj["card"]?.jsonObject ?: JsonObject(emptyMap())
                    val expMonth = card["expMonth"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val expYear = card["expYear"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val exp = if (expMonth.isNotBlank() && expYear.isNotBlank()) "${expMonth.padStart(2, '0')}/$expYear" else ""
                    val num = card["number"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    ItemContent.CreditCard(
                        cardHolder = card["cardholderName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        number = num,
                        cvv = card["code"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        brand = parseCardBrandName(card["brand"]?.jsonPrimitive?.contentOrNull, num),
                        expirationDate = exp,
                        customFields = fields
                    )
                }
                4 -> {
                    val idObj = obj["identity"]?.jsonObject ?: JsonObject(emptyMap())
                    val first = idObj["firstName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val mid = idObj["middleName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val last = idObj["lastName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val full = listOf(first, mid, last).filter { it.isNotBlank() }.joinToString(" ")
                    ItemContent.Identity(
                        personal = PersonalDetails(
                            fullName = full,
                            firstName = first,
                            middleName = mid,
                            lastName = last,
                            email = idObj["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            phoneNumber = idObj["phone"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        ),
                        address = AddressDetails(
                            streetAddress = listOfNotNull(
                                idObj["address1"]?.jsonPrimitive?.contentOrNull,
                                idObj["address2"]?.jsonPrimitive?.contentOrNull,
                                idObj["address3"]?.jsonPrimitive?.contentOrNull
                            ).filter { it.isNotBlank() }.joinToString(", "),
                            city = idObj["city"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            stateOrProvince = idObj["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            zipOrPostalCode = idObj["postalCode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            countryOrRegion = idObj["country"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        ),
                        contact = ContactDetails(
                            socialSecurityNumber = idObj["ssn"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            passportNumber = idObj["passportNumber"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            licenseNumber = idObj["licenseNumber"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        ),
                        work = WorkDetails(
                            company = idObj["company"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        )
                    )
                }
                else -> {
                    val login = obj["login"]?.jsonObject ?: JsonObject(emptyMap())
                    val rawUser = login["username"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val pw = login["password"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val totp = login["totp"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val urls = (login["uris"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonObject)?.get("uri")?.jsonPrimitive?.contentOrNull }
                        ?.filter { it.isNotBlank() }
                        .orEmpty()
                    val isEmail = rawUser.contains("@")
                    ItemContent.Login(
                        email = if (isEmail) rawUser else "",
                        username = if (!isEmail) rawUser else "",
                        password = pw,
                        websites = urls,
                        totpUri = totp,
                        customFields = fields
                    )
                }
            }

            items.add(
                VaultItem(
                    id = UUID.randomUUID().toString(),
                    vaultId = targetVaultId,
                    folderId = mappedFolderId,
                    title = title,
                    note = note,
                    content = content,
                    isPinned = favorite,
                    createdAt = nowMillis,
                    updatedAt = nowMillis
                )
            )
        }
        return PlainBackupBundle(nowMillis, emptyList(), folders, items)
    }

    private fun parseFlatJsonLogin(obj: JsonObject?, targetVaultId: String, nowMillis: Long): VaultItem? {
        if (obj == null) return null
        val url = obj["url"]?.jsonPrimitive?.contentOrNull
            ?: obj["website"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val title = obj["title"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull
            ?: url.ifBlank { "Imported Login" }
        val user = obj["username"]?.jsonPrimitive?.contentOrNull
            ?: obj["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val pw = obj["password"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val note = obj["note"]?.jsonPrimitive?.contentOrNull
            ?: obj["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val totp = obj["totp"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return VaultItem(
            id = UUID.randomUUID().toString(),
            vaultId = targetVaultId,
            title = title,
            note = note,
            content = ItemContent.Login(
                email = if (user.contains("@")) user else "",
                username = if (!user.contains("@")) user else "",
                password = pw,
                websites = if (url.isNotBlank()) listOf(url) else emptyList(),
                totpUri = totp
            ),
            createdAt = nowMillis,
            updatedAt = nowMillis
        )
    }

    private fun parseBitwardenFields(arr: JsonArray?): List<CustomField> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val value = obj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val type = if (obj["type"]?.jsonPrimitive?.intOrNull == 1) CustomFieldType.Hidden else CustomFieldType.Text
            CustomField(UUID.randomUUID().toString(), name, type, value)
        }
    }

    // -------------------------------------------------------------------------
    // 1Password (.1pux export.data & .1pif)
    // -------------------------------------------------------------------------
    private fun importOnePassword(text: String, targetVaultId: String, nowMillis: Long): PlainBackupBundle {
        val items = mutableListOf<VaultItem>()
        if (is1PifLines(text.trimStart())) {
            text.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("{") }
                .forEach { line ->
                    runCatching { PassForgeJson.parseToJsonElement(line).jsonObject }.getOrNull()?.let { obj ->
                        val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "1Password Item" }
                        val secure = obj["secureContents"]?.jsonObject ?: JsonObject(emptyMap())
                        val url = obj["location"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val notes = secure["notesPlain"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        var user = ""
                        var pw = ""
                        (secure["fields"] as? JsonArray)?.forEach { f ->
                            val fObj = f.jsonObject
                            val des = fObj["designation"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                            val v = fObj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (des == "username" && user.isBlank()) user = v
                            if (des == "password" && pw.isBlank()) pw = v
                        }
                        if (user.isBlank() && pw.isBlank() && notes.isNotBlank()) {
                            items.add(
                                VaultItem(
                                    id = UUID.randomUUID().toString(),
                                    vaultId = targetVaultId,
                                    title = title,
                                    note = notes,
                                    content = ItemContent.Note(notes),
                                    createdAt = nowMillis,
                                    updatedAt = nowMillis
                                )
                            )
                        } else {
                            items.add(
                                VaultItem(
                                    id = UUID.randomUUID().toString(),
                                    vaultId = targetVaultId,
                                    title = title,
                                    note = notes,
                                    content = ItemContent.Login(
                                        email = if (user.contains("@")) user else "",
                                        username = if (!user.contains("@")) user else "",
                                        password = pw,
                                        websites = if (url.isNotBlank()) listOf(url) else emptyList()
                                    ),
                                    createdAt = nowMillis,
                                    updatedAt = nowMillis
                                )
                            )
                        }
                    }
                }
            return PlainBackupBundle(nowMillis, emptyList(), emptyList(), items)
        }

        val root = PassForgeJson.parseToJsonElement(text).jsonObject
        (root["accounts"] as? JsonArray)?.forEach { acc ->
            (acc.jsonObject["vaults"] as? JsonArray)?.forEach { v ->
                (v.jsonObject["items"] as? JsonArray)?.forEach { itemElem ->
                    val itemObj = itemElem.jsonObject
                    val overview = itemObj["overview"]?.jsonObject ?: JsonObject(emptyMap())
                    val details = itemObj["details"]?.jsonObject ?: JsonObject(emptyMap())
                    val title = overview["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "1Password Item" }
                    val url = overview["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val notes = details["notesPlain"]?.jsonPrimitive?.contentOrNull.orEmpty()

                    var username = ""
                    var password = ""
                    var totp = ""
                    val extras = mutableListOf<CustomField>()

                    (details["loginFields"] as? JsonArray)?.forEach { f ->
                        val fObj = f.jsonObject
                        val des = fObj["designation"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                        val value = fObj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        when (des) {
                            "username" -> username = value
                            "password" -> password = value
                            else -> if (value.isNotBlank()) {
                                val name = fObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Field" }
                                extras.add(CustomField(UUID.randomUUID().toString(), name, CustomFieldType.Text, value))
                            }
                        }
                    }
                    (details["sections"] as? JsonArray)?.forEach { sec ->
                        (sec.jsonObject["fields"] as? JsonArray)?.forEach { f ->
                            val fObj = f.jsonObject
                            val label = fObj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Field" }
                            val valObj = fObj["value"]?.jsonObject ?: JsonObject(emptyMap())
                            val totpVal = valObj["totp"]?.jsonPrimitive?.contentOrNull
                            val concealed = valObj["concealed"]?.jsonPrimitive?.contentOrNull
                            val plain = valObj["string"]?.jsonPrimitive?.contentOrNull
                                ?: valObj["email"]?.jsonObject?.get("email_address")?.jsonPrimitive?.contentOrNull
                                ?: valObj["url"]?.jsonPrimitive?.contentOrNull
                            when {
                                !totpVal.isNullOrBlank() && totp.isBlank() -> totp = totpVal
                                !concealed.isNullOrBlank() -> extras.add(CustomField(UUID.randomUUID().toString(), label, CustomFieldType.Hidden, concealed))
                                !plain.isNullOrBlank() -> extras.add(CustomField(UUID.randomUUID().toString(), label, CustomFieldType.Text, plain))
                            }
                        }
                    }

                    val cat = itemObj["categoryUuid"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val content: ItemContent = if (cat == "003" && username.isBlank() && password.isBlank()) {
                        ItemContent.Note(text = notes, customFields = extras)
                    } else {
                        ItemContent.Login(
                            email = if (username.contains("@")) username else "",
                            username = if (!username.contains("@")) username else "",
                            password = password,
                            websites = if (url.isNotBlank()) listOf(url) else emptyList(),
                            totpUri = totp,
                            customFields = extras
                        )
                    }

                    items.add(
                        VaultItem(
                            id = UUID.randomUUID().toString(),
                            vaultId = targetVaultId,
                            title = title,
                            note = notes,
                            content = content,
                            createdAt = nowMillis,
                            updatedAt = nowMillis
                        )
                    )
                }
            }
        }
        return PlainBackupBundle(nowMillis, emptyList(), emptyList(), items)
    }

    // -------------------------------------------------------------------------
    // KeePass 2.x XML
    // -------------------------------------------------------------------------
    private fun importKeePassXml(xmlText: String, targetVaultId: String, nowMillis: Long): PlainBackupBundle {
        val factory = DocumentBuilderFactory.newInstance()
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        factory.isExpandEntityReferences = false

        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xmlText)))
        val rootGroup = doc.getElementsByTagName("Root").item(0)?.let { rootNode ->
            childElements(rootNode, "Group").firstOrNull()
        } ?: return PlainBackupBundle(nowMillis, emptyList(), emptyList(), emptyList())

        val folders = mutableListOf<Folder>()
        val items = mutableListOf<VaultItem>()

        fun walkGroup(groupElem: Element, folderId: String?, isTopLevel: Boolean) {
            val groupName = childText(groupElem, "Name").orEmpty().trim()
            val activeFolderId = if (!isTopLevel && groupName.isNotBlank() && !groupName.equals("Recycle Bin", ignoreCase = true)) {
                val fId = UUID.randomUUID().toString()
                folders.add(Folder(fId, targetVaultId, folderId, groupName, nowMillis, nowMillis))
                fId
            } else {
                folderId
            }
            if (groupName.equals("Recycle Bin", ignoreCase = true)) return

            childElements(groupElem, "Entry").forEach { entry ->
                val strings = mutableMapOf<String, String>()
                childElements(entry, "String").forEach { strElem ->
                    val k = childText(strElem, "Key").orEmpty()
                    val v = childText(strElem, "Value").orEmpty()
                    if (k.isNotBlank()) strings[k] = v
                }
                val title = strings["Title"].orEmpty().ifBlank { strings["URL"].orEmpty().ifBlank { "KeePass Entry" } }
                val user = strings["UserName"].orEmpty()
                val pw = strings["Password"].orEmpty()
                val url = strings["URL"].orEmpty()
                val notes = strings["Notes"].orEmpty()
                val totp = strings["otp"] ?: strings["TOTP"] ?: strings["TimeOtp-Secret-Base32"].orEmpty()
                val standardKeys = setOf("Title", "UserName", "Password", "URL", "Notes", "otp", "TOTP", "TimeOtp-Secret-Base32")
                val extras = strings.filterKeys { it !in standardKeys }.map { (k, v) ->
                    CustomField(UUID.randomUUID().toString(), k, CustomFieldType.Text, v)
                }

                items.add(
                    VaultItem(
                        id = UUID.randomUUID().toString(),
                        vaultId = targetVaultId,
                        folderId = activeFolderId,
                        title = title,
                        note = notes,
                        content = ItemContent.Login(
                            email = if (user.contains("@")) user else "",
                            username = if (!user.contains("@")) user else "",
                            password = pw,
                            websites = if (url.isNotBlank()) listOf(url) else emptyList(),
                            totpUri = totp,
                            customFields = extras
                        ),
                        createdAt = nowMillis,
                        updatedAt = nowMillis
                    )
                )
            }

            childElements(groupElem, "Group").forEach { sub ->
                walkGroup(sub, activeFolderId, isTopLevel = false)
            }
        }

        walkGroup(rootGroup, null, isTopLevel = true)
        return PlainBackupBundle(nowMillis, emptyList(), folders, items)
    }

    private fun childElements(parent: Node, tagName: String): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && child.nodeName == tagName) {
                result.add(child as Element)
            }
        }
        return result
    }

    private fun childText(parent: Node, tagName: String): String? =
        childElements(parent, tagName).firstOrNull()?.textContent

    // -------------------------------------------------------------------------
    // Universal CSV / TSV / Semicolon Importer (Chrome, Firefox, Apple, Bitwarden,
    // Proton Pass, 1Password, LastPass, Dashlane, Keeper, KeePass, etc.)
    // -------------------------------------------------------------------------
    private fun importUniversalCsvBundle(
        csvText: String,
        targetVaultId: String,
        nowMillis: Long
    ): PlainBackupBundle {
        val clean = stripBom(csvText)
        val delimiter = detectDelimiter(clean)
        val rows = parseCsvRows(clean, delimiter)
        if (rows.isEmpty()) return PlainBackupBundle(nowMillis, emptyList(), emptyList(), emptyList())

        val firstNormalized = rows.first().map { normalizeHeader(it) }
        val knownHeaders = setOf(
            "name", "title", "url", "website", "websites", "uri", "loginuri", "websiteaddress",
            "formactionorigin", "origin", "username", "user", "loginusername", "login", "email",
            "password", "loginpassword", "pass", "pwd"
        )
        val hasHeader = firstNormalized.any { it in knownHeaders }
        val header = if (hasHeader) firstNormalized else listOf("name", "url", "username", "password", "note", "totp")
        val dataRows = if (hasHeader) rows.drop(1) else rows

        fun findCol(vararg names: String): Int =
            header.indexOfFirst { col -> names.any { col == it } }

        val idxName = findCol("name", "title", "service", "account", "label").takeIf { it >= 0 }
        val idxUrl = findCol(
            "url", "website", "websites", "uri", "loginuri", "websiteaddress",
            "web", "origin", "formactionorigin", "hostname", "domain"
        ).takeIf { it >= 0 }
        val idxEmail = findCol("email", "itememail").takeIf { it >= 0 }
        val idxUser = findCol(
            "username", "user", "loginusername", "login", "accountname", "userid", "itemusername"
        ).takeIf { it >= 0 }
        val idxPass = findCol("password", "loginpassword", "pass", "pwd", "secret").takeIf { it >= 0 }
        val idxNote = findCol("note", "notes", "extra", "comment", "comments", "memo").takeIf { it >= 0 }
        val idxTotp = findCol(
            "totp", "otp", "otpauth", "logintotp", "otpsecret", "onetimepassword", "2fa"
        ).takeIf { it >= 0 }
        val idxFolder = findCol("folder", "group", "grouping", "category", "vault", "tags").takeIf { it >= 0 }
        val idxType = findCol("type", "categorytype").takeIf { it >= 0 }
        val idxFav = findCol("favorite", "fav", "pinned").takeIf { it >= 0 }

        val usedIndices = listOfNotNull(
            idxName, idxUrl, idxEmail, idxUser, idxPass, idxNote, idxTotp, idxFolder, idxType, idxFav
        ).toSet()

        val foldersByName = linkedMapOf<String, Folder>()
        val items = dataRows.mapNotNull { cols ->
            if (cols.all { it.isBlank() }) return@mapNotNull null

            val folderName = idxFolder?.let { cols.getOrNull(it)?.trim() }.orEmpty()
            val folderId = if (folderName.isNotBlank()) {
                foldersByName.getOrPut(folderName) {
                    Folder(UUID.randomUUID().toString(), targetVaultId, null, folderName, nowMillis, nowMillis)
                }.id
            } else null

            val url = idxUrl?.let { cols.getOrNull(it)?.trim() }.orEmpty()
                .ifBlank { if (!hasHeader) cols.getOrNull(1)?.trim().orEmpty() else "" }
            val explicitEmail = idxEmail?.let { cols.getOrNull(it)?.trim() }.orEmpty()
            val user = idxUser?.let { cols.getOrNull(it)?.trim() }.orEmpty()
                .ifBlank { if (!hasHeader) cols.getOrNull(2)?.trim().orEmpty() else "" }
            val pass = idxPass?.let { cols.getOrNull(it) }.orEmpty()
                .ifEmpty { if (!hasHeader) cols.getOrNull(3).orEmpty() else "" }
            val note = idxNote?.let { cols.getOrNull(it) }.orEmpty()
                .ifEmpty { if (!hasHeader) cols.getOrNull(4).orEmpty() else "" }
            val totp = idxTotp?.let { cols.getOrNull(it)?.trim() }.orEmpty()
                .ifBlank { if (!hasHeader) cols.getOrNull(5)?.trim().orEmpty() else "" }
            val rawTitle = idxName?.let { cols.getOrNull(it)?.trim() }.orEmpty()
                .ifBlank { if (!hasHeader) cols.getOrNull(0)?.trim().orEmpty() else "" }
            val title = rawTitle.ifBlank {
                url.removePrefix("https://").removePrefix("http://").substringBefore("/").ifBlank { "Imported Item" }
            }
            val typeStr = idxType?.let { cols.getOrNull(it)?.trim()?.lowercase() }.orEmpty()
            val fav = idxFav?.let { cols.getOrNull(it)?.trim()?.lowercase() } in setOf("1", "true", "yes")

            val extraCustom = if (hasHeader) {
                rows.first().mapIndexedNotNull { idx, rawHeader ->
                    if (idx in usedIndices) return@mapIndexedNotNull null
                    val v = cols.getOrNull(idx)?.trim().orEmpty()
                    if (v.isBlank() || rawHeader.isBlank()) null
                    else CustomField(UUID.randomUUID().toString(), rawHeader.trim(), CustomFieldType.Text, v)
                }
            } else emptyList()

            val emailVal = explicitEmail.ifBlank { if (user.contains("@")) user else "" }
            val usernameVal = if (explicitEmail.isNotBlank()) user else if (!user.contains("@")) user else ""

            val content: ItemContent = when {
                typeStr in setOf("note", "secure note", "securenote") -> {
                    ItemContent.Note(text = note, customFields = extraCustom)
                }
                else -> {
                    ItemContent.Login(
                        email = emailVal,
                        username = usernameVal,
                        password = pass,
                        websites = if (url.isNotBlank()) listOf(url) else emptyList(),
                        totpUri = totp,
                        customFields = extraCustom
                    )
                }
            }

            VaultItem(
                id = UUID.randomUUID().toString(),
                vaultId = targetVaultId,
                folderId = folderId,
                title = title,
                note = note,
                content = content,
                isPinned = fav,
                createdAt = nowMillis,
                updatedAt = nowMillis
            )
        }

        return PlainBackupBundle(nowMillis, emptyList(), foldersByName.values.toList(), items)
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim().lowercase().replace("_", "").replace("-", "").replace(" ", "")

    private fun stripBom(text: String): String =
        if (text.startsWith("\uFEFF")) text.substring(1) else text

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        var commas = 0
        var semis = 0
        var tabs = 0
        var inQuotes = false
        for (ch in firstLine) {
            when (ch) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) commas++
                ';' -> if (!inQuotes) semis++
                '\t' -> if (!inQuotes) tabs++
            }
        }
        return when {
            tabs >= commas && tabs >= semis && tabs > 0 -> '\t'
            semis > commas && semis > 0 -> ';'
            else -> ','
        }
    }

    private fun guessCardBrand(number: String): CreditCardBrand {
        val digits = number.filter { it.isDigit() }
        return when {
            digits.startsWith("4") -> CreditCardBrand.Visa
            digits.startsWith("5") || digits.startsWith("2") -> CreditCardBrand.Mastercard
            digits.startsWith("34") || digits.startsWith("37") -> CreditCardBrand.AmericanExpress
            digits.startsWith("6") -> CreditCardBrand.Discover
            else -> CreditCardBrand.Other
        }
    }

    private fun parseCardBrandName(raw: String?, number: String): CreditCardBrand =
        when (raw?.trim()?.lowercase()) {
            "visa" -> CreditCardBrand.Visa
            "mastercard", "master card" -> CreditCardBrand.Mastercard
            "amex", "american express", "americanexpress" -> CreditCardBrand.AmericanExpress
            "discover" -> CreditCardBrand.Discover
            else -> guessCardBrand(number)
        }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"$escaped\""
        } else {
            escaped
        }
    }

    private fun parseCsvRows(input: String, delimiter: Char = ','): List<List<String>> {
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
                ch == delimiter -> {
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
