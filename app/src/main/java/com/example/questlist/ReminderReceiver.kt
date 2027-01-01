package com.example.questlist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REMINDER = "com.example.questlist.ACTION_REMINDER"
        const val ACTION_SNOOZE = "com.example.questlist.ACTION_SNOOZE"
        const val ACTION_DONE = "com.example.questlist.ACTION_DONE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val goalId = intent.getLongExtra("GOAL_ID", -1L)
        val taskId = intent.getIntExtra("TASK_ID", goalId.toInt())
        val taskTitle = intent.getStringExtra("TASK_TITLE") ?: "Quest Reminder"
        val isDaily = intent.getBooleanExtra("IS_DAILY", false)
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ACTION_SNOOZE -> {
                notificationManager.cancel(taskId)
                val snoozeAt = System.currentTimeMillis() + 15 * 60 * 1000L
                ReminderScheduler.scheduleReminder(context, goalId, taskTitle, snoozeAt, isDaily)
                return
            }

            ACTION_DONE -> {
                notificationManager.cancel(taskId)
                if (goalId != -1L) {
                    val state = Repo.state(context).value
                    val goal = state.goals.find { it.id == goalId }
                    if (goal != null && !goal.isDone) {
                        val win = Repo.toggle(context, goalId)
                        if (win != null) {
                            Celebrate.notify(context, win)
                            Celebrate.playSound(context)
                        }
                        val pendingResult = goAsync()
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                QuestWidget().updateAll(context)
                            } finally {
                                pendingResult.finish()
                            }
                        }
                    }
                }
                return
            }
        }

        // Only reschedule for tomorrow if this specific task has repeatDaily enabled
        if (isDaily && goalId != -1L) {
            val nextDayMillis = System.currentTimeMillis() + 24 * 60 * 60 * 1000L
            Repo.updateReminderTime(context, goalId, nextDayMillis)
            ReminderScheduler.scheduleReminder(context, goalId, taskTitle, nextDayMillis, true)
        }

        val channelId = "questlist_reminders"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for scheduled QuestList tasks"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            taskId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SNOOZE
            putExtra("GOAL_ID", goalId)
            putExtra("TASK_ID", taskId)
            putExtra("TASK_TITLE", taskTitle)
            putExtra("IS_DAILY", isDaily)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            taskId + 100_000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_DONE
            putExtra("GOAL_ID", goalId)
            putExtra("TASK_ID", taskId)
        }
        val donePendingIntent = PendingIntent.getBroadcast(
            context,
            taskId + 200_000,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF6C4DF6.toInt())
            .setContentTitle(if (isDaily) "Daily Quest Due!" else "Quest Due!")
            .setContentText(taskTitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Snooze 15m", snoozePendingIntent)
            .addAction(0, "Mark Done", donePendingIntent)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(taskId, notification)
    }
}
