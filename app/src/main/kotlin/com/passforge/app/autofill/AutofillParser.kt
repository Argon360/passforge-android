package com.passforge.app.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

data class ParsedAutofillFields(
    val packageName: String?,
    val webDomain: String?,
    val usernameId: AutofillId? = null,
    val usernameValue: String = "",
    val passwordId: AutofillId? = null,
    val passwordValue: String = "",
    val focusedId: AutofillId? = null,
    val cardNumberId: AutofillId? = null,
    val cardHolderId: AutofillId? = null,
    val cardCvvId: AutofillId? = null,
    val cardExpiryId: AutofillId? = null,
    val cardExpMonthId: AutofillId? = null,
    val cardExpYearId: AutofillId? = null,
    val identityNameId: AutofillId? = null,
    val identityPhoneId: AutofillId? = null,
    val identityAddressId: AutofillId? = null,
    val identityCityId: AutofillId? = null,
    val identityPostalId: AutofillId? = null
) {
    val hasLoginFields: Boolean get() = usernameId != null || passwordId != null
    val hasCardFields: Boolean get() = cardNumberId != null
    val hasIdentityFields: Boolean
        get() = identityNameId != null || identityPhoneId != null || identityAddressId != null
    val effectiveUsernameOrFocusId: AutofillId? get() = usernameId ?: focusedId
    val allIds: List<AutofillId>
        get() = listOfNotNull(
            usernameId,
            passwordId,
            focusedId?.takeIf { it != usernameId && it != passwordId },
            cardNumberId,
            cardHolderId,
            cardCvvId,
            cardExpiryId,
            cardExpMonthId,
            cardExpYearId,
            identityNameId,
            identityPhoneId,
            identityAddressId,
            identityCityId,
            identityPostalId
        )
}

internal enum class AutofillFieldRole {
    CARD_NUMBER,
    CARD_HOLDER,
    CARD_CVV,
    CARD_EXP_MONTH,
    CARD_EXP_YEAR,
    CARD_EXPIRY,
    PASSWORD,
    USERNAME,
    PERSON_NAME,
    PHONE,
    ADDRESS,
    CITY,
    POSTAL,
    UNKNOWN
}

object AutofillStructureParser {
    internal fun classifyField(
        hints: List<String>,
        inputType: Int,
        htmlAttrs: Map<String, String>,
        textHint: String
    ): AutofillFieldRole? {
        val explicitPassword = isPasswordInputType(inputType) || htmlAttrs["type"] == "password"
        val isSearchLike = !explicitPassword && (
            htmlAttrs["type"] == "search" ||
                textHint.contains("search") ||
                textHint.contains("url_bar")
            )
        if (isSearchLike) return null

        val isPassword = hints.any { it.contains("password") } ||
            explicitPassword ||
            textHint.contains("password") ||
            textHint.contains("passcode") ||
            textHint.contains("passwd") ||
            textHint.contains("pwd")

        val isUsername = hints.any {
            it == View.AUTOFILL_HINT_USERNAME ||
                it == View.AUTOFILL_HINT_EMAIL_ADDRESS ||
                it.contains("username") ||
                it.contains("email")
        } || htmlAttrs["type"] == "email" ||
            textHint.contains("email") ||
            textHint.contains("e-mail") ||
            textHint.contains("username") ||
            textHint.contains("user_id") ||
            textHint.contains("userid") ||
            textHint.contains("identifier") ||
            textHint.contains("account") ||
            textHint.contains("login")

        val isCardNumber = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_NUMBER } ||
            textHint.contains("cardnumber") || textHint.contains("cc-number")
        val isCardHolder = textHint.contains("cc-name") || textHint.contains("cardholder") ||
            textHint.contains("card_holder") || textHint.contains("nameoncard")
        val isCardCvv = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_SECURITY_CODE } ||
            textHint.contains("cvv") || textHint.contains("cvc") || textHint.contains("cc-csc")
        val isCardExpMonth = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_MONTH } ||
            textHint.contains("cc-exp-month") || textHint.contains("expmonth")
        val isCardExpYear = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_YEAR } ||
            textHint.contains("cc-exp-year") || textHint.contains("expyear")
        val isCardExpiry = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DATE } ||
            textHint.contains("cc-exp") ||
            textHint.contains("expir") ||
            textHint.contains("exp_date") ||
            textHint.contains("expdate") ||
            textHint.contains("mm/yy")

        val isPersonName = hints.any { it == View.AUTOFILL_HINT_NAME || it == "personname" } ||
            textHint.contains("fullname") || textHint.contains("full_name") ||
            (htmlAttrs["autocomplete"] == "name")
        val isPhone = hints.any { it == View.AUTOFILL_HINT_PHONE || it == "phonenumber" } ||
            htmlAttrs["type"] == "tel" || textHint.contains("phone") || textHint.contains("mobile")
        val isAddress = hints.any { it == View.AUTOFILL_HINT_POSTAL_ADDRESS || it == "streetaddress" } ||
            textHint.contains("street") || textHint.contains("address-line1") || textHint.contains("address")
        val isCity = textHint.contains("address-level2") || textHint.contains("city")
        val isPostal = hints.any { it == View.AUTOFILL_HINT_POSTAL_CODE } ||
            textHint.contains("postal") || textHint.contains("zip")

        return when {
            isCardNumber -> AutofillFieldRole.CARD_NUMBER
            isCardHolder -> AutofillFieldRole.CARD_HOLDER
            isCardCvv -> AutofillFieldRole.CARD_CVV
            isCardExpMonth -> AutofillFieldRole.CARD_EXP_MONTH
            isCardExpYear -> AutofillFieldRole.CARD_EXP_YEAR
            isCardExpiry -> AutofillFieldRole.CARD_EXPIRY
            isPassword -> AutofillFieldRole.PASSWORD
            isUsername -> AutofillFieldRole.USERNAME
            isPersonName -> AutofillFieldRole.PERSON_NAME
            isPhone -> AutofillFieldRole.PHONE
            isAddress -> AutofillFieldRole.ADDRESS
            isCity -> AutofillFieldRole.CITY
            isPostal -> AutofillFieldRole.POSTAL
            else -> AutofillFieldRole.UNKNOWN
        }
    }

    internal fun shouldUseFocusFallback(
        hasUsername: Boolean,
        hasPassword: Boolean,
        hasCardNumber: Boolean,
        isManualRequest: Boolean,
        domain: String?,
        hasFocus: Boolean
    ): Boolean = !hasUsername && !hasPassword && !hasCardNumber &&
        (isManualRequest || (!domain.isNullOrBlank() && hasFocus))

    fun parse(structure: AssistStructure, isManualRequest: Boolean = false): ParsedAutofillFields {
        var pkg: String? = structure.activityComponent?.packageName
        var domain: String? = null
        var usernameId: AutofillId? = null
        var usernameVal = ""
        var passwordId: AutofillId? = null
        var passwordVal = ""
        var focusedId: AutofillId? = null
        val textCandidates = mutableListOf<Pair<AutofillId, String>>()
        var cardNumberId: AutofillId? = null
        var cardHolderId: AutofillId? = null
        var cardCvvId: AutofillId? = null
        var cardExpiryId: AutofillId? = null
        var cardExpMonthId: AutofillId? = null
        var cardExpYearId: AutofillId? = null
        var identityNameId: AutofillId? = null
        var identityPhoneId: AutofillId? = null
        var identityAddressId: AutofillId? = null
        var identityCityId: AutofillId? = null
        var identityPostalId: AutofillId? = null

        fun traverse(node: AssistStructure.ViewNode) {
            if (pkg.isNullOrBlank() && !node.idPackage.isNullOrBlank()) {
                pkg = node.idPackage
            }
            if (domain.isNullOrBlank() && !node.webDomain.isNullOrBlank()) {
                domain = node.webDomain
            }
            val id = node.autofillId
            val hints = node.autofillHints?.map { it.lowercase() }.orEmpty()
            val htmlTag = node.htmlInfo?.tag?.lowercase().orEmpty()
            val htmlAttrs = node.htmlInfo?.attributes?.associate { it.first.lowercase() to it.second.lowercase() }.orEmpty()
            val inputType = node.inputType
            val textHint = listOfNotNull(
                node.hint,
                node.idEntry,
                node.contentDescription?.toString(),
                htmlAttrs["name"],
                htmlAttrs["id"],
                htmlAttrs["placeholder"],
                htmlAttrs["autocomplete"],
                htmlAttrs["aria-label"],
                htmlAttrs["type"]
            ).joinToString(" ").lowercase()

            val isEditableCandidate = node.autofillType != View.AUTOFILL_TYPE_NONE ||
                htmlTag == "input" ||
                node.className?.contains("EditText", ignoreCase = true) == true

            val role = if (id != null && isEditableCandidate) {
                classifyField(hints, inputType, htmlAttrs, textHint)
            } else {
                null
            }

            if (id != null && role != null) {
                val valueStr = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()

                if (node.isFocused && focusedId == null) {
                    focusedId = id
                }
                textCandidates.add(id to valueStr)

                when (role) {
                    AutofillFieldRole.CARD_NUMBER -> if (cardNumberId == null) cardNumberId = id
                    AutofillFieldRole.CARD_HOLDER -> if (cardHolderId == null) cardHolderId = id
                    AutofillFieldRole.CARD_CVV -> if (cardCvvId == null) cardCvvId = id
                    AutofillFieldRole.CARD_EXP_MONTH -> if (cardExpMonthId == null) cardExpMonthId = id
                    AutofillFieldRole.CARD_EXP_YEAR -> if (cardExpYearId == null) cardExpYearId = id
                    AutofillFieldRole.CARD_EXPIRY -> if (cardExpiryId == null) cardExpiryId = id
                    AutofillFieldRole.PASSWORD -> if (passwordId == null) {
                        passwordId = id
                        passwordVal = valueStr
                    }
                    AutofillFieldRole.USERNAME -> if (usernameId == null) {
                        usernameId = id
                        usernameVal = valueStr
                    }
                    AutofillFieldRole.PERSON_NAME -> if (identityNameId == null) identityNameId = id
                    AutofillFieldRole.PHONE -> if (identityPhoneId == null) identityPhoneId = id
                    AutofillFieldRole.ADDRESS -> if (identityAddressId == null) identityAddressId = id
                    AutofillFieldRole.CITY -> if (identityCityId == null) identityCityId = id
                    AutofillFieldRole.POSTAL -> if (identityPostalId == null) identityPostalId = id
                    AutofillFieldRole.UNKNOWN -> Unit
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChildAt(i))
            }
        }

        for (i in 0 until structure.windowNodeCount) {
            traverse(structure.getWindowNodeAt(i).rootViewNode)
        }

        // Pair a visible text input right before/with a password field even if unlabeled (e.g. generic EditText / Web input)
        if (passwordId != null && usernameId == null) {
            val candidate = textCandidates.firstOrNull { (cid, _) ->
                cid != passwordId && cid != cardNumberId && cid != cardCvvId
            }
            if (candidate != null) {
                usernameId = candidate.first
                usernameVal = candidate.second
            }
        }

        // Fallback for manual long-press "Autofill" or 2-step browser/mobile logins on non-search fields
        if (shouldUseFocusFallback(
                hasUsername = usernameId != null,
                hasPassword = passwordId != null,
                hasCardNumber = cardNumberId != null,
                isManualRequest = isManualRequest,
                domain = domain,
                hasFocus = focusedId != null
            )
        ) {
            val chosen = focusedId ?: textCandidates.firstOrNull()?.first
            if (chosen != null) {
                usernameId = chosen
                usernameVal = textCandidates.firstOrNull { it.first == chosen }?.second.orEmpty()
            }
        }

        return ParsedAutofillFields(
            packageName = pkg,
            webDomain = domain,
            usernameId = usernameId,
            usernameValue = usernameVal,
            passwordId = passwordId,
            passwordValue = passwordVal,
            focusedId = focusedId,
            cardNumberId = cardNumberId,
            cardHolderId = cardHolderId,
            cardCvvId = cardCvvId,
            cardExpiryId = cardExpiryId,
            cardExpMonthId = cardExpMonthId,
            cardExpYearId = cardExpYearId,
            identityNameId = identityNameId,
            identityPhoneId = identityPhoneId,
            identityAddressId = identityAddressId,
            identityCityId = identityCityId,
            identityPostalId = identityPostalId
        )
    }

    private fun isPasswordInputType(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }
}
