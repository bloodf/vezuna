package app.vezuna.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.vezuna.AndroidMainActivity
import app.vezuna.R

/**
 * Posts silent, low-priority download progress and completion notifications for background local AI
 * model downloads. Only emits when the user already enabled app notifications — never nags or
 * requires foreground-service permissions.
 */
class ModelDownloadNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    @Volatile private var lastNotifyAtMs = 0L
    @Volatile private var lastPercent: Int? = null

    fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.app_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        system.createNotificationChannel(channel)
    }

    fun showProgress(modelName: String, percent: Int?, statusText: String) {
        if (!canPost()) return
        val clamped = percent?.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        if (clamped != null && clamped < 100) {
            if (clamped == lastPercent || now - lastNotifyAtMs < MIN_PROGRESS_INTERVAL_MS) return
        }
        lastNotifyAtMs = now
        lastPercent = clamped
        createChannel()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(modelName)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(launchIntent())
            .setProgress(100, clamped ?: 0, clamped == null)
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    fun showComplete(modelName: String, statusText: String) {
        lastNotifyAtMs = 0L
        lastPercent = null
        if (!canPost()) return
        createChannel()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(modelName)
            .setContentText(statusText)
            .setOngoing(false)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(launchIntent())
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    fun clear() {
        lastNotifyAtMs = 0L
        lastPercent = null
        runCatching { manager.cancel(NOTIFICATION_ID) }
    }

    private fun canPost(): Boolean = runCatching { manager.areNotificationsEnabled() }.getOrDefault(false)

    private fun launchIntent(): PendingIntent {
        val intent = Intent(context, AndroidMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private companion object {
        const val CHANNEL_ID = "vezuna_model_downloads"
        const val NOTIFICATION_ID = 4201
        const val MIN_PROGRESS_INTERVAL_MS = 600L
    }
}
