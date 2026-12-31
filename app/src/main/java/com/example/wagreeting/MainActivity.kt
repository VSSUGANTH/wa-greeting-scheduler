package com.example.wagreeting

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GreetingQueue.ensureNotificationChannel(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SchedulerScreen(activity = this)
                }
            }
        }
    }
}

@Composable
fun SchedulerScreen(activity: ComponentActivity) {
    val context = LocalContext.current

    var message by remember { mutableStateOf(GreetingQueue.loadMessage(context)) }
    var contacts by remember { mutableStateOf(GreetingQueue.loadContacts(context)) }
    val initialMillis = remember {
        val saved = GreetingQueue.loadTime(context)
        if (saved > System.currentTimeMillis()) saved
        else Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val calendar = remember { Calendar.getInstance().apply { timeInMillis = initialMillis } }
    var scheduledMillis by remember { mutableStateOf(initialMillis) }
    var dateTimeText by remember {
        mutableStateOf(SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(initialMillis)))
    }

    var accessibilityOk by remember { mutableStateOf(GreetingQueue.isAccessibilityEnabled(context)) }
    var exactAlarmOk by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
            } else true
        )
    }
    var notifOk by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    var showManualDialog by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualPhone by remember { mutableStateOf("") }
    var showDisclosureDialog by remember { mutableStateOf(false) }

    fun refreshStatus() {
        accessibilityOk = GreetingQueue.isAccessibilityEnabled(context)
        exactAlarmOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else true
        notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        contacts = GreetingQueue.loadContacts(context)
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshStatus()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    fun persist() {
        GreetingQueue.saveDraft(context, message, contacts, scheduledMillis)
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
                    val normalized = GreetingQueue.normalizePhone(number)
                    if (contacts.none { GreetingQueue.normalizePhone(it.phone) == normalized }) {
                        contacts = contacts + SelectedContact(name, number)
                        persist()
                    }
                }
            }
        } catch (_: Exception) {
            Toast.makeText(context, "Could not read selected number", Toast.LENGTH_SHORT).show()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifOk = granted
    }

    if (showDisclosureDialog) {
        AlertDialog(
            onDismissRequest = { showDisclosureDialog = false },
            title = { Text("Accessibility Permission") },
            text = {
                Text(
                    "WA Greeting Scheduler uses Accessibility Service ONLY to tap the Send button inside WhatsApp / WhatsApp Business when your scheduled timer fires.\n\nNo messages, contacts, or personal data are read, stored, or sent off your device."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosureDialog = false
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showDisclosureDialog = false }) { Text("Cancel") }
            }
        )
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
                    val clean = GreetingQueue.normalizePhone(manualPhone)
                    if (clean.length < 10) {
                        Toast.makeText(context, "Enter a valid phone number", Toast.LENGTH_SHORT).show()
                    } else {
                        if (contacts.none { GreetingQueue.normalizePhone(it.phone) == clean }) {
                            contacts = contacts + SelectedContact(manualName.ifBlank { manualPhone }, manualPhone)
                            persist()
                        }
                        manualName = ""
                        manualPhone = ""
                        showManualDialog = false
                    }
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }

    fun triggerSchedule(targetMillis: Long, label: String) {
        if (contacts.isEmpty()) {
            Toast.makeText(context, "Add at least one contact first", Toast.LENGTH_SHORT).show()
            return
        }
        if (!accessibilityOk) {
            Toast.makeText(context, "Enable Accessibility Service first", Toast.LENGTH_LONG).show()
            showDisclosureDialog = true
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifOk) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val ok = GreetingQueue.scheduleMainAlarm(context, targetMillis, contacts, message)
        if (!ok) {
            Toast.makeText(context, "Allow 'Alarms & reminders', then tap Schedule again", Toast.LENGTH_LONG).show()
            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        } else {
            contacts = GreetingQueue.loadContacts(context)
            Toast.makeText(context, label, Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("WA Greeting Scheduler v3.0", style = MaterialTheme.typography.titleLarge)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Accessibility (Zero-Tap): ${if (accessibilityOk) "READY" else "OFF"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (accessibilityOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(
                    "Exact Alarms: ${if (exactAlarmOk) "READY" else "NEEDED"}  |  Notifications: ${if (notifOk) "READY" else "NEEDED"}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Tip: Keep screen unlocked at the scheduled time for hands-free sending.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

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
            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                items(contacts, key = { GreetingQueue.normalizePhone(it.phone) }) { contact ->
                    val norm = GreetingQueue.normalizePhone(contact.phone)
                    ListItem(
                        headlineContent = { Text(contact.name) },
                        supportingContent = { Text("${contact.phone}  •  ${contact.status}") },
                        trailingContent = {
                            TextButton(onClick = {
                                contacts = contacts.filterNot { GreetingQueue.normalizePhone(it.phone) == norm }
                                persist()
                            }) { Text("X") }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { showDisclosureDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (accessibilityOk) "Accessibility OK" else "1. Enable Service")
            }
            OutlinedButton(
                onClick = {
                    GreetingQueue.cancelAll(context)
                    Toast.makeText(context, "Scheduled alarm cancelled", Toast.LENGTH_SHORT).show()
                }
            ) {
                Text("Cancel")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    triggerSchedule(
                        System.currentTimeMillis() + 10_000L,
                        "Test firing in 10 seconds! Stay unlocked."
                    )
                }
            ) {
                Text("Test 10s")
            }
            Button(
                onClick = {
                    if (scheduledMillis <= System.currentTimeMillis()) {
                        Toast.makeText(context, "Pick a future date & time", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    triggerSchedule(
                        scheduledMillis,
                        "Zero-tap greeting scheduled for $dateTimeText"
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("2. Schedule (${contacts.size})")
            }
        }
    }
}
