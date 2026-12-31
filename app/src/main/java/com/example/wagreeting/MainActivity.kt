package com.example.wagreeting

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

data class SelectedContact(val name: String, val phone: String)

private fun saveState(
    context: Context,
    message: String,
    contacts: List<SelectedContact>,
    sentPhones: Set<String>,
    scheduledMillis: Long
) {
    val arr = JSONArray()
    contacts.forEach { c ->
        arr.put(JSONObject().apply {
            put("name", c.name)
            put("phone", c.phone)
        })
    }
    val prefs = context.getSharedPreferences(GreetingHelper.PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit()
        .putString(GreetingHelper.KEY_MESSAGE, message)
        .putString(GreetingHelper.KEY_CONTACTS, arr.toString())
        .putStringSet(GreetingHelper.KEY_SENT, sentPhones)
        .putLong(GreetingHelper.KEY_TIME, scheduledMillis)
        .apply()
}

private fun loadContacts(context: Context): List<SelectedContact> {
    val prefs = context.getSharedPreferences(GreetingHelper.PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(GreetingHelper.KEY_CONTACTS, null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(SelectedContact(obj.optString("name"), obj.optString("phone")))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GreetingHelper.ensureNotificationChannel(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SchedulerScreen()
                }
            }
        }
    }
}

@Composable
fun SchedulerScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(GreetingHelper.PREFS_NAME, Context.MODE_PRIVATE) }

    var message by remember {
        mutableStateOf(
            prefs.getString(GreetingHelper.KEY_MESSAGE, null)
                ?: "Wishing you a very Happy New Year 2027! May this year bring you health, happiness, and success."
        )
    }
    var contacts by remember { mutableStateOf(loadContacts(context)) }
    var sentPhones by remember {
        mutableStateOf(prefs.getStringSet(GreetingHelper.KEY_SENT, emptySet())?.toSet() ?: emptySet())
    }
    val initialMillis = remember {
        val saved = prefs.getLong(GreetingHelper.KEY_TIME, 0L)
        if (saved > System.currentTimeMillis()) saved
        else Calendar.getInstance().apply { set(2027, Calendar.JANUARY, 1, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    }
    val calendar = remember { Calendar.getInstance().apply { timeInMillis = initialMillis } }
    var scheduledMillis by remember { mutableStateOf(initialMillis) }
    var dateTimeText by remember {
        mutableStateOf(SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(initialMillis)))
    }
    var showManualDialog by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualPhone by remember { mutableStateOf("") }

    fun persist() {
        saveState(context, message, contacts, sentPhones, scheduledMillis)
    }

    val phonePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0) ?: "Contact"
                    val number = cursor.getString(1) ?: return@use
                    val normalized = GreetingHelper.normalizePhone(number)
                    if (contacts.none { GreetingHelper.normalizePhone(it.phone) == normalized }) {
                        contacts = contacts + SelectedContact(name, number)
                        persist()
                    }
                }
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Could not read selected number", Toast.LENGTH_SHORT).show()
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        scheduleExactGreeting(context, scheduledMillis, contacts, message)
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Add Phone Number") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = manualPhone,
                        onValueChange = { manualPhone = it },
                        label = { Text("Phone (10 digits or with country code)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = GreetingHelper.normalizePhone(manualPhone)
                    if (clean.length < 10) {
                        Toast.makeText(context, "Enter a valid phone number", Toast.LENGTH_SHORT).show()
                    } else {
                        if (contacts.none { GreetingHelper.normalizePhone(it.phone) == clean }) {
                            contacts = contacts + SelectedContact(
                                manualName.ifBlank { manualPhone },
                                manualPhone
                            )
                            persist()
                        }
                        manualName = ""
                        manualPhone = ""
                        showManualDialog = false
                    }
                }) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("WA Greeting Scheduler", style = MaterialTheme.typography.titleLarge)
        Text(
            "Play Protect-safe: sends exact-time alerts so you can tap Send in WhatsApp with zero risky permissions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = message,
            onValueChange = {
                message = it
                persist()
            },
            label = { Text("Greeting Message") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, year, month, day ->
                            calendar.set(year, month, day)
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    calendar.set(Calendar.HOUR_OF_DAY, hour)
                                    calendar.set(Calendar.MINUTE, minute)
                                    calendar.set(Calendar.SECOND, 0)
                                    calendar.set(Calendar.MILLISECOND, 0)
                                    scheduledMillis = calendar.timeInMillis
                                    dateTimeText = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(calendar.time)
                                    persist()
                                },
                                calendar.get(Calendar.HOUR_OF_DAY),
                                calendar.get(Calendar.MINUTE),
                                false
                            ).show()
                        },
                        calendar.get(Calendar.YEAR),
                        calendar.get(Calendar.MONTH),
                        calendar.get(Calendar.DAY_OF_MONTH)
                    ).show()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Pick Time")
            }

            Button(
                onClick = {
                    val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                    phonePicker.launch(intent)
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("+ Contact")
            }

            OutlinedButton(onClick = { showManualDialog = true }) {
                Text("+ #")
            }
        }

        Text("Scheduled for: $dateTimeText", style = MaterialTheme.typography.bodyMedium)

        HorizontalDivider()

        if (contacts.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "No contacts added yet.\nTap \"+ Contact\" or \"+ #\" above.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(contacts, key = { GreetingHelper.normalizePhone(it.phone) }) { contact ->
                    val normalized = GreetingHelper.normalizePhone(contact.phone)
                    val isSent = sentPhones.contains(normalized)
                    ListItem(
                        headlineContent = {
                            Text(if (isSent) "${contact.name} (Opened)" else contact.name)
                        },
                        supportingContent = { Text(contact.phone) },
                        trailingContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilledTonalButton(onClick = {
                                    sentPhones = sentPhones + normalized
                                    persist()
                                    try {
                                        context.startActivity(GreetingHelper.buildWhatsAppIntent(context, contact.phone, message))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Text(if (isSent) "Again" else "Send")
                                }
                                TextButton(onClick = {
                                    contacts = contacts.filterNot { GreetingHelper.normalizePhone(it.phone) == normalized }
                                    sentPhones = sentPhones - normalized
                                    persist()
                                }) {
                                    Text("X")
                                }
                            }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }

        Button(
            onClick = {
                if (contacts.isEmpty()) {
                    Toast.makeText(context, "Add at least one contact", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (scheduledMillis <= System.currentTimeMillis()) {
                    Toast.makeText(context, "Please pick a future date & time", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                sentPhones = emptySet()
                persist()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    scheduleExactGreeting(context, scheduledMillis, contacts, message)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Schedule Reminder (${contacts.size} contacts)")
        }
    }
}

fun scheduleExactGreeting(
    context: Context,
    triggerAtMillis: Long,
    contacts: List<SelectedContact>,
    message: String
) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
        Toast.makeText(context, "Allow 'Alarms & reminders', then tap Schedule again", Toast.LENGTH_LONG).show()
        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        return
    }

    val intent = Intent(context, AlarmReceiver::class.java).apply {
        putStringArrayListExtra("names", ArrayList(contacts.map { it.name }))
        putStringArrayListExtra("phones", ArrayList(contacts.map { it.phone }))
        putExtra("message", message)
    }

    val pendingIntent = PendingIntent.getBroadcast(
        context,
        1001,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
    Toast.makeText(context, "Reminder scheduled successfully!", Toast.LENGTH_LONG).show()
}
