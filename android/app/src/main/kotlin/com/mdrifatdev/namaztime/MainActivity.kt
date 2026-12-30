package com.mdrifatdev.namaztime

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.text.NumberFormat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val deviceLanguage = newBase.resources.configuration.locales[0].language
            .takeIf { it == "bn" } ?: "en"
        val language = newBase.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE)
            .getString(APP_LANGUAGE_KEY, deviceLanguage)
            ?.takeIf { it == "en" || it == "bn" } ?: deviceLanguage
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)
        val configuration = Configuration(newBase.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NamazApp(this) }
    }
}

private const val APP_SETUP_PREFERENCES = "namaz_setup"
private const val APP_SETUP_COMPLETE = "complete"

@Composable
private fun localized(english: String, bangla: String): String =
    if (LocalConfiguration.current.locales[0].language == "bn") bangla else english

@Composable
private fun prayerName(prayer: Prayer): String =
    prayer.localizedName(if (LocalConfiguration.current.locales[0].language == "bn") "bn" else "en")

@Composable
private fun hijriMonthName(month: Int): String {
    val english = listOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Awwal",
        "Jumada al-Thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah"
    )
    val bangla = listOf(
        "মুহাররম", "সফর", "রবিউল আউয়াল", "রবিউস সানি", "জুমাদাল উলা",
        "জুমাদাস সানি", "রজব", "শাবান", "রমজান", "শাওয়াল", "জিলকদ", "জিলহজ"
    )
    val index = (month - 1).coerceIn(0, 11)
    return localized(english[index], bangla[index])
}

private fun districtName(name: String, language: String): String = when {
    language != "bn" -> name
    name == "Dhaka" -> "ঢাকা"
    name == "Rangpur" -> "রংপুর"
    name == "Chattogram" -> "চট্টগ্রাম"
    name == "Rajshahi" -> "রাজশাহী"
    name == "Khulna" -> "খুলনা"
    name == "Sylhet" -> "সিলেট"
    name == "Barishal" -> "বরিশাল"
    name == "Mymensingh" -> "ময়মনসিংহ"
    else -> name
}

@Composable
private fun forbiddenTimeName(name: String): String = when (name) {
    "Sunrise" -> localized("Sunrise", "সূর্যোদয়")
    "Solar noon" -> localized("Solar noon", "মধ্যাহ্ন")
    "Sunset" -> localized("Sunset", "সূর্যাস্ত")
    else -> name
}

private fun localizedNumber(value: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

private fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.2f, %.2f", latitude, longitude)

private suspend fun currentCoarseLocation(context: Context): Location? =
    suspendCancellableCoroutine { continuation ->
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            continuation.resumeWith(Result.failure(SecurityException("Location permission is not granted")))
            return@suspendCancellableCoroutine
        }
        val manager = context.getSystemService(LocationManager::class.java)
        val providers = manager.getProviders(true)
        val provider = providers.firstOrNull { it == LocationManager.NETWORK_PROVIDER }
            ?: providers.firstOrNull { it == LocationManager.PASSIVE_PROVIDER }
            ?: providers.firstOrNull { it == LocationManager.GPS_PROVIDER }
        if (provider == null) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cancellation = CancellationSignal()
            continuation.invokeOnCancellation { cancellation.cancel() }
            manager.getCurrentLocation(provider, cancellation, context.mainExecutor) { location ->
                if (continuation.isActive) continuation.resume(location)
            }
            return@suspendCancellableCoroutine
        }

        val cached = listOf(provider, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .distinct()
            .filter { it in providers }
            .mapNotNull { manager.getLastKnownLocation(it) }
            .maxByOrNull { it.time }
            ?.takeIf { System.currentTimeMillis() - it.time in 0..300_000L }
        val handler = Handler(Looper.getMainLooper())
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!continuation.isActive) return
                manager.removeUpdates(this)
                handler.removeCallbacksAndMessages(null)
                continuation.resume(location)
            }

            @Deprecated("Deprecated in Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        continuation.invokeOnCancellation {
            manager.removeUpdates(listener)
            handler.removeCallbacksAndMessages(null)
        }
        try {
            manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            handler.postDelayed({
                if (!continuation.isActive) return@postDelayed
                manager.removeUpdates(listener)
                continuation.resume(cached)
            }, 15_000L)
        } catch (error: SecurityException) {
            continuation.resumeWith(Result.failure(error))
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NamazApp(context: Context) {
    var settings by remember { mutableStateOf<AppSettings?>(null) }
    var setupComplete by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var systemIs24Hour by remember { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedPrayer by remember { mutableStateOf<Prayer?>(null) }
    val scope = rememberCoroutineScope()
    val saveMutex = remember { Mutex() }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        val loaded = runCatching { SettingsStore.load(context) }.getOrElse { defaultAppSettings() }
        settings = loaded
        val setupPreferences = context.getSharedPreferences(APP_SETUP_PREFERENCES, Context.MODE_PRIVATE)
        setupComplete = if (setupPreferences.contains(APP_SETUP_COMPLETE)) {
            setupPreferences.getBoolean(APP_SETUP_COMPLETE, false)
        } else {
            runCatching { SettingsStore.hasSavedSettings(context) }.getOrElse { error ->
                android.util.Log.w("NamazSetup", "Could not check saved settings; showing first-run setup", error)
                false
            }.also { alreadyConfigured ->
                if (alreadyConfigured) setupPreferences.edit().putBoolean(APP_SETUP_COMPLETE, true).apply()
            }
        }
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            ensurePrayerChannels(context, loaded.language)
            ReminderScheduler.reschedule(context, loaded)
            SilentScheduler.reschedule(context, loaded)
        }
    }
    LifecycleResumeEffect(Unit) {
        now = LocalDateTime.now()
        systemIs24Hour = DateFormat.is24HourFormat(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(settings?.live, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val current = LocalDateTime.now()
                now = current
                val waitMs = if (settings?.live == true) {
                    30_000L
                } else {
                    // Even with live refresh off, roll over at midnight so today's waqt stays correct.
                    val nextMidnight = current.toLocalDate().plusDays(1).atStartOfDay()
                    Duration.between(current, nextMidnight).toMillis().coerceAtLeast(1_000L)
                }
                kotlinx.coroutines.delay(waitMs)
            }
        }
    }

    val s = settings ?: return
    if (!setupComplete) {
        NamazTheme(s.theme) {
            PermissionSetupScreen(context) {
                context.getSharedPreferences(APP_SETUP_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().putBoolean(APP_SETUP_COMPLETE, true).commit()
                setupComplete = true
            }
        }
        return
    }
    val effectiveFormat = if (systemIs24Hour) "24" else "12"
    val today = now.toLocalDate()
    val hijri = approximateHijri(today)
    val zoneId = java.time.ZoneId.systemDefault().id
    val waqt = remember(s.district, s.customLatitude, s.customLongitude, today, zoneId) { calculateWaqt(s, today) }
    val forbiddenTimes = remember(s.district, s.customLatitude, s.customLongitude, today, zoneId) { calculateForbiddenTimes(s, today) }
    val save: (AppSettings) -> Unit = { updated ->
        settings = updated
        if (updated.language != s.language) {
            context.getSharedPreferences(APP_LANGUAGE_PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(APP_LANGUAGE_KEY, updated.language).apply()
        }
        scope.launch(Dispatchers.IO) {
            saveMutex.withLock {
                SettingsStore.save(context, updated)
                ensurePrayerChannels(context, updated.language)
                ReminderScheduler.reschedule(context, updated)
                SilentScheduler.reschedule(context, updated)
            }
            if (updated.language != s.language) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    (context as? Activity)?.recreate()
                }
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
                onSave = { updated -> save(s.copy(reminders = s.reminders + (prayer to updated))) }
            )
        }

        val locationLabel = if (s.customLocationOrNull() != null) localized("My location", "আমার অবস্থান") else districtName(s.district, s.language)
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("Namaz Time", fontWeight = FontWeight.Bold); Text("$locationLabel · ${localizedNumber(hijri.day)} ${hijriMonthName(hijri.month)} ${localizedNumber(hijri.year)}", style = MaterialTheme.typography.labelSmall) } },
                    actions = { IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, localized("Open settings", "সেটিংস খুলুন")) } }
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
                item { SectionTitle(localized("Today's Waqt", "আজকের ওয়াক্ত")) }
                items(waqt) { w -> WaqtReminderRow(w, s.reminders[w.prayer] ?: Reminder(w.prayer.default, 5, true), effectiveFormat, current?.prayer, now.toLocalTime(), onClick = { selectedPrayer = w.prayer }) }
                item { ForbiddenTimesRow(forbiddenTimes, effectiveFormat) }
                item { FooterNote() }
            }
        }
    }
}

@Composable
private fun PermissionSetupScreen(context: Context, onContinue: () -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    var settingsError by remember { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val dndLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose {}
    }

    val notificationGranted = remember(refresh) {
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val locationGranted = remember(refresh) {
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val dndManager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val dndGranted = remember(refresh) { dndManager.isNotificationPolicyAccessGranted }
    val exactAlarmManager = remember(context) { context.getSystemService(android.app.AlarmManager::class.java) }
    val exactAlarmsGranted = remember(refresh) {
        Build.VERSION.SDK_INT < 31 || exactAlarmManager.canScheduleExactAlarms()
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(Icons.Default.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(42.dp))
            Text(localized("Set up Namaz Time", "নামাজ টাইম সেটআপ করুন"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                localized(
                    "Review the permissions used by reminders and prayer-time phone modes. Location and Do Not Disturb are optional.",
                    "রিমাইন্ডার ও নামাজের সময় ফোন মোডের অনুমতিগুলো দেখে নিন। অবস্থান ও ডু নট ডিস্টার্ব ঐচ্ছিক।"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SetupPermissionRow(
                localized("Notifications", "নোটিফিকেশন"),
                localized("Needed to show prayer reminders.", "নামাজের রিমাইন্ডার দেখাতে প্রয়োজন।"),
                notificationGranted,
                localized("Allow", "অনুমতি দিন")
            ) {
                if (Build.VERSION.SDK_INT >= 33) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            SetupPermissionRow(
                localized("Exact alarms", "নির্দিষ্ট সময়ের অ্যালার্ম"),
                localized("Improves reminder timing.", "রিমাইন্ডার সময়মতো পেতে সাহায্য করে।"),
                exactAlarmsGranted,
                localized("Open settings", "সেটিংস খুলুন")
            ) {
                if (Build.VERSION.SDK_INT >= 31 && !exactAlarmsGranted) {
                    settingsError = false
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(android.net.Uri.parse("package:${context.packageName}"))
                        )
                    } catch (_: android.content.ActivityNotFoundException) {
                        settingsError = true
                    }
                }
            }
            SetupPermissionRow(
                localized("Location", "অবস্থান"),
                localized("Optional; used when you choose automatic location.", "ঐচ্ছিক; স্বয়ংক্রিয় অবস্থান বাছলে ব্যবহার হবে।"),
                locationGranted,
                localized("Allow", "অনুমতি দিন")
            ) {
                locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            SetupPermissionRow(
                localized("Do Not Disturb access", "ডু নট ডিস্টার্ব অনুমতি"),
                localized("Optional; needed only for the DND prayer mode.", "ঐচ্ছিক; শুধু DND মোডের জন্য প্রয়োজন।"),
                dndGranted,
                localized("Open settings", "সেটিংস খুলুন")
            ) {
                dndLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
            if (settingsError) {
                Text(
                    localized("Could not open exact-alarm settings. You can continue; reminders will use the available alarm method.", "নির্দিষ্ট অ্যালার্ম সেটিংস খোলা যায়নি। চালিয়ে যেতে পারেন; রিমাইন্ডার উপলভ্য অ্যালার্ম পদ্ধতি ব্যবহার করবে।"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                Text(localized("Continue to app", "অ্যাপে প্রবেশ করুন"))
            }
        }
    }
}

@Composable
private fun SetupPermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    action: String,
    onClick: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (granted) localized("Ready", "প্রস্তুত") else localized("Not set", "সেট করা হয়নি"),
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (!granted) OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(action) }
        }
    }
}

@Composable
fun NamazTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    // Keep the same green/gold brand palette in every theme mode instead of mixing in dynamic colors.
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFF12101A), surfaceContainer = Color(0xFF211F2B))
    else lightColorScheme(primary = Color(0xFF2FBFA5), secondary = Color(0xFFC9A227), surface = Color(0xFFFFFBF5), surfaceContainer = Color(0xFFF1EEE6))
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

@Composable fun SectionTitle(text: String) { Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }

@Composable
fun CurrentPrayerCard(current: Waqt?, reminder: Reminder?, format: String, now: LocalDateTime, progress: Float, modifier: Modifier) {
    Card(modifier = modifier.then(if (current == null) Modifier.height(88.dp) else Modifier), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        val activeReminder = reminder?.takeIf { it.enabled }
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (current == null) Icons.Default.Schedule else prayerIcon(current.prayer), localized("Current prayer", "বর্তমান ওয়াক্ত"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(localized("NOW PRAYER", "বর্তমান ওয়াক্ত"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.5.sp)
                Text(current?.let { prayerName(it.prayer) } ?: localized("Between prayers", "দুই ওয়াক্তের মাঝে"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (current == null) {
                    Text(localized("Next prayer is shown below", "পরবর্তী নামাজ নিচে দেখানো হয়েছে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else {
                    val scheduledReminder = activeReminder?.let { scheduledReminderTime(now, it, current) }
                    val reminderSent = scheduledReminder?.let { !it.isAfter(now) } == true
                    LinearProgressIndicator(progress = { if (reminderSent) 1f else progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(7.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .18f))
                    Text(
                        when {
                            activeReminder == null -> localized("Reminder off", "রিমাইন্ডার বন্ধ")
                            !scheduledReminder!!.isAfter(now) -> localized("Reminder sent", "রিমাইন্ডার পাঠানো হয়েছে")
                            else -> {
                                val minutes = (Duration.between(now, scheduledReminder).seconds + 59) / 60
                                localized("Reminder in $minutes min", "$minutes মিনিট পরে রিমাইন্ডার")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(localized("Ends ${timeLabel(current.end, format)}", "${timeLabel(current.end, format)}-এ শেষ"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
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
            Icon(prayerIcon(next.prayer), localized("Next prayer", "পরবর্তী ওয়াক্ত"), tint = contentColor, modifier = Modifier.align(Alignment.CenterStart).size(30.dp))
            Column(Modifier.fillMaxSize().padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(localized("NEXT PRAYER", "পরবর্তী ওয়াক্ত"), color = contentColor, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.2.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${prayerName(next.prayer)} · ${timeLabel(next.start, format)}", color = contentColor, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(formatCountdown(diff, LocalConfiguration.current.locales[0].language), color = contentColor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = contentColor, trackColor = contentColor.copy(alpha = .22f), modifier = Modifier.fillMaxWidth().height(6.dp))
                if (forbidden != null) Text(localized("Forbidden time · ends ${timeLabel(forbidden.end, format)}", "নিষিদ্ধ সময় · শেষ ${timeLabel(forbidden.end, format)}"), color = contentColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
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
            Icon(prayerIcon(w.prayer), prayerName(w.prayer), tint = if (passed) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f) else MaterialTheme.colorScheme.primary, modifier = Modifier.size(27.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(prayerName(w.prayer), color = textColor, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold)
                Text(
                    "${localized("Jamaat", "জামাত")} · ${timeLabel(reminder.time, format)}",
                    color = textColor,
                    style = MaterialTheme.typography.bodySmall
                )
                Text("${timeLabel(w.start, format)} – ${timeLabel(w.end, format)}", color = textColor, style = MaterialTheme.typography.bodySmall)
            }
            Icon(if (reminder.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, localized("Reminder settings", "রিমাইন্ডার সেটিংস"), tint = if (reminder.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f))
            if (reminder.silentEnabled) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    when (reminder.quietMode) {
                        PrayerMode.DND -> Icons.Default.DoNotDisturbOn
                        PrayerMode.SILENT -> Icons.AutoMirrored.Filled.VolumeOff
                        PrayerMode.VIBRATE -> Icons.Default.Vibration
                    },
                    when (reminder.quietMode) {
                        PrayerMode.DND -> localized("Do Not Disturb enabled", "ডু নট ডিস্টার্ব চালু")
                        PrayerMode.SILENT -> localized("Silent mode enabled", "সাইলেন্ট মোড চালু")
                        PrayerMode.VIBRATE -> localized("Vibrate mode enabled", "ভাইব্রেট মোড চালু")
                    },
                    tint = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.ChevronRight, localized("Edit reminder", "রিমাইন্ডার সম্পাদনা"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ForbiddenTimesRow(times: List<ForbiddenTime>, format: String) {
    var expanded by remember { mutableStateOf(false) }
    Card(onClick = { expanded = !expanded }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, localized("Forbidden times", "নামাজের নিষিদ্ধ সময়"), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(localized("Forbidden times", "নামাজের নিষিদ্ধ সময়"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            if (expanded) times.forEach { Text("${forbiddenTimeName(it.title)}: ${timeLabel(it.time, format)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 32.dp, top = 3.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSheet(context: Context, prayer: Prayer, reminder: Reminder, format: String, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    val presetOffsets = listOf(0, 5, 10, 15, 30, 45, 60, 90, 120)
    var enabled by remember { mutableStateOf(reminder.enabled) }
    var time by remember { mutableStateOf(reminder.time) }
    var offset by remember { mutableIntStateOf(reminder.offset) }
    var useCustomOffset by remember(prayer) { mutableStateOf(reminder.offset !in presetOffsets) }
    var customOffset by remember(prayer) { mutableStateOf(if (reminder.offset !in presetOffsets) reminder.offset.toString() else "") }
    var silentEnabled by remember { mutableStateOf(reminder.silentEnabled) }
    var quietMode by remember { mutableStateOf(reminder.quietMode) }
    val durationOptions = listOf(5, 10, 15, 20)
    var selectedDuration by remember { mutableIntStateOf(reminder.silentMinutes.takeIf { it in durationOptions } ?: 10) }
    var useCustomDuration by remember { mutableStateOf(reminder.silentMinutes !in durationOptions) }
    var customDuration by remember { mutableStateOf(reminder.silentMinutes.toString()) }
    LaunchedEffect(reminder) {
        enabled = reminder.enabled
        time = reminder.time
        offset = reminder.offset
        useCustomOffset = reminder.offset !in presetOffsets
        customOffset = if (reminder.offset !in presetOffsets) reminder.offset.toString() else ""
        silentEnabled = reminder.silentEnabled
        quietMode = reminder.quietMode
        selectedDuration = reminder.silentMinutes.takeIf { it in durationOptions } ?: 10
        useCustomDuration = reminder.silentMinutes !in durationOptions
        customDuration = reminder.silentMinutes.toString()
    }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var hasDndAccess by remember { mutableStateOf(manager.isNotificationPolicyAccessGranted) }
    var needsDndAccess by remember {
        mutableStateOf(!hasDndAccess && reminder.silentEnabled && reminder.quietMode == PrayerMode.DND)
    }
    var awaitingDndPermission by remember { mutableStateOf(false) }
    var pendingDndMode by remember { mutableStateOf(false) }
    val customMinutes = customDuration.toIntOrNull()
    val silentMinutes: Int? = when {
        useCustomDuration -> customMinutes
        else -> selectedDuration
    }
    val durationIsValid = !useCustomDuration || customMinutes != null && customMinutes in 1..SilentScheduler.MAX_DURATION_MINUTES
    val customOffsetValue = customOffset.toIntOrNull()
    val customOffsetIsValid = customOffsetValue != null && customOffsetValue in 0..120
    fun persist(
        timeValue: LocalTime = time,
        offsetValue: Int = offset,
        enabledValue: Boolean = enabled,
        silentEnabledValue: Boolean = silentEnabled,
        silentMinutesValue: Int = silentMinutes ?: reminder.silentMinutes,
        quietModeValue: PrayerMode = quietMode
    ) {
        onSave(Reminder(timeValue, offsetValue, enabledValue, silentEnabledValue, silentMinutesValue, quietModeValue))
    }
    val dndSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val granted = manager.isNotificationPolicyAccessGranted
        hasDndAccess = granted
        if (granted) {
            needsDndAccess = false
            if (pendingDndMode) {
                quietMode = PrayerMode.DND
                silentEnabled = true
                persist(quietModeValue = PrayerMode.DND, silentEnabledValue = true)
            } else if (awaitingDndPermission && quietMode == PrayerMode.DND && !silentEnabled) {
                silentEnabled = true
                persist(silentEnabledValue = true)
            }
            pendingDndMode = false
        } else if (awaitingDndPermission) {
            if (pendingDndMode) {
                val fallback = reminder.quietMode.takeIf { it != PrayerMode.DND } ?: PrayerMode.SILENT
                quietMode = fallback
                needsDndAccess = false
                if (reminder.quietMode == PrayerMode.DND) persist(quietModeValue = fallback)
            } else {
                silentEnabled = false
                needsDndAccess = true
            }
            pendingDndMode = false
        }
        awaitingDndPermission = false
    }
    LifecycleResumeEffect(Unit) {
        val granted = manager.isNotificationPolicyAccessGranted
        hasDndAccess = granted
        if (granted) {
            needsDndAccess = false
        } else if (silentEnabled && quietMode == PrayerMode.DND) {
            needsDndAccess = true
        }
        onPauseOrDispose {}
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${prayerName(prayer)} ${localized("reminder", "রিমাইন্ডার")}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(localized("Reminder on", "রিমাইন্ডার চালু"), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(enabled, { enabled = it; persist(enabledValue = it) })
            }
            Text(localized("Jamaat time", "জামাতের সময়"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = {
                android.app.TimePickerDialog(context, android.app.TimePickerDialog.OnTimeSetListener { _, h, m ->
                    time = LocalTime.of(h, m)
                    persist(timeValue = time)
                }, time.hour, time.minute, format != "12").show()
            }, modifier = Modifier.fillMaxWidth()) { Text(timeLabel(time, format)) }
            Text(localized("Notify before", "আগে জানাবে"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presetOffsets.forEach { value ->
                    FilterChip(offset == value && !useCustomOffset, {
                        offset = value
                        useCustomOffset = false
                        customOffset = ""
                        persist(offsetValue = value)
                    }, label = { Text(if (value == 0) localized("At time", "ওয়াক্তে") else localized("${localizedNumber(value)} min", "${localizedNumber(value)} মিনিট")) })
                }
                FilterChip(useCustomOffset, { useCustomOffset = true; customOffset = offset.toString() }, label = { Text(localized("Custom", "নিজস্ব")) })
            }
            if (useCustomOffset) {
                OutlinedTextField(
                    value = customOffset,
                    onValueChange = { value ->
                        if (value.length <= 3 && value.all(Char::isDigit)) {
                            customOffset = value
                            val parsed = value.toIntOrNull()
                            if (parsed != null && parsed in 0..120) {
                                offset = parsed
                                persist(offsetValue = parsed)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("Minutes (0–120)", "মিনিট (০–১২০)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = customOffset.isNotEmpty() && !customOffsetIsValid
                )
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(localized("Phone mode during prayer", "নামাজের সময় ফোন মোড"), fontWeight = FontWeight.SemiBold)
                    Text(localized("Choose how your phone behaves during this prayer.", "এই নামাজের সময় ফোন কীভাবে চলবে তা বেছে নিন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = silentEnabled,
                    onCheckedChange = { checked ->
                        if (!checked) {
                            silentEnabled = false
                            needsDndAccess = false
                            awaitingDndPermission = false
                            pendingDndMode = false
                            persist(silentEnabledValue = false)
                        } else {
                            val granted = manager.isNotificationPolicyAccessGranted
                            hasDndAccess = granted
                            if (quietMode != PrayerMode.DND || granted) {
                                silentEnabled = true
                                needsDndAccess = false
                                awaitingDndPermission = false
                                pendingDndMode = false
                                persist(silentEnabledValue = true)
                            } else {
                                needsDndAccess = true
                                awaitingDndPermission = true
                                dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            }
                        }
                    }
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrayerMode.entries.forEach { mode ->
                    FilterChip(
                        selected = quietMode == mode,
                        onClick = {
                            if (mode == PrayerMode.DND && silentEnabled && !manager.isNotificationPolicyAccessGranted) {
                                pendingDndMode = true
                                needsDndAccess = true
                                awaitingDndPermission = true
                                dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            } else {
                                quietMode = mode
                                pendingDndMode = false
                                awaitingDndPermission = false
                                needsDndAccess = false
                                persist(quietModeValue = mode)
                            }
                        },
                        label = {
                            Text(
                                when (mode) {
                                    PrayerMode.DND -> localized("Do Not Disturb", "ডু নট ডিস্টার্ব")
                                    PrayerMode.SILENT -> localized("Silent", "সাইলেন্ট")
                                    PrayerMode.VIBRATE -> localized("Vibrate", "ভাইব্রেট")
                                }
                            )
                        }
                    )
                }
            }
            if (needsDndAccess) {
                Text(localized("Allow Do Not Disturb access in Settings, then turn this on again.", "সেটিংসে ডু নট ডিস্টার্ব অনুমতি দিন, তারপর আবার চালু করুন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                OutlinedButton(
                    onClick = {
                        awaitingDndPermission = true
                        dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(localized("Open DND permission settings", "DND অনুমতির সেটিংস খুলুন")) }
            }
            Text(localized("Mode duration", "মোডের সময়কাল"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                durationOptions.forEach { value ->
                    FilterChip(
                        selected = !useCustomDuration && silentMinutes == value,
                        onClick = {
                            selectedDuration = value
                            useCustomDuration = false
                            customDuration = value.toString()
                            persist(silentMinutesValue = value)
                        },
                        label = { Text(localized("${localizedNumber(value)} min", "${localizedNumber(value)} মিনিট")) }
                    )
                }
                FilterChip(
                    selected = useCustomDuration,
                    onClick = { useCustomDuration = true },
                    label = { Text(localized("Custom", "নিজস্ব")) }
                )
            }
            if (useCustomDuration) {
                OutlinedTextField(
                    value = customDuration,
                    onValueChange = {
                        value -> if (value.length <= 4 && value.all(Char::isDigit)) {
                            customDuration = value
                            val parsed = value.toIntOrNull()
                            if (parsed != null && parsed in 1..SilentScheduler.MAX_DURATION_MINUTES) {
                                persist(silentMinutesValue = parsed)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(localized("Duration in minutes (1–${SilentScheduler.MAX_DURATION_MINUTES})", "সময়কাল মিনিটে (১–${SilentScheduler.MAX_DURATION_MINUTES})")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = !durationIsValid
                )
            }
            if (durationIsValid && silentMinutes != null) {
                Text(
                    localized(
                        "${timeLabel(time, format)} → ${timeLabel(time.plusMinutes(silentMinutes.toLong()), format)} · $silentMinutes min",
                        "${timeLabel(time, format)} → ${timeLabel(time.plusMinutes(silentMinutes.toLong()), format)} · ${localizedNumber(silentMinutes)} মিনিট"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = {
                    time = prayer.default
                    offset = 5
                    enabled = true
                    silentEnabled = false
                    quietMode = PrayerMode.DND
                    selectedDuration = 10
                    useCustomDuration = false
                    customDuration = "10"
                    useCustomOffset = false
                    customOffset = ""
                    needsDndAccess = false
                    awaitingDndPermission = false
                    pendingDndMode = false
                    onSave(Reminder(prayer.default, 5, true))
                }, modifier = Modifier.fillMaxWidth()) { Text(localized("Reset to default", "ডিফল্টে ফিরুন")) }
        }
    }
}

@Composable fun FooterNote() { Text(localized("Tap a waqt row to edit its reminder.", "রিমাইন্ডার সম্পাদনা করতে ওয়াক্তে ট্যাপ করুন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(context: Context, settings: AppSettings, onDismiss: () -> Unit, onSave: (AppSettings) -> Unit) {
    val soundOptions = listOf("chime", "bell", "tone", "reminder")
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { previewPlayer?.release(); previewPlayer = null } }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val alarmManager = remember(context) { context.getSystemService(AlarmManager::class.java) }
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    val scope = rememberCoroutineScope()
    val isBatteryUnrestricted: () -> Boolean = { powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true }
    var batteryUnrestricted by remember { mutableStateOf(isBatteryUnrestricted()) }
    var hasDndAccess by remember { mutableStateOf(manager.isNotificationPolicyAccessGranted) }
    val canScheduleExactAlarms: () -> Boolean = { Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms() }
    var hasExactAlarmAccess by remember { mutableStateOf(canScheduleExactAlarms()) }
    var hasNotificationPermission by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    var hasLocationPermission by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotificationPermission = granted
    }
    val exactAlarmLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasExactAlarmAccess = canScheduleExactAlarms()
    }
    val batterySettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        batteryUnrestricted = isBatteryUnrestricted()
    }
    val latestSettings by rememberUpdatedState(settings)
    var activePicker by remember { mutableStateOf<String?>(null) }
    var locationMessage by remember { mutableStateOf("") }
    var backupMessage by remember { mutableStateOf("") }
    var backupError by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<AppSettings?>(null) }
    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    writer.write(SettingsBackup.encode(latestSettings))
                } ?: throw IllegalStateException("Could not open the backup file for writing")
                backupMessage = if (latestSettings.language == "bn") "ব্যাকআপ রপ্তানি হয়েছে।" else "Backup exported."
                backupError = false
            } catch (error: Exception) {
                val detail = error.localizedMessage ?: "unknown error"
                backupMessage = if (latestSettings.language == "bn") {
                    "ব্যাকআপ রপ্তানি ব্যর্থ: $detail"
                } else {
                    "Backup export failed: $detail"
                }
                backupError = true
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val contents = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Could not open the selected backup file")
                pendingRestore = SettingsBackup.decode(contents)
                backupMessage = ""
                backupError = false
            } catch (error: Exception) {
                val detail = error.localizedMessage ?: "invalid file"
                backupMessage = if (latestSettings.language == "bn") {
                    "ব্যাকআপ পড়া যায়নি: $detail"
                } else {
                    "Backup could not be read: $detail"
                }
                backupError = true
            }
        }
    }
    var findingLocation by remember { mutableStateOf(false) }
    val locateCurrentLocation: suspend () -> Unit = {
        findingLocation = true
        locationMessage = if (latestSettings.language == "bn") "আপনার অবস্থান খোঁজা হচ্ছে…" else "Finding your location…"
        try {
            val location = currentCoarseLocation(context)
            if (location == null) {
                locationMessage = if (latestSettings.language == "bn") "অবস্থান পাওয়া যায়নি। আবার চেষ্টা করুন।" else "Location unavailable. Please try again."
            } else {
                val coordinates = formatCoordinates(location.latitude, location.longitude)
                locationMessage = if (latestSettings.language == "bn") "অবস্থান সেট হয়েছে: $coordinates" else "Location set: $coordinates"
                onSave(latestSettings.copy(customLatitude = location.latitude, customLongitude = location.longitude))
                activePicker = null
            }
        } catch (error: SecurityException) {
            locationMessage = if (latestSettings.language == "bn") "অবস্থান অনুমতি পাওয়া যায়নি।" else "Location permission was not available."
        } catch (error: IllegalArgumentException) {
            locationMessage = if (latestSettings.language == "bn") "অবস্থান সেবা ব্যবহার করা যায়নি।" else "Location service could not be used."
        } finally {
            findingLocation = false
        }
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasLocationPermission = granted
        if (granted) scope.launch { locateCurrentLocation() }
        else locationMessage = if (latestSettings.language == "bn") "অবস্থান অনুমতি ছাড়া এটি ব্যবহার করা যাবে না।" else "Location permission is needed to use this."
    }
    val useCurrentLocation: () -> Unit = {
        if (!findingLocation) {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                scope.launch { locateCurrentLocation() }
            } else {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
    }
    val openBatterySettings: () -> Unit = {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates = buildList {
            if (!batteryUnrestricted) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri))
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
        }
        candidates.firstOrNull { intent -> runCatching { batterySettingsLauncher.launch(intent) }.isSuccess }
    }
    val refreshPermissions = {
        val granted = manager.isNotificationPolicyAccessGranted
        val changed = granted != hasDndAccess
        hasDndAccess = granted
        hasExactAlarmAccess = canScheduleExactAlarms()
        batteryUnrestricted = isBatteryUnrestricted()
        hasNotificationPermission = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        hasLocationPermission = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (changed) {
            scope.launch(Dispatchers.IO) {
                SilentScheduler.reschedule(context, latestSettings)
            }
        }
    }
    val dndSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshPermissions()
    }
    LifecycleResumeEffect(Unit) {
        refreshPermissions()
        onPauseOrDispose {}
    }
    pendingRestore?.let { restored ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text(localized("Restore backup?", "ব্যাকআপ পুনরুদ্ধার করবেন?")) },
            text = {
                Text(localized(
                    "This will replace your current settings, including prayer reminders and phone modes.",
                    "এতে নামাজের রিমাইন্ডার ও ফোন মোডসহ বর্তমান সেটিংস প্রতিস্থাপিত হবে।"
                ))
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(restored)
                    pendingRestore = null
                    backupMessage = if (restored.language == "bn") "ব্যাকআপ পুনরুদ্ধার হয়েছে।" else "Backup restored."
                    backupError = false
                }) { Text(localized("Restore", "পুনরুদ্ধার")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text(localized("Cancel", "বাতিল")) }
            }
        )
    }
    activePicker?.let { picker ->
        val pickerTitle = when (picker) {
            "theme" -> localized("Theme", "থিম")
            "language" -> localized("Language", "ভাষা")
            "sound" -> localized("Sound", "শব্দ")
            else -> localized("Location", "অবস্থান")
        }
        AlertDialog(
            onDismissRequest = { activePicker = null },
            title = { Text(pickerTitle) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    when (picker) {
                        "theme" -> listOf(
                            "system" to localized("System", "সিস্টেম"),
                            "light" to localized("Light", "লাইট"),
                            "dark" to localized("Dark", "ডার্ক")
                        ).forEach { (key, label) ->
                            SettingsPickerOption(label, settings.theme == key) {
                                onSave(settings.copy(theme = key))
                                activePicker = null
                            }
                        }
                        "language" -> listOf("en" to "English", "bn" to "বাংলা").forEach { (key, label) ->
                            SettingsPickerOption(label, settings.language == key) {
                                onSave(settings.copy(language = key))
                                activePicker = null
                            }
                        }
                        "sound" -> soundOptions.forEach { key ->
                            SettingsPickerOption(soundStyleLabel(key, settings.language), settings.soundStyle == key) {
                                onSave(settings.copy(soundStyle = key))
                                previewPlayer?.release()
                                previewPlayer = MediaPlayer.create(context, previewSoundResource(key))
                                previewPlayer?.setOnCompletionListener { it.release(); previewPlayer = null }
                                previewPlayer?.start()
                                activePicker = null
                            }
                        }
                        else -> {
                            val customLocation = settings.customLocationOrNull()
                            SettingsPickerOption(
                                if (findingLocation) localized("Finding location…", "অবস্থান খোঁজা হচ্ছে…") else localized("Use my location (anywhere)", "আমার অবস্থান ব্যবহার করুন (যেকোনো স্থান)"),
                                customLocation != null
                            ) { useCurrentLocation() }
                            if (customLocation != null) {
                                Text(
                                    formatCoordinates(customLocation.first, customLocation.second),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                            if (locationMessage.isNotEmpty()) {
                                Text(locationMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                            Text(
                                localized("Bangladesh districts", "বাংলাদেশের জেলা"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Districts.all.keys.sorted().forEach { district ->
                                SettingsPickerOption(
                                    districtName(district, settings.language),
                                    customLocation == null && settings.district == district
                                ) {
                                    onSave(settings.copy(district = district, customLatitude = null, customLongitude = null))
                                    activePicker = null
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activePicker = null }) { Text(localized("Close", "বন্ধ করুন")) }
            }
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(localized("Settings", "সেটিংস"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            SettingsGroup(localized("General", "সাধারণ")) {
                SettingsChoiceRow(
                    localized("Theme", "থিম"),
                    localized(settings.theme.replaceFirstChar { it.uppercase() }, when (settings.theme) {
                        "light" -> "লাইট"
                        "dark" -> "ডার্ক"
                        else -> "সিস্টেম"
                    }),
                    onClick = { activePicker = "theme" }
                )
                SettingsChoiceRow(
                    localized("Language", "ভাষা"),
                    if (settings.language == "bn") "বাংলা" else "English",
                    onClick = { activePicker = "language" }
                )
                val customLocation = settings.customLocationOrNull()
                SettingsChoiceRow(
                    localized("Location", "অবস্থান"),
                    if (customLocation != null) {
                        "${localized("My location", "আমার অবস্থান")} · ${formatCoordinates(customLocation.first, customLocation.second)}"
                    } else {
                        districtName(settings.district, settings.language)
                    },
                    onClick = { locationMessage = ""; activePicker = "location" }
                )
            }
            SettingsGroup(localized("Reminders", "রিমাইন্ডার")) {
                SettingsChoiceRow(
                    localized("Sound", "শব্দ"),
                    soundStyleLabel(settings.soundStyle, settings.language),
                    onClick = { activePicker = "sound" }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(localized("Live countdown refresh", "লাইভ কাউন্টডাউন আপডেট"), fontWeight = FontWeight.Medium)
                        Text(localized("Update while the app is open", "অ্যাপ খোলা থাকলে আপডেট হবে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(settings.live, { onSave(settings.copy(live = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(localized("Pause all reminders", "সব রিমাইন্ডার বিরতি"), fontWeight = FontWeight.Medium)
                    }
                    Switch(settings.remindersPaused, { onSave(settings.copy(remindersPaused = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(localized("Pause automatic phone modes", "স্বয়ংক্রিয় ফোন মোড বিরতি"), fontWeight = FontWeight.Medium)
                    }
                    Switch(settings.phoneModesPaused, { onSave(settings.copy(phoneModesPaused = it)) })
                }
            }
            SettingsGroup(localized("Backup", "ব্যাকআপ")) {
                SettingsActionRow(localized("Export backup", "ব্যাকআপ রপ্তানি")) {
                    exportBackupLauncher.launch("namaz-time-backup.json")
                }
                SettingsActionRow(localized("Restore backup", "ব্যাকআপ পুনরুদ্ধার")) {
                    importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                }
                if (backupMessage.isNotEmpty()) {
                    Text(
                        backupMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (backupError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            SettingsGroup(localized("Permissions", "অনুমতি")) {
                if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission) {
                    PermissionStatusRow(
                        title = localized("Notifications", "নোটিফিকেশন"),
                        enabled = hasNotificationPermission,
                        actionLabel = localized("Allow", "অনুমতি দিন"),
                        onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                    )
                }
                if (Build.VERSION.SDK_INT >= 31 && !hasExactAlarmAccess) {
                    PermissionStatusRow(
                        title = localized("Exact alarms", "সঠিক সময়ের অ্যালার্ম"),
                        enabled = hasExactAlarmAccess,
                        actionLabel = localized("Allow", "অনুমতি দিন"),
                        onClick = {
                            val packageUri = Uri.parse("package:${context.packageName}")
                            val launched = runCatching {
                                exactAlarmLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri))
                            }.isSuccess
                            if (!launched) {
                                runCatching { exactAlarmLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) }
                            }
                        }
                    )
                }
                if (!hasDndAccess) {
                    PermissionStatusRow(
                        title = localized("Do Not Disturb access", "ডু নট ডিস্টার্ব অনুমতি"),
                        enabled = hasDndAccess,
                        actionLabel = localized("Allow", "অনুমতি দিন"),
                        onClick = { dndSettingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                    )
                }
                if (!hasLocationPermission) {
                    PermissionStatusRow(
                        title = localized("Location", "অবস্থান"),
                        enabled = hasLocationPermission,
                        actionLabel = localized("Allow", "অনুমতি দিন"),
                        onClick = { locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(localized("Battery optimization", "ব্যাটারি অপটিমাইজেশন"), fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (batteryUnrestricted) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (batteryUnrestricted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (batteryUnrestricted) localized("Unrestricted", "সীমাহীন") else localized("Restricted", "সীমিত"),
                                color = if (batteryUnrestricted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    if (batteryUnrestricted) {
                        TextButton(onClick = openBatterySettings) { Text(localized("Manage", "পরিবর্তন")) }
                    } else {
                        OutlinedButton(onClick = openBatterySettings) { Text(localized("Allow", "অনুমতি দিন")) }
                    }
                }
                if (!batteryUnrestricted) {
                    Text(
                        localized(
                            "Allow unrestricted battery use so reminders are not delayed by battery saving.",
                            "ব্যাটারি সাশ্রয়ের কারণে রিমাইন্ডার দেরি না হওয়ার জন্য সীমাহীন ব্যাটারি ব্যবহারের অনুমতি দিন।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold); content() } }
}

@Composable
private fun SettingsChoiceRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsActionRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsPickerOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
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
                Text(if (enabled) localized("Granted", "অনুমতি দেওয়া হয়েছে") else localized("Disabled", "বন্ধ"), color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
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
private fun formatCountdown(duration: Duration, language: String): String {
    val totalMinutes = ((duration.seconds + 59) / 60).coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    if (language == "bn") {
        val numberFormat = NumberFormat.getIntegerInstance(Locale.forLanguageTag("bn"))
        return if (hours == 0L) "${numberFormat.format(minutes)} মিনিট বাকি"
        else "${numberFormat.format(hours)} ঘণ্টা ${numberFormat.format(minutes)} মিনিট বাকি"
    }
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

private fun timeLabel(time: LocalTime, format: String): String =
    time.format(DateTimeFormatter.ofPattern(if (format == "12") "h:mm a" else "HH:mm", Locale.getDefault()))
