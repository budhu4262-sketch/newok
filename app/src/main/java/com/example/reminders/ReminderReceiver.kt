package com.example.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BmLocalStore
import com.example.data.ReminderCategory
import com.example.data.ReminderRecurrence

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val store = BmLocalStore.getInstance(context)

        when (action) {
            ReminderScheduler.ACTION_DRINK_WATER -> {
                val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, -1)
                store.incrementWaterGlass()
                if (notifId != -1) {
                    try {
                        NotificationManagerCompat.from(context).cancel(notifId)
                    } catch (_: Exception) {
                    }
                }
            }

            ReminderScheduler.ACTION_FIRE_REMINDER -> {
                val id = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID).orEmpty()
                val title = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_TITLE)
                    ?.ifBlank { "BM Silent Reminder" } ?: "BM Silent Reminder"
                val categoryRaw = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_CATEGORY)
                val category = ReminderCategory.fromRaw(categoryRaw)
                val notes = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_NOTES).orEmpty()

                showSilentNotification(context, id, title, category, notes)

                // Update state & reschedule recurring reminders
                store.refreshFromPrefs()
                val matching = store.data.value.reminders.firstOrNull { it.id == id }
                if (matching != null && matching.enabled) {
                    if (matching.recurrence == ReminderRecurrence.ONCE) {
                        store.update { current ->
                            current.copy(
                                reminders = current.reminders.map {
                                    if (it.id == id) it.copy(enabled = false) else it
                                }
                            )
                        }
                    } else {
                        ReminderScheduler.scheduleReminder(context, matching)
                    }
                }
            }
        }
    }

    private fun showSilentNotification(
        context: Context,
        reminderId: String,
        title: String,
        category: ReminderCategory,
        notes: String
    ) {
        ReminderScheduler.ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = ReminderScheduler.requestCodeFor(reminderId.ifBlank { title })
        val contentText = when (category) {
            ReminderCategory.WATER -> "Hydration check • Tap '+1 Glass' below after drinking."
            ReminderCategory.DIET -> notes.ifBlank { "Meal time reminder • Silent" }
            ReminderCategory.STUDY -> notes.ifBlank { "Focus / Study block • Silent" }
            ReminderCategory.CUSTOM -> notes.ifBlank { "Silent reminder • BM" }
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId + 1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)

        if (category == ReminderCategory.WATER) {
            val drankIntent = Intent(context, ReminderReceiver::class.java).apply {
                this.action = ReminderScheduler.ACTION_DRINK_WATER
                putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, notifId)
            }
            val drankPi = PendingIntent.getBroadcast(
                context,
                notifId + 2,
                drankIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "✓ Drank 1 Glass", drankPi)
        }

        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (_: SecurityException) {
        }
    }
}
