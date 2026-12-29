package app.darlex.workspace

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Solar 2.9.0 — real local "reply finished" notification.
 *
 * Uses the "solar_replies" NotificationChannel and posts only when:
 *  - Notifications → Notifications enabled is on,
 *  - Reply finished alerts is on,
 *  - POST_NOTIFICATIONS is granted on Android 13+, and
 *  - the app is not in the foreground (the caller decides that).
 * Nothing is posted on launch; the permission is requested only when the user turns the
 * Notifications toggle on in Settings → Notifications.
 */
object SolarNotifier {
    const val CHANNEL_ID = "solar_replies"
    const val CHANNEL_NAME = "Solar replies"
    const val NOTIFICATION_ID = 2901
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val ch = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT)
                ch.description = "Alerts when a Solar reply finishes in the background"
                nm.createNotificationChannel(ch)
            } catch (_: Throwable) {}
        }
    }

    fun canPost(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(ctx, PERMISSION) == PackageManager.PERMISSION_GRANTED
        } else true
    } catch (_: Throwable) {
        false
    }

    fun notifyReplyDone(ctx: Context, text: String): Boolean {
        if (!canPost(ctx)) return false
        return try {
            ensureChannel(ctx)
            val body = text.trim().ifEmpty { "Your reply is ready." }.take(180)
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.solar_chat_round_linear)
                .setContentTitle("Solar")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(ctx).run { notify(NOTIFICATION_ID, n) }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun cancel(ctx: Context) {
        try { NotificationManagerCompat.from(ctx).run { cancel(NOTIFICATION_ID) } } catch (_: Throwable) {}
    }
}
