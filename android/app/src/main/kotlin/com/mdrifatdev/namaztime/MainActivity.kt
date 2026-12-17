package com.mdrifatdev.namaztime

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { NamazApp(this) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NamazApp(context: Context) {
    var settings by remember { mutableStateOf<AppSettings?>(null) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var showSettings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        settings = SettingsStore.load(context)
        while (true) { kotlinx.coroutines.delay(30_000); now = LocalDateTime.now() }
    }
    val s = settings ?: return
    val waqt = remember(s.district, now.toLocalDate()) { calculateWaqt(s, now.toLocalDate()) }
    val save: (AppSettings) -> Unit = { updated ->
        settings = updated
        scope.launch(Dispatchers.IO) { SettingsStore.save(context, updated); ReminderScheduler.reschedule(context, updated) }
    }

    NamazTheme(s.theme) {
        if (showSettings) SettingsSheet(s, onDismiss = { showSettings = false }, onSave = save)
        val next = s.reminders.entries.firstOrNull { it.value.enabled && it.value.time.isAfter(now.toLocalTime()) }
            ?: s.reminders.entries.firstOrNull { it.value.enabled } ?: s.reminders.entries.first()
        val nextAt = if (next.value.time.isAfter(now.toLocalTime())) next.value.time else next.value.time.plusHours(24)
        val diff = Duration.between(now.toLocalTime(), nextAt)
        val timeFormat = s.format

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("Namaz Time", fontWeight = FontWeight.Bold); Text(s.district, style = MaterialTheme.typography.labelSmall) } },
                    actions = { IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Open settings") } }
                )
            }
        ) { pad ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(pad)) {
                val wide = maxWidth >= 700.dp
                if (wide) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        LazyColumn(Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
                            item { CountdownCard(next.key, diff, Modifier.fillMaxWidth()) }
                            item { SectionTitle("Today’s Waqt") }
                            items(waqt) { WaqtRow(it, timeFormat) }
                        }
                        LazyColumn(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
                            item { SectionTitle("Prayer reminders") }
                            items(Prayer.values().toList()) { p -> PrayerRow(context, p, s, timeFormat, save) }
                            item { LiveNotificationCard(s.live) { save(s.copy(live = it)) } }
                            item { FooterNote() }
                        }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)) {
                        item { CountdownCard(next.key, diff, Modifier.fillMaxWidth()) }
                        item { SectionTitle("Today’s Waqt") }
                        items(waqt) { WaqtRow(it, timeFormat) }
                        item { SectionTitle("Prayer reminders") }
                        items(Prayer.values().toList()) { p -> PrayerRow(context, p, s, timeFormat, save) }
                        item { LiveNotificationCard(s.live) { save(s.copy(live = it)) } }
                        item { FooterNote() }
                    }
                }
            }
        }
    }
}

@Composable
fun NamazTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF73D5C5), secondary = Color(0xFFFFCF67), tertiary = Color(0xFFD6C2FF))
    else lightColorScheme(primary = Color(0xFF086B5F), secondary = Color(0xFF9A6900), tertiary = Color(0xFF66508C), surface = Color(0xFFFFFBF5))
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable fun SectionTitle(text: String) { Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }

@Composable
fun CountdownCard(prayer: Prayer, diff: Duration, modifier: Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF075E59), Color(0xFFD39D28)))).padding(24.dp)) {
            Column { Text("NEXT PRAYER", color = Color.White, style = MaterialTheme.typography.labelLarge, letterSpacing = 2.sp); Text(prayer.title, color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold); Spacer(Modifier.height(4.dp)); Text("in ${diff.toHours()}h ${diff.toMinutes() % 60}m", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun WaqtRow(w: Waqt, format: String) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WbTwilight, w.prayer.title, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp)); Text(w.prayer.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text("${timeLabel(w.start, format)} – ${timeLabel(w.end, format)}", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun PrayerRow(context: Context, prayer: Prayer, settings: AppSettings, format: String, onSave: (AppSettings) -> Unit) {
    val reminder = settings.reminders[prayer] ?: return
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text("Custom reminder time", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccessTime, prayer.title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(8.dp))
                Column(Modifier.weight(1f)) { Text(prayer.title, fontWeight = FontWeight.Bold); Text(if (reminder.enabled) "Reminder ${if (reminder.offset == 0) "at prayer time" else "${reminder.offset} min before"}" else "Reminder off", style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { TimePickerDialog(context, { _, h, m -> onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(time = LocalTime.of(h, m))))) }, reminder.time.hour, reminder.time.minute, format != "12").show() }) { Text(timeLabel(reminder.time, format), fontWeight = FontWeight.Bold) }
                Switch(checked = reminder.enabled, onCheckedChange = { onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(enabled = it)))) })
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 5, 10, 15, 30).forEach { offset -> FilterChip(selected = reminder.offset == offset, onClick = { onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(offset = offset)))) }, label = { Text(if (offset == 0) "At time" else "$offset min") }) }
            }
        }
    }
}

@Composable fun LiveNotificationCard(enabled: Boolean, onChange: (Boolean) -> Unit) { Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Notifications, "Live notification"); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("Live notification", fontWeight = FontWeight.Bold); Text("Show the next prayer countdown") }; Switch(enabled, onChange) } } }
@Composable fun FooterNote() { Text("Manual reminders stay separate from calculated Waqt times.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(settings: AppSettings, onDismiss: () -> Unit, onSave: (AppSettings) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Appearance", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Theme", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (key, label) -> FilterChip(settings.theme == key, { onSave(settings.copy(theme = key)) }, label = { Text(label) }) } }
            Text("Time format", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("system" to "System", "12" to "12-hour", "24" to "24-hour").forEach { (key, label) -> FilterChip(settings.format == key, { onSave(settings.copy(format = key)) }, label = { Text(label) }) } }
            HorizontalDivider()
            Text("Location", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("District used for Karachi/Hanafi Waqt calculation")
            var districtMenu by remember { mutableStateOf(false) }
            Box { OutlinedButton(onClick = { districtMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(settings.district, modifier = Modifier.weight(1f)); Icon(Icons.Default.ExpandMore, "Choose district") }; DropdownMenu(districtMenu, { districtMenu = false }) { Districts.all.keys.sorted().forEach { district -> DropdownMenuItem(text = { Text(district) }, onClick = { districtMenu = false; onSave(settings.copy(district = district)) }) } } }
            HorizontalDivider()
            Text("Notifications", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Live notification", fontWeight = FontWeight.SemiBold); Text("Keep the next-prayer countdown visible") }; Switch(settings.live, { onSave(settings.copy(live = it)) }) }
            HorizontalDivider()
            Text("Notification sound", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Choose the sound used for prayer reminders", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("chime" to "Chime", "bell" to "Bell", "tone" to "Tone", "reminder" to "Long reminder").forEach { (key, label) ->
                    FilterChip(settings.soundStyle == key, { onSave(settings.copy(soundStyle = key)) }, label = { Text(label) })
                }
            }
            Text("Changes save automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

private fun timeLabel(time: LocalTime, format: String): String = if (format == "24") time.format(DateTimeFormatter.ofPattern("HH:mm")) else if (format == "12") time.format(DateTimeFormatter.ofPattern("h:mm a")) else time.format(DateTimeFormatter.ofPattern("HH:mm"))
