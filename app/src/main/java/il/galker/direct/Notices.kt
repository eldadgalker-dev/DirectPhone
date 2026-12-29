// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** No notification holds the content of a message or the name of a sender. */
object Notices {
    const val STATE_ID = 1
    private const val MESSAGE_ID = 2
    private const val VERSION_ID = 3
    private const val STATE = "state"
    private const val MESSAGES = "messages"
    private const val VERSIONS = "versions"

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) = manager(c).createNotificationChannels(listOf(
        NotificationChannel(STATE, c.getString(R.string.channel_state), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        NotificationChannel(MESSAGES, c.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH),
        NotificationChannel(VERSIONS, c.getString(R.string.channel_versions), NotificationManager.IMPORTANCE_LOW),
    ))

    private fun screen(c: Context, code: Int, activity: Class<*>) = PendingIntent.getActivity(c, code,
        Intent(c, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun state(c: Context, connected: Int): Notification = Notification.Builder(c, STATE)
        .setSmallIcon(R.drawable.ic_note)
        .setContentTitle(c.getString(if (connected > 0) R.string.connected else R.string.not_connected))
        .setContentIntent(screen(c, 0, DirectActivity::class.java))
        .addAction(Notification.Action.Builder(null, c.getString(R.string.agent_title), screen(c, 1, AgentActivity::class.java)).build())
        .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
        .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        .build()

    fun showState(c: Context, connected: Int) = manager(c).notify(STATE_ID, state(c, connected))

    fun message(c: Context, unread: Int) = manager(c).notify(MESSAGE_ID, Notification.Builder(c, MESSAGES)
        .setSmallIcon(R.drawable.ic_note)
        .setContentTitle(if (unread == 1) c.getString(R.string.new_message) else c.getString(R.string.new_messages, unread))
        .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PUBLIC)
        .setContentIntent(screen(c, 0, DirectActivity::class.java)).setAutoCancel(true).build())

    fun clearMessage(c: Context) = manager(c).cancel(MESSAGE_ID)

    fun version(c: Context, name: String) = manager(c).notify(VERSION_ID, Notification.Builder(c, VERSIONS)
        .setSmallIcon(R.drawable.ic_note).setContentTitle(c.getString(R.string.new_version, name))
        .setContentIntent(screen(c, 1, AgentActivity::class.java)).setAutoCancel(true).build())
}
