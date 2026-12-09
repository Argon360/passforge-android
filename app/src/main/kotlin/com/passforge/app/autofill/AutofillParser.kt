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
    val cardCvvId: AutofillId? = null,
    val cardExpiryId: AutofillId? = null
) {
    val hasLoginFields: Boolean get() = usernameId != null || passwordId != null
    val hasCardFields: Boolean get() = cardNumberId != null
    val allIds: List<AutofillId>
        get() = listOfNotNull(usernameId, passwordId, cardNumberId, cardCvvId, cardExpiryId)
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
        var cardCvvId: AutofillId? = null
        var cardExpiryId: AutofillId? = null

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
                val isCardCvv = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_SECURITY_CODE } ||
                    textHint.contains("cvv") || textHint.contains("cvc") || textHint.contains("cc-csc")
                val isCardExpiry = hints.any { it == View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DATE } ||
                    textHint.contains("cc-exp") ||
                    textHint.contains("expir") ||
                    textHint.contains("exp_date") ||
                    textHint.contains("expdate") ||
                    textHint.contains("mm/yy")

                when {
                    isCardNumber && cardNumberId == null -> cardNumberId = id
                    isCardCvv && cardCvvId == null -> cardCvvId = id
                    isCardExpiry && cardExpiryId == null -> cardExpiryId = id
                    isPassword && passwordId == null -> {
                        passwordId = id
                        passwordVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
                    }
                    isUsername && usernameId == null -> {
                        usernameId = id
                        usernameVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString().orEmpty()
                    }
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
            cardCvvId = cardCvvId,
            cardExpiryId = cardExpiryId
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
