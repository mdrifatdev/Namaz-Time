package com.mdrifatdev.namaztime

import android.Manifest
import android.content.Context
import android.media.MediaPlayer
import android.os.Build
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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
    val saveMutex = remember { Mutex() }

    LaunchedEffect(Unit) {
        val loaded = runCatching { SettingsStore.load(context) }.getOrElse { defaultAppSettings() }
        settings = loaded
        kotlinx.coroutines.withContext(Dispatchers.IO) { ReminderScheduler.reschedule(context, loaded) }
    }
    LaunchedEffect(settings?.live) {
        if (settings?.live != true) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(30_000)
            now = LocalDateTime.now()
        }
    }
    val s = settings ?: return
    val today = now.toLocalDate()
    val zoneId = java.time.ZoneId.systemDefault().id
    val waqt = remember(s.district, today, zoneId) { calculateWaqt(s, today) }
    val forbidden = remember(s.district, today, zoneId) { calculateForbiddenTimes(s, today) }
    val save: (AppSettings) -> Unit = { updated ->
        settings = updated
        scope.launch(Dispatchers.IO) {
            saveMutex.withLock {
                SettingsStore.save(context, updated)
                ReminderScheduler.reschedule(context, updated)
            }
        }
    }

    NamazTheme(s.theme) {
        if (showSettings) SettingsSheet(context, s, onDismiss = { showSettings = false }, onSave = save)
        val current = waqt.firstOrNull { isWaqtActive(it, now.toLocalTime()) }
        val next = waqt.firstOrNull { it.start.isAfter(now.toLocalTime()) } ?: waqt.first()
        val nextStart = if (next.start.isAfter(now.toLocalTime())) next.start else next.start.plusHours(24)
        val diff = Duration.between(now.toLocalTime(), nextStart)
        val progress = current?.let { progressBetween(it.start, it.end, now.toLocalTime()) } ?: 0f
        val currentReminder = current?.let { s.reminders[it.prayer] }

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
                        WaqtColumn(Modifier.weight(0.95f), waqt, forbidden, current, currentReminder, next, diff, progress, s.format, now)
                        ReminderColumn(context, Modifier.weight(1.05f), s, save)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
                    ) {
                        item { CurrentPrayerCard(current, currentReminder, s.format, now.toLocalTime(), progress, Modifier.fillMaxWidth()) }
                        item { CountdownCard(next.prayer, next.start, diff, progress, s.format, Modifier.fillMaxWidth()) }
                        item { SectionTitle("Today’s Waqt") }
                        items(waqt) { WaqtRow(it, s.format, current?.prayer, now.toLocalTime()) }
                        item { ForbiddenTimesCard(forbidden, s.format) }
                        item { HijriCard(today) }
                        item { SectionTitle("Prayer reminders") }
                        items(Prayer.values().toList()) { p -> PrayerRow(context, p, s, s.format, save) }
                        item { LiveNotificationCard(s.live) { save(s.copy(live = it)) } }
                        item { FooterNote() }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaqtColumn(
    modifier: Modifier,
    waqt: List<Waqt>,
    forbidden: List<ForbiddenTime>,
    current: Waqt?,
    currentReminder: Reminder?,
    next: Waqt,
    diff: Duration,
    progress: Float,
    format: String,
    now: LocalDateTime
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { CurrentPrayerCard(current, currentReminder, format, now.toLocalTime(), progress, Modifier.fillMaxWidth()) }
        item { CountdownCard(next.prayer, next.start, diff, progress, format, Modifier.fillMaxWidth()) }
        item { SectionTitle("Today’s Waqt") }
        items(waqt) { WaqtRow(it, format, current?.prayer, now.toLocalTime()) }
        item { ForbiddenTimesCard(forbidden, format) }
        item { HijriCard(now.toLocalDate()) }
    }
}

@Composable
private fun ReminderColumn(context: Context, modifier: Modifier, settings: AppSettings, save: (AppSettings) -> Unit) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { SectionTitle("Prayer reminders") }
        items(Prayer.values().toList()) { p -> PrayerRow(context, p, settings, settings.format, save) }
        item { LiveNotificationCard(settings.live) { save(settings.copy(live = it)) } }
        item { FooterNote() }
    }
}

@Composable
fun NamazTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    val fallback = if (dark) darkColorScheme(
        primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFF12101A), surfaceContainer = Color(0xFF211F2B)
    ) else lightColorScheme(
        primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFFFFFBF5), surfaceContainer = Color(0xFFF1EEE6)
    )
    val scheme = if (mode == "system" && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(androidx.compose.ui.platform.LocalContext.current) else dynamicLightColorScheme(androidx.compose.ui.platform.LocalContext.current)
    } else fallback
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
fun CountdownCard(prayer: Prayer, start: LocalTime, diff: Duration, progress: Float, format: String, modifier: Modifier) {
    val shape = RoundedCornerShape(topStart = 36.dp, topEnd = 18.dp, bottomEnd = 36.dp, bottomStart = 18.dp)
    Card(modifier = modifier, shape = shape, colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF087C6D), Color(0xFFC9A227)))).padding(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("NEXT PRAYER", color = Color.White, style = MaterialTheme.typography.labelLarge, letterSpacing = 2.sp)
                        Text(prayer.title, color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text("Starts at ${timeLabel(start, format)}", color = Color.White.copy(alpha = .88f), style = MaterialTheme.typography.bodyLarge)
                    }
                    CircularProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = Color.White, trackColor = Color.White.copy(alpha = .25f), strokeWidth = 7.dp, modifier = Modifier.size(62.dp))
                }
                Text("in ${diff.toHours()}h ${diff.toMinutes() % 60}m", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = Color.White, trackColor = Color.White.copy(alpha = .25f), modifier = Modifier.fillMaxWidth().height(8.dp))
                Text("${(progress * 100).toInt()}% of the current waqt elapsed", color = Color.White.copy(alpha = .86f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun CurrentPrayerCard(current: Waqt?, reminder: Reminder?, format: String, now: LocalTime, progress: Float, modifier: Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (current == null) Icons.Default.Schedule else prayerIcon(current.prayer), "Current prayer", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("NOW PRAYER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.5.sp)
                Text(current?.prayer?.title ?: "No active waqt", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(7.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .18f))
                Text(
                    when {
                        current == null -> "Waiting for the next waqt"
                        reminder == null || !reminder.enabled -> "Reminder off"
                        else -> "Reminder in ${minutesUntilReminder(now, reminder.time)} min"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            if (current != null) Text(
                timeLabel(if (reminder?.enabled == true) reminder.time else current.start, format),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Top)
            )
        }
    }
}

private fun prayerIcon(prayer: Prayer): ImageVector = when (prayer) {
    Prayer.Fajr -> Icons.Default.Nightlight
    Prayer.Dhuhr -> Icons.Default.WbSunny
    Prayer.Asr -> Icons.Default.Cloud
    Prayer.Maghrib -> Icons.Default.WbTwilight
    Prayer.Isha -> Icons.Default.DarkMode
}

@Composable
fun WaqtRow(w: Waqt, format: String, current: Prayer?, now: LocalTime) {
    val active = current == w.prayer
    val passed = isWaqtPassed(w, now)
    val container = when { active -> MaterialTheme.colorScheme.primaryContainer; passed -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .58f); else -> MaterialTheme.colorScheme.surfaceContainerLow }
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = container), border = if (active) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(prayerIcon(w.prayer), w.prayer.title, tint = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f) else MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(w.prayer.title, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold, modifier = Modifier.weight(1f), color = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .62f) else MaterialTheme.colorScheme.onSurface)
            Text("${timeLabel(w.start, format)} – ${timeLabel(w.end, format)}", style = MaterialTheme.typography.labelLarge, color = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .62f) else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun PrayerRow(context: Context, prayer: Prayer, settings: AppSettings, format: String, onSave: (AppSettings) -> Unit) {
    val reminder = settings.reminders[prayer] ?: return
    var expanded by remember(prayer) { mutableStateOf(false) }
    var customOffsetDialog by remember { mutableStateOf(false) }
    var customOffsetText by remember(reminder.offset) { mutableStateOf(reminder.offset.toString()) }
    Card(onClick = { expanded = !expanded }, shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(prayerIcon(prayer), prayer.title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(8.dp).size(24.dp))
                Column(Modifier.weight(1f)) { Text(prayer.title, fontWeight = FontWeight.Bold); Text(if (reminder.enabled) "${if (reminder.offset == 0) "At prayer time" else "${reminder.offset} min before"}" else "Reminder off", style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { android.app.TimePickerDialog(context, android.app.TimePickerDialog.OnTimeSetListener { _, h, m -> onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(time = LocalTime.of(h, m))))) }, reminder.time.hour, reminder.time.minute, format != "12").show() }) { Text(timeLabel(reminder.time, format), fontWeight = FontWeight.Bold) }
                Switch(checked = reminder.enabled, onCheckedChange = { onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(enabled = it)))) })
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, "Expand reminder options")
            }
            if (expanded) {
                Text("Custom reminder time", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Notify before", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { menu = true }) { Text(if (reminder.offset == 0) "At time" else "${reminder.offset} min") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            listOf(0, 5, 10, 20, 30).forEach { offset ->
                                DropdownMenuItem(text = { Text(if (offset == 0) "At prayer time" else "$offset minutes before") }, onClick = { menu = false; onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(offset = offset)))) })
                            }
                            DropdownMenuItem(text = { Text("Custom…") }, onClick = { menu = false; customOffsetText = reminder.offset.toString(); customOffsetDialog = true })
                        }
                    }
                }
            }
        }
    }
    if (customOffsetDialog) {
        AlertDialog(
            onDismissRequest = { customOffsetDialog = false },
            title = { Text("Custom reminder offset") },
            text = {
                OutlinedTextField(
                    value = customOffsetText,
                    onValueChange = { value -> if (value.all { it.isDigit() } && value.length <= 3) customOffsetText = value },
                    label = { Text("Minutes before prayer") },
                    supportingText = { Text("Enter a value from 0 to 120") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    customOffsetText.toIntOrNull()?.takeIf { it in 0..120 }?.let { offset ->
                        onSave(settings.copy(reminders = settings.reminders + (prayer to reminder.copy(offset = offset))))
                        customOffsetDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { customOffsetDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ForbiddenTimesCard(times: List<ForbiddenTime>, format: String) {
    val forbiddenRed = Color(0xFFD32F2F)
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE5E2)), border = androidx.compose.foundation.BorderStroke(2.dp, forbiddenRed)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Forbidden times", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = forbiddenRed)
            Text("Avoid voluntary prayer during these solar times (calculated offline).", style = MaterialTheme.typography.bodySmall, color = Color(0xFF7F1D1D))
            times.forEach { Text("${it.title}: ${timeLabel(it.time, format)}", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF991B1B), fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun HijriCard(date: java.time.LocalDate) {
    val hijri = approximateHijri(date)
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CalendarMonth, "Hijri date", tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column { Text("Hijri date", style = MaterialTheme.typography.labelMedium); Text("${hijri.day} ${hijri.monthName} ${hijri.year} AH", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun LiveNotificationCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Notifications, "Live notification")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("Live countdown refresh", fontWeight = FontWeight.Bold); Text("Keep prayer times updated while the app is open") }
            Switch(enabled, onChange)
        }
    }
}

@Composable fun FooterNote() { Text("Manual reminders stay separate from calculated Waqt times.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(context: Context, settings: AppSettings, onDismiss: () -> Unit, onSave: (AppSettings) -> Unit) {
    val soundOptions = listOf("chime" to "Chime", "bell" to "Bell", "tone" to "Tone", "reminder" to "Long reminder")
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { previewPlayer?.release(); previewPlayer = null } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            SettingsGroup("Appearance") {
                Text("Theme", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (key, label) -> FilterChip(settings.theme == key, { onSave(settings.copy(theme = key)) }, label = { Text(label) }) } }
                Text("Time format", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("system" to "System", "12" to "12-hour", "24" to "24-hour").forEach { (key, label) -> FilterChip(settings.format == key, { onSave(settings.copy(format = key)) }, label = { Text(label) }) } }
            }
            SettingsGroup("Location") {
                Text("District used for Karachi/Hanafi calculation", style = MaterialTheme.typography.bodySmall)
                var districtMenu by remember { mutableStateOf(false) }
                Box { OutlinedButton(onClick = { districtMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(settings.district, modifier = Modifier.weight(1f)); Icon(Icons.Default.ExpandMore, "Choose district") }; DropdownMenu(districtMenu, { districtMenu = false }) { Districts.all.keys.sorted().forEach { district -> DropdownMenuItem(text = { Text(district) }, onClick = { districtMenu = false; onSave(settings.copy(district = district)) }) } } }
            }
            SettingsGroup("Notifications") {
                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Live countdown refresh", fontWeight = FontWeight.SemiBold); Text("Update the countdown while the app is open", style = MaterialTheme.typography.bodySmall) }; Switch(settings.live, { onSave(settings.copy(live = it)) }) }
                Text("Sound", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    soundOptions.forEach { (key, label) ->
                        FilterChip(settings.soundStyle == key, {
                            onSave(settings.copy(soundStyle = key))
                            previewPlayer?.release()
                            previewPlayer = MediaPlayer.create(context, previewSoundResource(key))
                            previewPlayer?.setOnCompletionListener { it.release(); previewPlayer = null }
                            previewPlayer?.start()
                        }, label = { Text(label) })
                    }
                }
                Text("Tap a sound to preview it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Changes save automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

private fun previewSoundResource(style: String): Int = when (style) {
    "bell" -> R.raw.prayer_bell_26
    "tone" -> R.raw.prayer_tone_26
    "reminder" -> R.raw.prayer_reminder_long
    else -> R.raw.prayer_bell_15
}

private fun progressBetween(start: LocalTime, end: LocalTime, now: LocalTime): Float {
    val total = cyclicMinutes(start, end).coerceAtLeast(1)
    val elapsed = cyclicMinutes(start, now).coerceIn(0, total)
    return elapsed.toFloat() / total.toFloat()
}

private fun minutesUntilReminder(now: LocalTime, reminder: LocalTime): Long =
    Duration.between(now, reminder).toMinutes().coerceAtLeast(0)

private fun cyclicMinutes(start: LocalTime, end: LocalTime): Long {
    var minutes = Duration.between(start, end).toMinutes()
    if (minutes < 0) minutes += 24 * 60
    return minutes
}

private fun isWaqtActive(waqt: Waqt, now: LocalTime): Boolean {
    return if (waqt.end.isAfter(waqt.start)) {
        !now.isBefore(waqt.start) && now.isBefore(waqt.end)
    } else {
        !now.isBefore(waqt.start) || now.isBefore(waqt.end)
    }
}

private fun isWaqtPassed(waqt: Waqt, now: LocalTime): Boolean {
    return if (waqt.end.isAfter(waqt.start)) now >= waqt.end else now >= waqt.end && now < waqt.start
}

private fun timeLabel(time: LocalTime, format: String): String = if (format == "12") time.format(DateTimeFormatter.ofPattern("h:mm a")) else time.format(DateTimeFormatter.ofPattern("HH:mm"))
