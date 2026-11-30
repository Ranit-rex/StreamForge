package app.streamforge.ui

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

private const val REMINDER_CHANNEL = "castdoo_reminders"
private const val EXTRA_TITLE = "title"
private const val EXTRA_ID = "id"

internal object CastDooReminders {
    private fun pending(context: Context, r: AiReminder): PendingIntent {
        val intent = Intent(context, CastDooReminderReceiver::class.java)
            .putExtra(EXTRA_TITLE, r.title).putExtra(EXTRA_ID, r.id)
        return PendingIntent.getBroadcast(
            context, (r.id % Int.MAX_VALUE).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Inexact-while-idle alarm: needs no special permission and may fire a few minutes late. */
    fun schedule(context: Context, r: AiReminder) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.atMillis, pending(context, r)) }
    }

    fun cancel(context: Context, r: AiReminder) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pending(context, r)) }
    }

    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        pendingReminders(CastDooAiStore.loadReminders(context), now).forEach { schedule(context, it) }
    }

    fun notify(context: Context, title: String, id: Long) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(REMINDER_CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(context, REMINDER_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("CastDoo reminder")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify((id % Int.MAX_VALUE).toInt(), n) }
    }
}

class CastDooReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            CastDooReminders.rescheduleAll(context)
            return
        }
        val id = intent.getLongExtra(EXTRA_ID, 0L)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Time to go live" }
        CastDooReminders.notify(context, title, id)
        val all = CastDooAiStore.loadReminders(context)
        CastDooAiStore.saveReminders(context, all.map { if (it.id == id) it.copy(done = true) else it })
    }
}
