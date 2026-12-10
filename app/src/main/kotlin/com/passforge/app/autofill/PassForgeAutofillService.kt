package com.passforge.app.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.Presentations
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.passforge.app.PassForgeApp
import com.passforge.app.clipboard.ClipboardHelper
import com.passforge.app.data.VaultAuthState
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.VaultItem
import com.passforge.core.totp.TotpEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first

class PassForgeAutofillService : AutofillService() {

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess(null)
            return
        }

        val parsed = AutofillStructureParser.parse(structure)
        if (!parsed.hasLoginFields && !parsed.hasCardFields && !parsed.hasIdentityFields) {
            callback.onSuccess(null)
            return
        }

        val app = applicationContext as PassForgeApp
        val repo = app.repository
        runBlocking { repo.ensureInitialized() }
        val settings = runBlocking { app.preferences.settingsFlow.first() }
        val responseBuilder = FillResponse.Builder()

        val authState = repo.authState.value
        val inlineSpec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            request.inlineSuggestionsRequest?.inlinePresentationSpecs?.firstOrNull()
        } else null

        if (authState !is VaultAuthState.Unlocked) {
            val unlockIntent = Intent(this, AutofillPickerActivity::class.java).apply {
                putExtra(AutofillPickerActivity.EXTRA_PACKAGE, parsed.packageName)
                putExtra(AutofillPickerActivity.EXTRA_DOMAIN, parsed.webDomain)
                putExtra(AutofillPickerActivity.EXTRA_USERNAME_ID, parsed.usernameId)
                putExtra(AutofillPickerActivity.EXTRA_PASSWORD_ID, parsed.passwordId)
            }
            val pending = PendingIntent.getActivity(
                this,
                1001,
                unlockIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val presentation = createTextPresentation("Unlock PassForge", "Tap to unlock & autofill")
            val inline = createInlinePresentation(inlineSpec, pending, "Unlock PassForge")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val presBuilder = Presentations.Builder().setMenuPresentation(presentation)
                inline?.let { presBuilder.setInlinePresentation(it) }
                responseBuilder.setAuthentication(
                    parsed.allIds.toTypedArray(),
                    pending.intentSender,
                    presBuilder.build()
                )
            } else {
                @Suppress("DEPRECATION")
                responseBuilder.setAuthentication(
                    parsed.allIds.toTypedArray(),
                    pending.intentSender,
                    presentation
                )
            }
            callback.onSuccess(responseBuilder.build())
            return
        }

        var datasetCount = 0
        if (parsed.hasLoginFields) {
            val matches = repo.findAutofillMatches(parsed.packageName, parsed.webDomain)
            matches.take(8).forEachIndexed { idx, item ->
                val login = item.content as ItemContent.Login
                val sub = login.email.ifBlank { login.username }.ifBlank { "Login" }
                val ds = buildLoginDataset(item, login, parsed, inlineSpec, idx, sub)
                if (ds != null) {
                    responseBuilder.addDataset(ds)
                    datasetCount++
                }
            }

            // Always offer "Search PassForge..." picker dataset
            val pickerIntent = Intent(this, AutofillPickerActivity::class.java).apply {
                putExtra(AutofillPickerActivity.EXTRA_PACKAGE, parsed.packageName)
                putExtra(AutofillPickerActivity.EXTRA_DOMAIN, parsed.webDomain)
                putExtra(AutofillPickerActivity.EXTRA_USERNAME_ID, parsed.usernameId)
                putExtra(AutofillPickerActivity.EXTRA_PASSWORD_ID, parsed.passwordId)
            }
            val pendingPicker = PendingIntent.getActivity(
                this,
                2002,
                pickerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val pres = createTextPresentation("Open PassForge", "Search all logins")
            val inline = createInlinePresentation(inlineSpec, pendingPicker, "PassForge...")
            val pickerDs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val pBuilder = Presentations.Builder().setMenuPresentation(pres)
                inline?.let { pBuilder.setInlinePresentation(it) }
                Dataset.Builder(pBuilder.build()).apply {
                    parsed.allIds.forEach { setField(it, Field.Builder().build()) }
                    setAuthentication(pendingPicker.intentSender)
                }.build()
            } else {
                @Suppress("DEPRECATION")
                Dataset.Builder(pres).apply {
                    parsed.allIds.forEach { setValue(it, null) }
                    setAuthentication(pendingPicker.intentSender)
                }.build()
            }
            responseBuilder.addDataset(pickerDs)
            datasetCount++
        }

        if (parsed.hasCardFields) {
            repo.findCreditCards().take(4).forEachIndexed { idx, item ->
                val card = item.content as ItemContent.CreditCard
                val ds = buildCardDataset(item, card, parsed, inlineSpec, idx)
                if (ds != null) {
                    responseBuilder.addDataset(ds)
                    datasetCount++
                }
            }
        }

        if (parsed.hasIdentityFields) {
            repo.findIdentities().take(4).forEachIndexed { idx, item ->
                val identity = item.content as ItemContent.Identity
                val ds = buildIdentityDataset(item, identity, parsed, inlineSpec, idx)
                if (ds != null) {
                    responseBuilder.addDataset(ds)
                    datasetCount++
                }
            }
        }

        if (settings.autosavePromptEnabled && parsed.hasLoginFields && parsed.passwordId != null) {
            val saveIds = listOfNotNull(parsed.usernameId, parsed.passwordId).toTypedArray()
            val saveInfo = SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD, saveIds)
                .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
                .build()
            responseBuilder.setSaveInfo(saveInfo)
        }

        callback.onSuccess(if (datasetCount > 0) responseBuilder.build() else null)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess()
            return
        }
        val parsed = AutofillStructureParser.parse(structure)
        if (parsed.usernameValue.isBlank() && parsed.passwordValue.isBlank()) {
            callback.onSuccess()
            return
        }
        val saveIntent = Intent(this, AutoSaveActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AutoSaveActivity.EXTRA_PACKAGE, parsed.packageName)
            putExtra(AutoSaveActivity.EXTRA_DOMAIN, parsed.webDomain)
            putExtra(AutoSaveActivity.EXTRA_USERNAME, parsed.usernameValue)
            putExtra(AutoSaveActivity.EXTRA_PASSWORD, parsed.passwordValue)
        }
        startActivity(saveIntent)
        callback.onSuccess()
    }

    private fun buildLoginDataset(
        item: VaultItem,
        login: ItemContent.Login,
        parsed: ParsedAutofillFields,
        inlineSpec: android.widget.inline.InlinePresentationSpec?,
        idx: Int,
        subtitle: String
    ): Dataset? {
        val userVal = login.email.ifBlank { login.username }
        val builder = Dataset.Builder()
        val pres = createTextPresentation(item.title, subtitle)
        val pending = PendingIntent.getActivity(
            this,
            3000 + idx,
            Intent(this, AutofillPickerActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val inline = createInlinePresentation(inlineSpec, pending, "${item.title} ($subtitle)")

        var hasAnyField = false
        if (parsed.usernameId != null && userVal.isNotBlank()) {
            setField(builder, parsed.usernameId, AutofillValue.forText(userVal), pres, inline)
            hasAnyField = true
        }
        if (parsed.passwordId != null && login.password.isNotBlank()) {
            setField(builder, parsed.passwordId, AutofillValue.forText(login.password), pres, inline)
            hasAnyField = true
        }
        if (!hasAnyField) return null
        return builder.build()
    }

    private fun buildCardDataset(
        item: VaultItem,
        card: ItemContent.CreditCard,
        parsed: ParsedAutofillFields,
        inlineSpec: android.widget.inline.InlinePresentationSpec?,
        idx: Int
    ): Dataset? {
        val builder = Dataset.Builder()
        val last4 = card.number.takeLast(4)
        val pres = createTextPresentation(item.title, "•••• $last4")
        val pending = PendingIntent.getActivity(
            this,
            4000 + idx,
            Intent(this, AutofillPickerActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val inline = createInlinePresentation(inlineSpec, pending, "${item.title} ••••$last4")
        var hasAny = false
        if (parsed.cardNumberId != null && card.number.isNotBlank()) {
            setField(builder, parsed.cardNumberId, AutofillValue.forText(card.number), pres, inline)
            hasAny = true
        }
        if (parsed.cardHolderId != null && card.cardHolder.isNotBlank()) {
            setField(builder, parsed.cardHolderId, AutofillValue.forText(card.cardHolder), pres, inline)
            hasAny = true
        }
        if (parsed.cardCvvId != null && card.cvv.isNotBlank()) {
            setField(builder, parsed.cardCvvId, AutofillValue.forText(card.cvv), pres, inline)
            hasAny = true
        }
        if (parsed.cardExpiryId != null && card.expirationDate.isNotBlank()) {
            setField(builder, parsed.cardExpiryId, AutofillValue.forText(card.expirationDate), pres, inline)
            hasAny = true
        }
        val expParts = card.expirationDate.split('/', '-').map { it.trim() }
        if (parsed.cardExpMonthId != null && expParts.size >= 2 && expParts[0].isNotBlank()) {
            setField(builder, parsed.cardExpMonthId, AutofillValue.forText(expParts[0]), pres, inline)
            hasAny = true
        }
        if (parsed.cardExpYearId != null && expParts.size >= 2 && expParts[1].isNotBlank()) {
            setField(builder, parsed.cardExpYearId, AutofillValue.forText(expParts[1]), pres, inline)
            hasAny = true
        }
        return if (hasAny) builder.build() else null
    }

    private fun buildIdentityDataset(
        item: VaultItem,
        identity: ItemContent.Identity,
        parsed: ParsedAutofillFields,
        inlineSpec: android.widget.inline.InlinePresentationSpec?,
        idx: Int
    ): Dataset? {
        val builder = Dataset.Builder()
        val sub = identity.personal.fullName.ifBlank { identity.personal.email }.ifBlank { "Identity" }
        val pres = createTextPresentation(item.title, sub)
        val pending = PendingIntent.getActivity(
            this,
            5000 + idx,
            Intent(this, AutofillPickerActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val inline = createInlinePresentation(inlineSpec, pending, sub)
        var hasAny = false
        if (parsed.identityNameId != null && identity.personal.fullName.isNotBlank()) {
            setField(builder, parsed.identityNameId, AutofillValue.forText(identity.personal.fullName), pres, inline)
            hasAny = true
        }
        if (parsed.usernameId != null && identity.personal.email.isNotBlank()) {
            setField(builder, parsed.usernameId, AutofillValue.forText(identity.personal.email), pres, inline)
            hasAny = true
        }
        if (parsed.identityPhoneId != null && identity.personal.phoneNumber.isNotBlank()) {
            setField(builder, parsed.identityPhoneId, AutofillValue.forText(identity.personal.phoneNumber), pres, inline)
            hasAny = true
        }
        if (parsed.identityAddressId != null && identity.address.streetAddress.isNotBlank()) {
            setField(builder, parsed.identityAddressId, AutofillValue.forText(identity.address.streetAddress), pres, inline)
            hasAny = true
        }
        if (parsed.identityCityId != null && identity.address.city.isNotBlank()) {
            setField(builder, parsed.identityCityId, AutofillValue.forText(identity.address.city), pres, inline)
            hasAny = true
        }
        if (parsed.identityPostalId != null && identity.address.zipOrPostalCode.isNotBlank()) {
            setField(builder, parsed.identityPostalId, AutofillValue.forText(identity.address.zipOrPostalCode), pres, inline)
            hasAny = true
        }
        return if (hasAny) builder.build() else null
    }

    private fun setField(
        builder: Dataset.Builder,
        id: android.view.autofill.AutofillId,
        value: AutofillValue,
        pres: RemoteViews,
        inline: InlinePresentation?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val pBuilder = Presentations.Builder().setMenuPresentation(pres)
            inline?.let { pBuilder.setInlinePresentation(it) }
            builder.setField(
                id,
                Field.Builder().setValue(value).setPresentations(pBuilder.build()).build()
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setValue(id, value, pres)
        }
    }

    private fun createTextPresentation(title: String, subtitle: String): RemoteViews =
        RemoteViews(packageName, android.R.layout.simple_list_item_2).apply {
            setTextViewText(android.R.id.text1, title)
            setTextViewText(android.R.id.text2, subtitle)
        }

    @SuppressLint("RestrictedApi")
    private fun createInlinePresentation(
        spec: android.widget.inline.InlinePresentationSpec?,
        pendingIntent: PendingIntent,
        label: String
    ): InlinePresentation? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || spec == null) return null
        return runCatching {
            if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
            val slice = InlineSuggestionUi.newContentBuilder(pendingIntent)
                .setTitle(label)
                .build()
                .slice
            InlinePresentation(slice, spec, false)
        }.getOrNull()
    }
}
