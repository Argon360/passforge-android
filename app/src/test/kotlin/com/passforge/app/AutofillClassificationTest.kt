package com.passforge.app

import android.text.InputType
import com.passforge.app.autofill.AutofillFieldRole
import com.passforge.app.autofill.AutofillStructureParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutofillClassificationTest {

    @Test
    fun detectsTwoStepAndAlternativeLoginIdentifiers() {
        assertEquals(
            AutofillFieldRole.USERNAME,
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT,
                htmlAttrs = mapOf("id" to "identifierId"),
                textHint = "identifierid"
            )
        )
        assertEquals(
            AutofillFieldRole.USERNAME,
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT,
                htmlAttrs = emptyMap(),
                textHint = "account name or e-mail"
            )
        )
        assertEquals(
            AutofillFieldRole.PASSWORD,
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT,
                htmlAttrs = emptyMap(),
                textHint = "passwd"
            )
        )
        assertEquals(
            AutofillFieldRole.PASSWORD,
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                htmlAttrs = emptyMap(),
                textHint = "enter secret"
            )
        )
    }

    @Test
    fun excludesSearchBarsEvenWithAccountOrEmailWords() {
        assertNull(
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT,
                htmlAttrs = mapOf("type" to "search"),
                textHint = "search accounts"
            )
        )
        assertNull(
            AutofillStructureParser.classifyField(
                hints = emptyList(),
                inputType = InputType.TYPE_CLASS_TEXT,
                htmlAttrs = emptyMap(),
                textHint = "url_bar"
            )
        )
    }

    @Test
    fun focusFallbackTriggersForManualOrFocusedBrowserPages() {
        assertTrue(
            AutofillStructureParser.shouldUseFocusFallback(
                hasUsername = false,
                hasPassword = false,
                hasCardNumber = false,
                isManualRequest = true,
                domain = null,
                hasFocus = true
            )
        )
        assertTrue(
            AutofillStructureParser.shouldUseFocusFallback(
                hasUsername = false,
                hasPassword = false,
                hasCardNumber = false,
                isManualRequest = false,
                domain = "accounts.google.com",
                hasFocus = true
            )
        )
        assertFalse(
            AutofillStructureParser.shouldUseFocusFallback(
                hasUsername = false,
                hasPassword = false,
                hasCardNumber = false,
                isManualRequest = false,
                domain = null,
                hasFocus = true
            )
        )
    }
}
