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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); if (android.os.Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS); setContent { NamazTheme { NamazApp(this) } } }
}

@Composable fun NamazTheme(content: @Composable () -> Unit) { MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xFF0B6B5F),secondary=Color(0xFFD29B27),surface=Color(0xFFFFFBF5)), content=content) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun NamazApp(context: Context) {
    var settings by remember { mutableStateOf<AppSettings?>(null) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { settings=SettingsStore.load(context); while(true){ delay(1000); now=LocalDateTime.now() } }
    val s=settings ?: return
    val next=s.reminders.entries.firstOrNull { it.value.time.isAfter(now.toLocalTime()) } ?: s.reminders.entries.first()
    val nextAt=if(next.value.time.isAfter(now.toLocalTime())) next.value.time else next.value.time.plusHours(24)
    val diff=Duration.between(now.toLocalTime(),nextAt)
    Scaffold(topBar={ TopAppBar(title={ Text("Namaz Time",fontWeight=FontWeight.Bold)}, actions={ IconButton(onClick={}){Icon(Icons.Default.Settings,"Settings")} })}) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item { Spacer(Modifier.height(8.dp)); CountdownCard(next.key,diff) }
            item { Text("Today's Waqt",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) }
            items(calculateWaqt(s)) { w -> WaqtRow(w) }
            item { Text("Prayer reminders",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) }
            items(Prayer.values().toList()) { p -> PrayerRow(context,p,s){ updated -> settings=updated; CoroutineScope(Dispatchers.IO).launch { SettingsStore.save(context,updated); ReminderScheduler.reschedule(context,updated) } } }
            item { Card(shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)) { Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){ Icon(Icons.Default.Notifications,"Live notification"); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)){ Text("Live notification",fontWeight=FontWeight.Bold); Text("Show the next prayer countdown") }; Switch(checked=s.live,onCheckedChange={settings=s.copy(live=it); CoroutineScope(Dispatchers.IO).launch{SettingsStore.save(context,s.copy(live=it))}}) } } }
            item { Text("Times are manual reminders. Waqt times are calculated for display only.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(bottom=24.dp)) }
        }
    }
}

@Composable fun CountdownCard(prayer:Prayer,diff:Duration){ Card(shape=RoundedCornerShape(32.dp),modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Color.Transparent)){ Box(Modifier.background(Brush.linearGradient(listOf(Color(0xFF075E59),Color(0xFFDAA928)))).padding(24.dp)){ Column{Text("NEXT PRAYER",color=Color.White,style=MaterialTheme.typography.labelLarge); Text(prayer.title,color=Color.White,style=MaterialTheme.typography.displaySmall,fontWeight=FontWeight.Bold); Text("in ${diff.toHours()}h ${(diff.toMinutes()%60)}m",color=Color.White,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)}} } }
@Composable fun WaqtRow(w:Waqt){ Card(shape=RoundedCornerShape(18.dp)){ Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically){ Icon(Icons.Default.WbTwilight,w.prayer.title,tint=MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Text(w.prayer.title,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f)); Text("${w.start.format(DateTimeFormatter.ofPattern("HH:mm"))} – ${w.end.format(DateTimeFormatter.ofPattern("HH:mm"))}") } } }
@Composable fun PrayerRow(context:Context,p:Prayer,s:AppSettings,onUpdate:(AppSettings)->Unit){ val r=s.reminders[p]!!; Card(shape=RoundedCornerShape(20.dp)){ Column(Modifier.padding(8.dp)){ Row(verticalAlignment=Alignment.CenterVertically){ Icon(Icons.Default.AccessTime,p.title,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.padding(8.dp)); Column(Modifier.weight(1f)){ Text(p.title,fontWeight=FontWeight.Bold); Text("Reminder ${if(r.offset==0) "at prayer time" else "${r.offset} min before"}",style=MaterialTheme.typography.bodySmall) }; TextButton(onClick={TimePickerDialog(context,{_,h,m->onUpdate(s.copy(reminders=s.reminders + (p to r.copy(time=LocalTime.of(h,m)))))},r.time.hour,r.time.minute,true).show()}){Text(r.time.format(DateTimeFormatter.ofPattern("HH:mm")))}; Switch(checked=r.enabled,onCheckedChange={onUpdate(s.copy(reminders=s.reminders + (p to r.copy(enabled=it))))}) }; Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){ listOf(0,5,10,15,30).forEach{ n-> FilterChip(selected=r.offset==n,onClick={onUpdate(s.copy(reminders=s.reminders + (p to r.copy(offset=n))))},label={Text(if(n==0)"At time" else "$n min")},modifier=Modifier.padding(end=4.dp)) } } } } }
