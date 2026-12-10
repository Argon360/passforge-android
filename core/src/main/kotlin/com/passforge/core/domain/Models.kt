package com.passforge.core.domain

import kotlinx.serialization.Serializable

@Serializable
enum class ItemCategory {
    Login,
    Alias,
    CreditCard,
    Note,
    Identity,
    WifiNetwork,
    SshKey,
    Custom
}

@Serializable
enum class CustomFieldType {
    Text,
    Hidden,
    Totp,
    Date
}

@Serializable
data class CustomField(
    val id: String,
    val label: String,
    val type: CustomFieldType,
    val textValue: String = "",
    val dateEpochMillis: Long? = null
)

@Serializable
data class ExtraSection(
    val id: String,
    val title: String,
    val fields: List<CustomField> = emptyList()
)

@Serializable
data class PasskeyRecord(
    val credentialId: String,
    val rpId: String,
    val rpName: String,
    val userName: String,
    val userDisplayName: String,
    val userHandleBase64: String,
    val privateKeyPkcs8Base64: String,
    val publicKeySpkiBase64: String,
    val signCount: Long = 0L,
    val createdAt: Long
)

@Serializable
enum class CreditCardBrand {
    Visa,
    Mastercard,
    AmericanExpress,
    Discover,
    Other
}

@Serializable
enum class WifiSecurityType {
    WPA3,
    WPA2,
    WPA,
    WEP,
    Open
}

@Serializable
enum class SshKeyType {
    Ed25519,
    Rsa2048,
    Rsa4096
}

@Serializable
data class PersonalDetails(
    val fullName: String = "",
    val firstName: String = "",
    val middleName: String = "",
    val lastName: String = "",
    val birthdate: String = "",
    val gender: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val customFields: List<CustomField> = emptyList()
)

@Serializable
data class AddressDetails(
    val organization: String = "",
    val streetAddress: String = "",
    val zipOrPostalCode: String = "",
    val city: String = "",
    val stateOrProvince: String = "",
    val countryOrRegion: String = "",
    val floor: String = "",
    val county: String = "",
    val customFields: List<CustomField> = emptyList()
)

@Serializable
data class ContactDetails(
    val socialSecurityNumber: String = "",
    val passportNumber: String = "",
    val licenseNumber: String = "",
    val website: String = "",
    val xHandle: String = "",
    val secondPhoneNumber: String = "",
    val linkedin: String = "",
    val reddit: String = "",
    val facebook: String = "",
    val instagram: String = "",
    val customFields: List<CustomField> = emptyList()
)

@Serializable
data class WorkDetails(
    val company: String = "",
    val jobTitle: String = "",
    val personalWebsite: String = "",
    val workPhoneNumber: String = "",
    val workEmail: String = "",
    val customFields: List<CustomField> = emptyList()
)

@Serializable
sealed interface ItemContent {
    val category: ItemCategory

    @Serializable
    data class Login(
        val email: String = "",
        val username: String = "",
        val password: String = "",
        val websites: List<String> = emptyList(),
        val packageNames: List<String> = emptyList(),
        val totpUri: String = "",
        val passkeys: List<PasskeyRecord> = emptyList(),
        val customFields: List<CustomField> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.Login
    }

    @Serializable
    data class Alias(
        val aliasEmail: String = "",
        val forwardToEmail: String = "",
        val domain: String = "",
        val note: String = "",
        val isEnabled: Boolean = true,
        val blockedContacts: List<String> = emptyList(),
        val customFields: List<CustomField> = emptyList(),
        val relayProvider: String = "",
        val relayAliasId: String = ""
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.Alias
    }

    @Serializable
    data class CreditCard(
        val cardHolder: String = "",
        val number: String = "",
        val cvv: String = "",
        val pin: String = "",
        val brand: CreditCardBrand = CreditCardBrand.Other,
        val expirationDate: String = "",
        val customFields: List<CustomField> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.CreditCard
    }

    @Serializable
    data class Note(
        val text: String = "",
        val customFields: List<CustomField> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.Note
    }

    @Serializable
    data class Identity(
        val personal: PersonalDetails = PersonalDetails(),
        val address: AddressDetails = AddressDetails(),
        val contact: ContactDetails = ContactDetails(),
        val work: WorkDetails = WorkDetails(),
        val extraSections: List<ExtraSection> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.Identity
    }

    @Serializable
    data class WifiNetwork(
        val ssid: String = "",
        val password: String = "",
        val securityType: WifiSecurityType = WifiSecurityType.WPA2,
        val isHidden: Boolean = false,
        val customFields: List<CustomField> = emptyList(),
        val extraSections: List<ExtraSection> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.WifiNetwork
    }

    @Serializable
    data class SshKey(
        val keyType: SshKeyType = SshKeyType.Ed25519,
        val publicKey: String = "",
        val privateKey: String = "",
        val passphrase: String = "",
        val fingerprint: String = "",
        val customFields: List<CustomField> = emptyList(),
        val extraSections: List<ExtraSection> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.SshKey
    }

    @Serializable
    data class Custom(
        val customFields: List<CustomField> = emptyList(),
        val extraSections: List<ExtraSection> = emptyList()
    ) : ItemContent {
        override val category: ItemCategory get() = ItemCategory.Custom
    }
}

@Serializable
enum class SecurityCheckExclusion {
    SkipWeakPassword,
    SkipReusedPassword,
    SkipMissing2fa,
    SkipCompromisedPassword
}

@Serializable
data class AttachmentMeta(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val chunkCount: Int,
    val encryptedFileKeyBase64: String,
    val createdAt: Long
)

@Serializable
data class ItemRevisionSnapshot(
    val revision: Long,
    val title: String,
    val note: String,
    val content: ItemContent,
    val modifiedAt: Long,
    val tags: List<String> = emptyList()
)

@Serializable
data class VaultItem(
    val id: String,
    val vaultId: String,
    val folderId: String? = null,
    val title: String,
    val note: String = "",
    val content: ItemContent,
    val tags: List<String> = emptyList(),
    val requireAuthPrompt: Boolean = false,
    val isPinned: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val revision: Long = 1L,
    val revisions: List<ItemRevisionSnapshot> = emptyList(),
    val attachments: List<AttachmentMeta> = emptyList(),
    val exclusions: Set<SecurityCheckExclusion> = emptySet(),
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long? = null
)

@Serializable
data class Vault(
    val id: String,
    val name: String,
    val description: String = "",
    val colorHex: Long = 0xFF6D4AFFL,
    val iconName: String = "vault",
    val isPrimary: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class Folder(
    val id: String,
    val vaultId: String,
    val parentFolderId: String? = null,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class PasswordHistoryEntry(
    val id: String,
    val password: String,
    val createdAt: Long
)
