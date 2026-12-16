package com.mdrifatdev.namaztime

import android.app.*
import android.content.*
import android.os.*
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

private const val CHANNEL = "prayer_reminders"

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra("prayer") ?: return
        val offset = intent.getIntExtra("offset", 0)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL,"Prayer reminders",NotificationManager.IMPORTANCE_HIGH))
        val text = if (offset == 0) "It's time for $prayer prayer" else "$prayer prayer in $offset minutes"
        val open = PendingIntent.getActivity(context, 900, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(prayer.hashCode(), NotificationCompat.Builder(context,CHANNEL).setSmallIcon(com.mdrifatdev.namaztime.R.drawable.ic_notification).setContentTitle(prayer).setContentText(text).setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(open).build())
        goAsyncScope(context)
    }
}

private fun goAsyncScope(context: Context) = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
    val settings=SettingsStore.load(context); ReminderScheduler.reschedule(context,settings)
}

class SystemChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { ReminderScheduler.reschedule(context, SettingsStore.load(context)) } finally { pending.finish() } }
    }
}
