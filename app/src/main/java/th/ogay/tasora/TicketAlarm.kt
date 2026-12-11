package th.ogay.tasora

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/**
 * Tells the user when a reward's time is up. The app cannot stop a game or any other app, so this is a clock the
 * user keeps for themselves: one notification when the minutes they paid for have run out.
 */
object TicketAlarm {
    private fun pending(c: Context, id: Long, name: String): PendingIntent {
        val intent = Intent(c, TicketReceiver::class.java)
            .setData(Uri.parse("tasora://ticket/$id"))
            .putExtra("id", id)
            .putExtra("name", name)
        return PendingIntent.getBroadcast(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun schedule(c: Context, id: Long, name: String, at: Long) {
        if (at <= System.currentTimeMillis()) return
        c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c, id, name))
    }

    fun cancel(c: Context, id: Long) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, id, ""))
    }
}

class TicketReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("id", -1L)
        if (id <= 0L) return
        val name = intent.getStringExtra("name").orEmpty().ifBlank { "รางวัล" }
        val now = System.currentTimeMillis()
        TaskStore(context).use { store ->
            val t = store.redemptions().firstOrNull { it.id == id } ?: return
            if (!t.open() || t.startedAt <= 0L) return
            store.endTicket(id, now)
        }
        Reminder.channel(context)
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, Reminder.CHANNEL)
            .setSmallIcon(R.drawable.ic_s_star)
            .setContentTitle("หมดเวลา " + name)
            .setContentText("ตั๋วนี้ใช้ครบเวลาแล้ว")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify("ticket$id", 31, n)
    }
}
