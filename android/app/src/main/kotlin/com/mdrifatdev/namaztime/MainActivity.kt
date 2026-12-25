package com.mdrifatdev.namaztime

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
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
    var systemIs24Hour by remember { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedPrayer by remember { mutableStateOf<Prayer?>(null) }
    val scope = rememberCoroutineScope()
    val saveMutex = remember { Mutex() }

    LaunchedEffect(Unit) {
        val loaded = runCatching { SettingsStore.load(context) }.getOrElse { defaultAppSettings() }
        settings = loaded
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            ReminderScheduler.reschedule(context, loaded)
            SilentScheduler.reschedule(context, loaded)
        }
    }
    LifecycleResumeEffect(Unit) {
        now = LocalDateTime.now()
        systemIs24Hour = DateFormat.is24HourFormat(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(settings?.live) {
        if (settings?.live != true) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(30_000)
            now = LocalDateTime.now()
        }
    }

    val s = settings ?: return
    val effectiveFormat = if (s.format == "system") {
        if (systemIs24Hour) "24" else "12"
    } else {
        s.format
    }
    val today = now.toLocalDate()
    val hijri = approximateHijri(today)
    val zoneId = java.time.ZoneId.systemDefault().id
    val waqt = remember(s.district, today, zoneId) { calculateWaqt(s, today) }
    val forbiddenTimes = remember(s.district, today, zoneId) { calculateForbiddenTimes(s, today) }
    val save: (AppSettings) -> Unit = { updated ->
        settings = updated
        scope.launch(Dispatchers.IO) {
            saveMutex.withLock {
                SettingsStore.save(context, updated)
                ReminderScheduler.reschedule(context, updated)
                SilentScheduler.reschedule(context, updated)
            }
        }
    }

    NamazTheme(s.theme) {
        val current = waqt.firstOrNull { isWaqtActive(it, now.toLocalTime()) }
        val nextPrayer = nextPrayer(waqt, now)
        val diff = Duration.between(now, nextPrayer.start)
        val currentProgress = current?.let { progressBetween(it.start, it.end, now.toLocalTime()) } ?: 0f
        val nextProgress = progressToNextPrayer(waqt, nextPrayer, now)
        val currentReminder = current?.let { s.reminders[it.prayer] }
        val forbidden = forbiddenStatus(forbiddenTimes, now.toLocalTime())

        if (showSettings) SettingsSheet(context, s, onDismiss = { showSettings = false }, onSave = save)
        selectedPrayer?.let { prayer ->
            ReminderSheet(
                context = context,
                prayer = prayer,
                reminder = s.reminders[prayer] ?: Reminder(prayer.default, 5, true),
                format = effectiveFormat,
                onDismiss = { selectedPrayer = null },
                onSave = { updated -> save(s.copy(reminders = s.reminders + (prayer to updated))); selectedPrayer = null }
            )
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("Namaz Time", fontWeight = FontWeight.Bold); Text("${s.district} · ${hijri.day} ${hijri.monthName} ${hijri.year}", style = MaterialTheme.typography.labelSmall) } },
                    actions = { IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Open settings") } }
                )
            }
        ) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
            ) {
                item { CurrentPrayerCard(current, currentReminder, effectiveFormat, now, currentProgress, Modifier.fillMaxWidth()) }
                item { NextPrayerCard(nextPrayer.waqt, diff, nextProgress, forbidden, effectiveFormat, Modifier.fillMaxWidth()) }
                item { SectionTitle("Today’s Waqt") }
                items(waqt) { w -> WaqtReminderRow(w, s.reminders[w.prayer] ?: Reminder(w.prayer.default, 5, true), effectiveFormat, current?.prayer, now.toLocalTime(), onClick = { selectedPrayer = w.prayer }) }
                item { ForbiddenTimesRow(forbiddenTimes, effectiveFormat) }
                item { FooterNote() }
            }
        }
    }
}

@Composable
fun NamazTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    val fallback = if (dark) darkColorScheme(primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFF12101A), surfaceContainer = Color(0xFF211F2B))
    else lightColorScheme(primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFFFFFBF5), surfaceContainer = Color(0xFFF1EEE6))
    val scheme = if (mode == "system" && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(androidx.compose.ui.platform.LocalContext.current) else dynamicLightColorScheme(androidx.compose.ui.platform.LocalContext.current)
    } else fallback
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

@Composable fun SectionTitle(text: String) { Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }

@Composable
fun CurrentPrayerCard(current: Waqt?, reminder: Reminder?, format: String, now: LocalDateTime, progress: Float, modifier: Modifier) {
    Card(modifier = modifier.then(if (current == null) Modifier.height(88.dp) else Modifier), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        val activeReminder = reminder?.takeIf { it.enabled }
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (current == null) Icons.Default.Schedule else prayerIcon(current.prayer), "Current prayer", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("NOW PRAYER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.5.sp)
                Text(current?.prayer?.title ?: "Between prayers", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (current == null) {
                    Text("Next prayer is shown below", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else {
                    val scheduledReminder = activeReminder?.let { scheduledReminderTime(now, it, current.prayer) }
                    val reminderSent = scheduledReminder?.let { !it.isAfter(now) } == true
                    LinearProgressIndicator(progress = { if (reminderSent) 1f else progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(7.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .18f))
                    Text(
                        when {
                            activeReminder == null -> "Reminder off"
                            else -> reminderStatus(now, scheduledReminder!!)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text("Ends ${timeLabel(current.end, format)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            if (current != null) Text(timeLabel(activeReminder?.time ?: current.start, format), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Top))
        }
    }
}

@Composable
fun NextPrayerCard(next: Waqt, diff: Duration, progress: Float, forbidden: ActiveForbidden?, format: String, modifier: Modifier) {
    val red = forbidden != null
    val shape = RoundedCornerShape(28.dp)
    val contentColor = if (red) MaterialTheme.colorScheme.onErrorContainer else Color.White
    Card(modifier = modifier.height(110.dp), shape = shape, colors = CardDefaults.cardColors(containerColor = if (red) MaterialTheme.colorScheme.errorContainer else Color.Transparent)) {
        Box(Modifier.fillMaxSize().then(if (red) Modifier else Modifier.background(Brush.linearGradient(listOf(Color(0xFF087C6D), Color(0xFF477A32), Color(0xFF725800))))).padding(horizontal = 20.dp, vertical = 12.dp)) {
            Icon(prayerIcon(next.prayer), "Next prayer", tint = contentColor, modifier = Modifier.align(Alignment.CenterStart).size(30.dp))
            Column(Modifier.fillMaxSize().padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("NEXT PRAYER", color = contentColor, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${next.prayer.title} · ${timeLabel(next.start, format)}", color = contentColor, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(formatCountdown(diff), color = contentColor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = contentColor, trackColor = contentColor.copy(alpha = .22f), modifier = Modifier.fillMaxWidth().height(6.dp))
                if (forbidden != null) Text("Forbidden time · ends ${timeLabel(forbidden.end, format)}", color = contentColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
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
fun WaqtReminderRow(w: Waqt, reminder: Reminder, format: String, current: Prayer?, now: LocalTime, onClick: () -> Unit) {
    val active = current == w.prayer
    val passed = isWaqtPassed(w, now)
    val textColor = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f) else MaterialTheme.colorScheme.onSurface
    Card(onClick = onClick, shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow), border = if (active) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(prayerIcon(w.prayer), w.prayer.title, tint = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f) else MaterialTheme.colorScheme.primary, modifier = Modifier.size(27.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(w.prayer.title, color = textColor, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold)
                Text("${timeLabel(w.start, format)} – ${timeLabel(w.end, format)}", color = textColor, style = MaterialTheme.typography.bodySmall)
                Text(
                    if (reminder.enabled) "🔔 ${timeLabel(reminder.time, format)} · ${if (reminder.offset == 0) "at time" else "${reminder.offset} min before"}" else "Reminder off",
                    color = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .75f) else textColor,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 13.sp)
                )
            }
            Icon(if (reminder.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, "Reminder settings", tint = if (reminder.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f))
            if (reminder.silentEnabled) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Filled.VolumeOff, "Silent mode enabled", tint = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.ChevronRight, "Edit reminder", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun HijriCard(date: LocalDate) {
    val hijri = approximateHijri(date)
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CalendarMonth, "Hijri date", tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column { Text("Hijri date", style = MaterialTheme.typography.labelMedium); Text("${hijri.day} ${hijri.monthName} ${hijri.year} AH", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun ForbiddenTimesRow(times: List<ForbiddenTime>, format: String) {
    var expanded by remember { mutableStateOf(false) }
    Card(onClick = { expanded = !expanded }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, "Forbidden times", tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text("Forbidden times", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            if (expanded) times.forEach { Text("${it.title}: ${timeLabel(it.time, format)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 32.dp, top = 3.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSheet(context: Context, prayer: Prayer, reminder: Reminder, format: String, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    var enabled by remember { mutableStateOf(reminder.enabled) }
    var time by remember { mutableStateOf(reminder.time) }
    var offset by remember { mutableIntStateOf(reminder.offset) }
    var silentEnabled by remember { mutableStateOf(reminder.silentEnabled) }
    val durationOptions = listOf(5, 10, 15, 20)
    var selectedDuration by remember { mutableIntStateOf(reminder.silentMinutes.takeIf { it in durationOptions } ?: 10) }
    var useCustomDuration by remember { mutableStateOf(reminder.silentMinutes !in durationOptions) }
    var customDuration by remember { mutableStateOf(reminder.silentMinutes.toString()) }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var hasDndAccess by remember { mutableStateOf(manager.isNotificationPolicyAccessGranted) }
    var needsDndAccess by remember { mutableStateOf(!hasDndAccess && reminder.silentEnabled) }
    var awaitingDndPermission by remember { mutableStateOf(false) }
    val dndSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val granted = manager.isNotificationPolicyAccessGranted
        hasDndAccess = granted
        if (granted) {
            if (awaitingDndPermission) silentEnabled = true
            needsDndAccess = false
        } else if (awaitingDndPermission || silentEnabled) {
            silentEnabled = false
            needsDndAccess = true
        }
        awaitingDndPermission = false
    }
    LifecycleResumeEffect(Unit) {
        val granted = manager.isNotificationPolicyAccessGranted
        hasDndAccess = granted
        if (granted) {
            needsDndAccess = false
        } else if (silentEnabled) {
            needsDndAccess = true
        }
        onPauseOrDispose {}
    }
    val customMinutes = customDuration.toIntOrNull()
    val silentMinutes: Int? = when {
        useCustomDuration -> customMinutes
        else -> selectedDuration
    }
    val durationIsValid = !useCustomDuration || customMinutes != null && customMinutes in 1..SilentScheduler.MAX_DURATION_MINUTES
    val canSave = durationIsValid
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${prayer.title} reminder", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Reminder on", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Switch(enabled, { enabled = it }) }
            Text("Reminder time", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = { android.app.TimePickerDialog(context, android.app.TimePickerDialog.OnTimeSetListener { _, h, m -> time = LocalTime.of(h, m) }, time.hour, time.minute, format != "12").show() }, modifier = Modifier.fillMaxWidth()) { Text(timeLabel(time, format)) }
            Text("Notify before", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 5, 10, 15, 30).forEach { value ->
                    FilterChip(offset == value, { offset = value }, label = { Text(if (value == 0) "At time" else "$value min") })
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Do Not Disturb during prayer", fontWeight = FontWeight.SemiBold)
                    Text("Temporarily limit interruptions", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = silentEnabled,
                    onCheckedChange = { checked ->
                        if (!checked) {
                            silentEnabled = false
                            needsDndAccess = false
                            awaitingDndPermission = false
                        } else {
                            val granted = manager.isNotificationPolicyAccessGranted
                            hasDndAccess = granted
                            if (granted) {
                                silentEnabled = true
                                needsDndAccess = false
                            } else {
                                needsDndAccess = true
                                awaitingDndPermission = true
                                dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            }
                        }
                    }
                )
            }
            if (needsDndAccess) {
                Text("Allow Do Not Disturb access in Settings, then turn this on again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                OutlinedButton(
                    onClick = {
                        awaitingDndPermission = true
                        dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Open DND permission settings") }
            }
            Text("Silent duration", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                durationOptions.forEach { value ->
                    FilterChip(
                        selected = !useCustomDuration && silentMinutes == value,
                        onClick = { selectedDuration = value; useCustomDuration = false; customDuration = value.toString() },
                        label = { Text("$value min") }
                    )
                }
                FilterChip(
                    selected = useCustomDuration,
                    onClick = { useCustomDuration = true },
                    label = { Text("Custom") }
                )
            }
            if (useCustomDuration) {
                OutlinedTextField(
                    value = customDuration,
                    onValueChange = { value -> if (value.length <= 4 && value.all(Char::isDigit)) customDuration = value },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Duration in minutes (1–${SilentScheduler.MAX_DURATION_MINUTES})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = !durationIsValid
                )
            }
            if (durationIsValid && silentMinutes != null) {
                Text(
                    "${timeLabel(time, format)} → ${timeLabel(time.plusMinutes(silentMinutes.toLong()), format)} silent",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = {
                    time = prayer.default
                    offset = 5
                    enabled = true
                    silentEnabled = false
                    selectedDuration = 10
                    useCustomDuration = false
                    customDuration = "10"
                    needsDndAccess = false
                    awaitingDndPermission = false
                }, modifier = Modifier.weight(1f)) { Text("Reset to default") }
                Button(
                    onClick = { onSave(Reminder(time, offset, enabled, silentEnabled, silentMinutes ?: 10)) },
                    enabled = canSave,
                    modifier = Modifier.weight(1f)
                ) { Text("Save") }
            }
        }
    }
}

@Composable
fun LiveNotificationCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Refresh, "Live countdown refresh")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("Live countdown refresh", fontWeight = FontWeight.Bold); Text("Update while the app is open", style = MaterialTheme.typography.bodySmall) }
            Switch(enabled, onChange)
        }
    }
}

@Composable fun FooterNote() { Text("Tap a waqt row to edit its reminder.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp)) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(context: Context, settings: AppSettings, onDismiss: () -> Unit, onSave: (AppSettings) -> Unit) {
    val soundOptions = listOf("chime" to "Chime", "bell" to "Bell", "tone" to "Tone", "reminder" to "Long reminder")
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { previewPlayer?.release(); previewPlayer = null } }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val scope = rememberCoroutineScope()
    var hasDndAccess by remember { mutableStateOf(manager.isNotificationPolicyAccessGranted) }
    val latestSettings by rememberUpdatedState(settings)
    val refreshDndAccess = {
        val granted = manager.isNotificationPolicyAccessGranted
        val changed = granted != hasDndAccess
        hasDndAccess = granted
        if (changed) {
            scope.launch(Dispatchers.IO) {
                SilentScheduler.reschedule(context, latestSettings)
            }
        }
    }
    val dndSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshDndAccess()
    }
    LifecycleResumeEffect(Unit) {
        refreshDndAccess()
        onPauseOrDispose {}
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Live countdown refresh", fontWeight = FontWeight.SemiBold); Text("Update while the app is open", style = MaterialTheme.typography.bodySmall) }; Switch(settings.live, { onSave(settings.copy(live = it)) }) }
                Text("Sound", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { soundOptions.forEach { (key, label) -> FilterChip(settings.soundStyle == key, { onSave(settings.copy(soundStyle = key)); previewPlayer?.release(); previewPlayer = MediaPlayer.create(context, previewSoundResource(key)); previewPlayer?.setOnCompletionListener { it.release(); previewPlayer = null }; previewPlayer?.start() }, label = { Text(label) }) } }
                Text("Tap a sound to preview it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsGroup("Permissions") {
                PermissionStatusRow(
                    title = "Do Not Disturb access",
                    enabled = hasDndAccess,
                    actionLabel = "Grant",
                    onClick = { dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                )
            }
            Text("Changes save automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold); content() } }
}

private fun previewSoundResource(style: String): Int = when (style) { "bell" -> R.raw.prayer_bell_26; "tone" -> R.raw.prayer_tone_26; "reminder" -> R.raw.prayer_reminder_long; else -> R.raw.prayer_bell_15 }

@Composable
private fun PermissionStatusRow(title: String, enabled: Boolean, actionLabel: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (enabled) Icons.Default.CheckCircle else Icons.Default.Error,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(if (enabled) "Granted" else "Disabled", color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!enabled) OutlinedButton(onClick = onClick) { Text(actionLabel) }
    }
}

data class ActiveForbidden(val title: String, val end: LocalTime)

private fun forbiddenStatus(times: List<ForbiddenTime>, now: LocalTime): ActiveForbidden? {
    times.forEach { item ->
        val (start, end) = when (item.title) { "Sunrise" -> item.time to item.time.plusMinutes(15); "Solar noon" -> item.time.minusMinutes(5) to item.time.plusMinutes(5); else -> item.time.minusMinutes(15) to item.time }
        if (!now.isBefore(start) && now.isBefore(end)) return ActiveForbidden(item.title, end)
    }
    return null
}

private fun progressBetween(start: LocalTime, end: LocalTime, now: LocalTime): Float { val total = cyclicMinutes(start, end).coerceAtLeast(1); val elapsed = cyclicMinutes(start, now).coerceIn(0, total); return elapsed.toFloat() / total.toFloat() }
private fun progressToNextPrayer(waqt: List<Waqt>, next: NextPrayer, now: LocalDateTime): Float {
    if (waqt.isEmpty()) return 0f
    val nextIndex = waqt.indexOfFirst { it.prayer == next.waqt.prayer }.coerceAtLeast(0)
    val previous = waqt[(nextIndex - 1 + waqt.size) % waqt.size]
    val previousDate = if (nextIndex == 0) next.start.toLocalDate().minusDays(1) else next.start.toLocalDate()
    val previousStart = LocalDateTime.of(previousDate, previous.start)
    val total = Duration.between(previousStart, next.start).seconds.coerceAtLeast(1)
    val elapsed = Duration.between(previousStart, now).seconds.coerceIn(0, total)
    return elapsed.toFloat() / total.toFloat()
}
private fun reminderStatus(now: LocalDateTime, reminder: LocalDateTime): String {
    if (!reminder.isAfter(now)) return "Reminder sent"
    val seconds = Duration.between(now, reminder).seconds
    return if (seconds < 60) "Reminder now" else "Reminder in ${(seconds + 59) / 60} min"
}
private fun formatCountdown(duration: Duration): String {
    val totalMinutes = ((duration.seconds + 59) / 60).coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours == 0L) "in ${minutes}m" else "in ${hours}h ${minutes}m"
}
private fun cyclicMinutes(start: LocalTime, end: LocalTime): Long { var minutes = Duration.between(start, end).toMinutes(); if (minutes < 0) minutes += 24 * 60; return minutes }
private fun isWaqtActive(waqt: Waqt, now: LocalTime): Boolean = if (waqt.end.isAfter(waqt.start)) !now.isBefore(waqt.start) && now.isBefore(waqt.end) else !now.isBefore(waqt.start) || now.isBefore(waqt.end)
private fun isWaqtPassed(waqt: Waqt, now: LocalTime): Boolean =
    if (waqt.end.isAfter(waqt.start)) now >= waqt.end
    else false

private data class NextPrayer(val waqt: Waqt, val start: LocalDateTime)

private fun nextPrayer(waqt: List<Waqt>, now: LocalDateTime): NextPrayer {
    waqt.forEach { item ->
        val startToday = LocalDateTime.of(now.toLocalDate(), item.start)
        if (startToday.isAfter(now)) return NextPrayer(item, startToday)
    }
    val first = waqt.first()
    return NextPrayer(first, LocalDateTime.of(now.toLocalDate().plusDays(1), first.start))
}

private fun scheduledReminderTime(now: LocalDateTime, reminder: Reminder, prayer: Prayer?): LocalDateTime {
    var scheduled = LocalDateTime.of(now.toLocalDate(), reminder.time).minusMinutes(reminder.offset.toLong())
    if (prayer == Prayer.Isha && scheduled.isAfter(now)) scheduled = scheduled.minusDays(1)
    return scheduled
}
private fun timeLabel(time: LocalTime, format: String): String = if (format == "12") time.format(DateTimeFormatter.ofPattern("h:mm a")) else time.format(DateTimeFormatter.ofPattern("HH:mm"))
