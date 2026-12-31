package com.example.wagreeting

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.URLEncoder

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val phones = intent.getStringArrayListExtra("phones") ?: return
        val message = intent.getStringExtra("message") ?: return

        val handler = Handler(Looper.getMainLooper())
        phones.forEachIndexed { index, rawPhone ->
            handler.postDelayed({
                val cleanPhone = rawPhone.replace(Regex("[^0-9]"), "")
                val fullPhone = if (cleanPhone.length == 10) "91$cleanPhone" else cleanPhone
                val encodedMsg = URLEncoder.encode(message, "UTF-8")

                WhatsAppAccessibilityService.isAutoSendArmed = true

                val waIntent = Intent(Intent.ACTION_VIEW).apply {
                    data = Uri.parse("https://api.whatsapp.com/send?phone=$fullPhone&text=$encodedMsg")
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(waIntent)
                } catch (e: Exception) {
                    WhatsAppAccessibilityService.isAutoSendArmed = false
                    Toast.makeText(context, "WhatsApp not found", Toast.LENGTH_SHORT).show()
                }
            }, index * 5000L)
        }
    }
}
