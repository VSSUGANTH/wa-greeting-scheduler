package com.example.wagreeting

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        try {
            when (intent.action) {
                GreetingQueue.ACTION_TRIGGER -> {
                    GreetingQueue.startQueue(context)
                }
                GreetingQueue.ACTION_NEXT -> {
                    GreetingQueue.wakeScreenBriefly(context)
                    GreetingQueue.launchCurrentContact(context)
                }
                GreetingQueue.ACTION_WATCHDOG -> {
                    val seq = intent.getIntExtra("seq", -1)
                    GreetingQueue.markCurrentAndScheduleNext(context, "Skipped (Timed out)", seq)
                }
            }
        } finally {
            pendingResult.finish()
        }
    }
}
