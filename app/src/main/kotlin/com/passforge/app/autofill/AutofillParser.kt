package com.passforge.app.autofill

import android.app.assist.AssistStructure
import android.os.Build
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
    val allIds: List<AutofillId>
        get() = listOfNotNull(
            usernameId,
            passwordId,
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

object AutofillStructureParser {
    fun parse(structure: AssistStructure): ParsedAutofillFields {
        var pkg: String? = structure.activityComponent?.packageName
        var domain: String? = null
        var usernameId: AutofillId? = null
        var usernameVal = ""
        var passwordId: AutofillId? = null
        var passwordVal = ""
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
            val htmlAttrs = node.htmlInfo?.attributes?.associate { it.first.lowercase() to it.second.lowercase() }.orEmpty()
            val inputType = node.inputType
            val textHint = listOfNotNull(
                node.hint,
                node.idEntry,
                htmlAttrs["name"],
                htmlAttrs["id"],
                htmlAttrs["autocomplete"],
                htmlAttrs["type"]
            ).joinToString(" ").lowercase()

            if (id != null && node.autofillType != View.AUTOFILL_TYPE_NONE) {
                val isPassword = hints.any { it.contains("password") } ||
                    isPasswordInputType(inputType) ||
                    (htmlAttrs["type"] == "password") ||
                    textHint.contains("password")

                val isUsername = hints.any {
                    it == View.AUTOFILL_HINT_USERNAME ||
                        it == View.AUTOFILL_HINT_EMAIL_ADDRESS ||
                        it.contains("username") ||
                        it.contains("email")
                } || htmlAttrs["type"] == "email" ||
                    textHint.contains("email") ||
                    textHint.contains("username") ||
                    textHint.contains("user_id") ||
                    textHint.contains("userid") ||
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

                when {
                    isCardNumber && cardNumberId == null -> cardNumberId = id
                    isCardHolder && cardHolderId == null -> cardHolderId = id
                    isCardCvv && cardCvvId == null -> cardCvvId = id
                    isCardExpMonth && cardExpMonthId == null -> cardExpMonthId = id
                    isCardExpYear && cardExpYearId == null -> cardExpYearId = id
                    isCardExpiry && cardExpiryId == null -> cardExpiryId = id
                    isPassword && passwordId == null -> {
                        passwordId = id
                        passwordVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
                    }
                    isUsername && usernameId == null -> {
                        usernameId = id
                        usernameVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
                    }
                    isPersonName && identityNameId == null -> identityNameId = id
                    isPhone && identityPhoneId == null -> identityPhoneId = id
                    isAddress && identityAddressId == null -> identityAddressId = id
                    isCity && identityCityId == null -> identityCityId = id
                    isPostal && identityPostalId == null -> identityPostalId = id
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChildAt(i))
            }
        }

        for (i in 0 until structure.windowNodeCount) {
            traverse(structure.getWindowNodeAt(i).rootViewNode)
        }

        return ParsedAutofillFields(
            packageName = pkg,
            webDomain = domain,
            usernameId = usernameId,
            usernameValue = usernameVal,
            passwordId = passwordId,
            passwordValue = passwordVal,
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
