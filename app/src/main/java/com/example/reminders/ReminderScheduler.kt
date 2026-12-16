package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import java.util.Calendar

object ReminderScheduler {

    const val CHANNEL_ID = "bm_silent_reminders"
    const val CHANNEL_NAME = "BM Silent Reminders"

    const val ACTION_FIRE_REMINDER = "com.example.bm.ACTION_FIRE_REMINDER"
    const val ACTION_DRINK_WATER = "com.example.bm.ACTION_DRINK_WATER"

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_REMINDER_TITLE = "extra_reminder_title"
    const val EXTRA_REMINDER_CATEGORY = "extra_reminder_category"
    const val EXTRA_REMINDER_NOTES = "extra_reminder_notes"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Silent routine reminders and hydration prompts (never speaks aloud)."
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun scheduleReminder(context: Context, item: ReminderItem) {
        ensureChannel(context)
        if (!item.enabled) {
            cancelReminder(context, item.id)
            return
        }

        val triggerAtMs = computeNextTriggerMs(item)
        if (triggerAtMs <= 0L) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildReminderPendingIntent(context, item)

        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMs,
                pendingIntent
            )
        }
    }

    fun cancelReminder(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminderId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    fun rescheduleAll(context: Context, reminders: List<ReminderItem>) {
        ensureChannel(context)
        reminders.forEach { item ->
            if (item.enabled) {
                scheduleReminder(context, item)
            } else {
                cancelReminder(context, item.id)
            }
        }
    }

    fun computeNextTriggerMs(item: ReminderItem, nowMs: Long = System.currentTimeMillis()): Long {
        return when (item.recurrence) {
            ReminderRecurrence.ONCE -> {
                if (item.triggerAtMs > nowMs + 1_000L) {
                    item.triggerAtMs
                } else {
                    nextDailyTimeMs(item.time24h, nowMs)
                }
            }
            ReminderRecurrence.DAILY -> {
                nextDailyTimeMs(item.time24h, nowMs)
            }
            ReminderRecurrence.INTERVAL -> {
                nextIntervalTimeMs(
                    startHour = item.startHour,
                    endHour = item.endHour,
                    intervalHours = item.intervalHours.coerceIn(1, 12),
                    nowMs = nowMs
                )
            }
        }
    }

    private fun nextDailyTimeMs(time24h: String, nowMs: Long): Long {
        val parts = time24h.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun nextIntervalTimeMs(
        startHour: Int,
        endHour: Int,
        intervalHours: Int,
        nowMs: Long
    ): Long {
        val sHour = startHour.coerceIn(0, 23)
        val eHour = endHour.coerceIn(sHour, 23)
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var hour = sHour
        while (hour <= eHour) {
            cal.set(Calendar.HOUR_OF_DAY, hour)
            if (cal.timeInMillis > nowMs + 5_000L) {
                return cal.timeInMillis
            }
            hour += intervalHours
        }
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, sHour)
        return cal.timeInMillis
    }

    private fun buildReminderPendingIntent(context: Context, item: ReminderItem): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_REMINDER_ID, item.id)
            putExtra(EXTRA_REMINDER_TITLE, item.title)
            putExtra(EXTRA_REMINDER_CATEGORY, item.category.name)
            putExtra(EXTRA_REMINDER_NOTES, item.notes)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(item.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun computeDailySummary(
        appData: com.example.data.BmAppData,
        nowMs: Long = System.currentTimeMillis()
    ): com.example.data.DailySummaryInfo {
        val enabledReminders = appData.reminders.filter { it.enabled }
        val activeDietCount = enabledReminders.count { it.category == ReminderCategory.DIET }
        val activeStudyCount = enabledReminders.count { it.category == ReminderCategory.STUDY }

        var soonestTitle: String? = null
        var soonestMs = Long.MAX_VALUE
        enabledReminders.forEach { item ->
            val trigger = computeNextTriggerMs(item, nowMs)
            if (trigger in (nowMs + 1L) until soonestMs) {
                soonestMs = trigger
                soonestTitle = item.title
            }
        }

        val countdown = if (soonestTitle != null && soonestMs < Long.MAX_VALUE) {
            formatCountdown(soonestMs - nowMs)
        } else {
            null
        }

        return com.example.data.DailySummaryInfo(
            waterGlasses = appData.waterGlassesToday,
            waterGoal = appData.waterGoalGlasses,
            nextReminderTitle = soonestTitle,
            nextReminderCountdown = countdown,
            activeDietCount = activeDietCount,
            activeStudyCount = activeStudyCount,
            totalActiveReminders = enabledReminders.size
        )
    }

    fun formatCountdown(deltaMs: Long): String {
        val totalMinutes = ((deltaMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours >= 24L -> "in ${hours / 24L}d ${hours % 24L}h"
            hours > 0L && mins > 0L -> "in ${hours}h ${mins}m"
            hours > 0L -> "in ${hours}h"
            else -> "in ${mins}m"
        }
    }

    fun formatDailySummaryHinglish(summary: com.example.data.DailySummaryInfo): String {
        val waterPart = "Aaj ${summary.waterGlasses}/${summary.waterGoal} glasses paani ho gaya."
        val nextPart = if (summary.nextReminderTitle != null && summary.nextReminderCountdown != null) {
            " Agla silent reminder '${summary.nextReminderTitle}' ${summary.nextReminderCountdown} mein hai."
        } else {
            " Abhi koi upcoming silent reminder active nahi hai."
        }
        val blockPart = " ${summary.activeDietCount} diet aur ${summary.activeStudyCount} study blocks on hain."
        return (waterPart + nextPart + blockPart).trim()
    }

    fun requestCodeFor(reminderId: String): Int = reminderId.hashCode() and 0x7fffffff
}
