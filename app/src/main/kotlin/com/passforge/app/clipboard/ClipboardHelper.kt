package com.passforge.app.clipboard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle

class ClearClipboardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}

object ClipboardHelper {
    private const val REQUEST_CODE = 4401

    fun copy(
        context: Context,
        label: String,
        text: String,
        isSensitive: Boolean = true,
        clearAfterSeconds: Int = 60
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setPrimaryClip(clip)

        if (isSensitive && clearAfterSeconds > 0) {
            scheduleClear(context, clearAfterSeconds)
        } else {
            cancelScheduledClear(context)
        }
    }

    private fun pendingClearIntent(context: Context): PendingIntent {
        val intent = Intent(context, ClearClipboardReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleClear(context: Context, delaySeconds: Int) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = System.currentTimeMillis() + delaySeconds * 1000L
        alarm.set(AlarmManager.RTC, triggerAt, pendingClearIntent(context))
    }

    private fun cancelScheduledClear(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarm.cancel(pendingClearIntent(context))
    }
}
