package com.example.wagreeting

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class SelectedContact(
    val name: String,
    val phone: String,
    val status: String = "Pending"
)

object GreetingQueue {
    const val CHANNEL_ID = "wa_greeting_status"
    private const val PREFS_NAME = "wa_greeting_v3_prefs"

    private const val KEY_MESSAGE = "message"
    private const val KEY_CONTACTS = "contacts"
    private const val KEY_TIME = "scheduled_time"
    private const val KEY_QUEUE_ACTIVE = "queue_active"
    private const val KEY_QUEUE_INDEX = "queue_index"
    private const val KEY_QUEUE_MESSAGE = "queue_message"
    private const val KEY_ARMED_UNTIL = "armed_until"
    private const val KEY_ARMED_SEQ = "armed_seq"

    const val ACTION_TRIGGER = "com.example.wagreeting.ACTION_TRIGGER"
    const val ACTION_WATCHDOG = "com.example.wagreeting.ACTION_WATCHDOG"
    const val ACTION_NEXT = "com.example.wagreeting.ACTION_NEXT"

    const val REQ_MAIN_ALARM = 1001
    const val REQ_WATCHDOG = 3001
    const val REQ_NEXT = 3002

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Greeting Scheduler Status",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Shows progress and completion status for scheduled WhatsApp greetings"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun postNotification(context: Context, id: Int, title: String, text: String) {
        try {
            ensureNotificationChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                context,
                id,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(id, notif)
        } catch (_: SecurityException) {
            // Notification permission not granted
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

    fun saveDraft(
        context: Context,
        message: String,
        contacts: List<SelectedContact>,
        scheduledMillis: Long
    ) {
        val arr = JSONArray()
        contacts.forEach { c ->
            arr.put(JSONObject().apply {
                put("name", c.name)
                put("phone", c.phone)
                put("status", c.status)
            })
        }
        prefs(context).edit()
            .putString(KEY_MESSAGE, message)
            .putString(KEY_CONTACTS, arr.toString())
            .putLong(KEY_TIME, scheduledMillis)
            .apply()
    }

    fun loadMessage(context: Context): String {
        return prefs(context).getString(KEY_MESSAGE, null)
            ?: "Wishing you a very Happy New Year 2027! May this year bring you health, happiness, and success."
    }

    fun loadTime(context: Context): Long = prefs(context).getLong(KEY_TIME, 0L)

    fun loadContacts(context: Context): List<SelectedContact> {
        val raw = prefs(context).getString(KEY_CONTACTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SelectedContact(
                            name = obj.optString("name", "Contact"),
                            phone = obj.optString("phone", ""),
                            status = obj.optString("status", "Pending")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isQueueActive(context: Context): Boolean = prefs(context).getBoolean(KEY_QUEUE_ACTIVE, false)

    fun isArmed(context: Context): Boolean {
        val p = prefs(context)
        return p.getBoolean(KEY_QUEUE_ACTIVE, false) && System.currentTimeMillis() <= p.getLong(KEY_ARMED_UNTIL, 0L)
    }

    fun currentSeq(context: Context): Int = prefs(context).getInt(KEY_ARMED_SEQ, 0)

    fun disarm(context: Context) {
        prefs(context).edit().putLong(KEY_ARMED_UNTIL, 0L).commit()
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, WhatsAppAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any {
            it.equals(expected, ignoreCase = true) ||
                it.endsWith("/${WhatsAppAccessibilityService::class.java.name}", ignoreCase = true)
        }
    }

    fun buildWhatsAppIntent(context: Context, rawPhone: String, message: String): Intent {
        val fullPhone = normalizePhone(rawPhone)
        val encodedMsg = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$fullPhone&text=$encodedMsg")
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val candidate = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (candidate.resolveActivity(pm) != null) return candidate
        }
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    @Suppress("DEPRECATION")
    fun wakeScreenBriefly(context: Context) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "wagreeting:wake"
            )
            wl.acquire(10_000L)
        } catch (_: Exception) {
        }
    }

    fun scheduleMainAlarm(
        context: Context,
        triggerAtMillis: Long,
        contacts: List<SelectedContact>,
        message: String
    ): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            return false
        }
        val resetContacts = contacts.map { it.copy(status = "Pending") }
        saveDraft(context, message, resetContacts, triggerAtMillis)
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_MAIN_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        return true
    }

    private fun scheduleInternalAlarm(context: Context, action: String, reqCode: Int, delayMs: Long, seq: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
            putExtra("seq", seq)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val trigger = System.currentTimeMillis() + delayMs
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, trigger, pi)
        }
    }

    private fun cancelInternalAlarm(context: Context, action: String, reqCode: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    fun cancelAll(context: Context) {
        cancelInternalAlarm(context, ACTION_TRIGGER, REQ_MAIN_ALARM)
        cancelInternalAlarm(context, ACTION_WATCHDOG, REQ_WATCHDOG)
        cancelInternalAlarm(context, ACTION_NEXT, REQ_NEXT)
        prefs(context).edit()
            .putBoolean(KEY_QUEUE_ACTIVE, false)
            .putLong(KEY_ARMED_UNTIL, 0L)
            .commit()
    }

    fun startQueue(context: Context) {
        val contacts = loadContacts(context)
        if (contacts.isEmpty()) return
        val message = loadMessage(context)
        val nextSeq = currentSeq(context) + 1
        prefs(context).edit()
            .putBoolean(KEY_QUEUE_ACTIVE, true)
            .putInt(KEY_QUEUE_INDEX, 0)
            .putString(KEY_QUEUE_MESSAGE, message)
            .putInt(KEY_ARMED_SEQ, nextSeq)
            .commit()
        wakeScreenBriefly(context)
        launchCurrentContact(context)
    }

    fun launchCurrentContact(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_QUEUE_ACTIVE, false)) return

        val contacts = loadContacts(context).toMutableList()
        val index = p.getInt(KEY_QUEUE_INDEX, 0)
        if (index >= contacts.size) {
            finishQueue(context, contacts)
            return
        }

        val contact = contacts[index]
        val message = p.getString(KEY_QUEUE_MESSAGE, null) ?: loadMessage(context)
        val seq = p.getInt(KEY_ARMED_SEQ, 0) + 1

        p.edit()
            .putLong(KEY_ARMED_UNTIL, System.currentTimeMillis() + 20_000L)
            .putInt(KEY_ARMED_SEQ, seq)
            .commit()

        postNotification(
            context,
            4001,
            "Sending (${index + 1}/${contacts.size})...",
            "Opening WhatsApp for ${contact.name}"
        )

        scheduleInternalAlarm(context, ACTION_WATCHDOG, REQ_WATCHDOG, 15_000L, seq)

        try {
            context.startActivity(buildWhatsAppIntent(context, contact.phone, message))
        } catch (_: Exception) {
            markCurrentAndScheduleNext(context, "Skipped (No WhatsApp)", seq)
        }
    }

    fun markCurrentAndScheduleNext(context: Context, status: String, expectedSeq: Int) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_QUEUE_ACTIVE, false)) return
        if (expectedSeq != p.getInt(KEY_ARMED_SEQ, 0)) return

        cancelInternalAlarm(context, ACTION_WATCHDOG, REQ_WATCHDOG)
        p.edit().putLong(KEY_ARMED_UNTIL, 0L).commit()

        val contacts = loadContacts(context).toMutableList()
        val index = p.getInt(KEY_QUEUE_INDEX, 0)
        if (index < contacts.size) {
            contacts[index] = contacts[index].copy(status = status)
            saveDraft(context, p.getString(KEY_QUEUE_MESSAGE, null) ?: loadMessage(context), contacts, loadTime(context))
        }

        val nextIndex = index + 1
        p.edit().putInt(KEY_QUEUE_INDEX, nextIndex).commit()

        if (nextIndex >= contacts.size) {
            finishQueue(context, contacts)
        } else {
            val nextSeq = p.getInt(KEY_ARMED_SEQ, 0) + 1
            p.edit().putInt(KEY_ARMED_SEQ, nextSeq).commit()
            scheduleInternalAlarm(context, ACTION_NEXT, REQ_NEXT, 2_800L, nextSeq)
        }
    }

    private fun finishQueue(context: Context, contacts: List<SelectedContact>) {
        cancelInternalAlarm(context, ACTION_WATCHDOG, REQ_WATCHDOG)
        cancelInternalAlarm(context, ACTION_NEXT, REQ_NEXT)
        prefs(context).edit()
            .putBoolean(KEY_QUEUE_ACTIVE, false)
            .putLong(KEY_ARMED_UNTIL, 0L)
            .commit()

        val sentCount = contacts.count { it.status == "Sent" }
        val skippedCount = contacts.size - sentCount
        val summary = if (skippedCount == 0) {
            "All $sentCount greeting(s) sent automatically!"
        } else {
            "$sentCount sent, $skippedCount skipped. Tap to review."
        }
        postNotification(context, 4001, "WA Greeting Scheduler Complete", summary)
    }
}
