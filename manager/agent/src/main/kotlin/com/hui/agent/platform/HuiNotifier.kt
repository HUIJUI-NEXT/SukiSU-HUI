package com.hui.agent.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Local notifications for long-running terminal commands and background agent turns. */
interface HuiNotifier {
    fun notify(title: String, text: String)
}

/** minSdk 29 >= 26, so the platform Notification.Builder with a channel is enough (no support lib needed). */
class AndroidNotifier(private val context: Context) : HuiNotifier {
    private val manager: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)

    override fun notify(title: String, text: String) {
        try {
            val nm = manager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "HUI Agent 任务", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val notification: Notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (e: Exception) {
            // notifications are best-effort; a missing POST_NOTIFICATIONS permission must not crash
        }
    }

    companion object { const val CHANNEL_ID = "hui_tasks" }
}

/** Intentional no-op for previews/tests: there is no notification when no UI is attached. */
object NoopNotifier : HuiNotifier {
    override fun notify(title: String, text: String) {
        // deliberately discards notifications; real runtime uses AndroidNotifier
    }
}
