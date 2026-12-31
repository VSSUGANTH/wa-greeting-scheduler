package com.example.wagreeting

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.net.URLEncoder

object GreetingHelper {
    const val CHANNEL_ID = "wa_greeting_reminders"
    const val PREFS_NAME = "wa_greeting_prefs"
    const val KEY_MESSAGE = "message"
    const val KEY_CONTACTS = "contacts"
    const val KEY_SENT = "sent_phones"
    const val KEY_TIME = "scheduled_time"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Scheduled Greeting Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts you when it is time to send your scheduled WhatsApp greetings"
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun normalizePhone(rawPhone: String): String {
        val digits = rawPhone.replace(Regex("[^0-9]"), "")
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.substring(1)}"
            else -> digits
        }
    }

    fun buildWhatsAppIntent(context: Context, rawPhone: String, message: String): Intent {
        val fullPhone = normalizePhone(rawPhone)
        val encodedMsg = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$fullPhone&text=$encodedMsg")

        val pm = context.packageManager
        val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in packages) {
            val candidate = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (candidate.resolveActivity(pm) != null) {
                return candidate
            }
        }
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        GreetingHelper.ensureNotificationChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        val phones = intent.getStringArrayListExtra("phones") ?: return
        val message = intent.getStringExtra("message") ?: return

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            1999,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = NotificationCompat.Builder(context, GreetingHelper.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Time to send ${phones.size} greeting(s)!")
            .setContentText("Tap to open your 1-tap WhatsApp Send Queue")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent)
            .build()
        manager.notify(1999, summary)

        phones.forEachIndexed { index, phone ->
            if (index >= 20) return@forEachIndexed
            val displayName = names.getOrNull(index)?.ifBlank { phone } ?: phone
            val waIntent = GreetingHelper.buildWhatsAppIntent(context, phone, message)
            val waPendingIntent = PendingIntent.getActivity(
                context,
                2000 + index,
                waIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, GreetingHelper.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("Send to $displayName")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(waPendingIntent)
                .addAction(android.R.drawable.ic_menu_send, "Open in WhatsApp", waPendingIntent)
                .build()

            manager.notify(2000 + index, notification)
        }
    }
}
