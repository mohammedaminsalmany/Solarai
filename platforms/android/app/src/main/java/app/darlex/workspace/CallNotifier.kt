package app.darlex.workspace

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Solar 2.9.5 — strict CallScreeningService gate: it only posts the interactive
 * "Do you want me to answer?" heads-up prompt when the master toggle is on and the caller is
 * anonymous (or unsaved with "Include unsaved numbers" on). Saved contacts never prompt.
 *
 * All decisions come from the pure [ScreeningLogic]; this object is Android-only plumbing.
 */
object CallPlatform {
    fun isGranted(ctx: Context, permission: String): Boolean = try {
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun grantedMap(ctx: Context): Map<String, Boolean> =
        CallPermissions.ROWS.associate { it.permission to isGranted(ctx, it.permission) }

    fun isCallScreeningRoleHeld(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) false
        else {
            val rm = ctx.getSystemService(Context.ROLE_SERVICE) as? android.app.role.RoleManager
            rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING)
        }
    } catch (_: Throwable) {
        false
    }
}

/** Tiny SharedPreferences record of the call currently waiting on the Yes / No prompt. */
object CallPromptStore {
    private const val PREFS = "solar_call_prompt"
    private const val K_ID = "call_id"
    private const val K_LABEL = "label"
    private const val K_AT = "started_at"
    private const val K_STATE = "state"

    data class Pending(val callId: String, val label: String, val startedAt: Long, val state: String)

    private fun prefs(ctx: Context): SharedPreferences? = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
        null
    }

    fun save(ctx: Context, p: Pending) {
        try {
            prefs(ctx)?.edit()?.putString(K_ID, p.callId)?.putString(K_LABEL, p.label)
                ?.putLong(K_AT, p.startedAt)?.putString(K_STATE, p.state)?.apply()
        } catch (_: Throwable) {}
    }

    fun peek(ctx: Context): Pending? {
        return try {
            val p = prefs(ctx) ?: return null
            val id = p.getString(K_ID, null) ?: return null
            Pending(id, p.getString(K_LABEL, CallScreeningLogic.LABEL_ANONYMOUS) ?: CallScreeningLogic.LABEL_ANONYMOUS,
                p.getLong(K_AT, 0L), p.getString(K_STATE, CallPromptState.PROMPTED.name) ?: CallPromptState.PROMPTED.name)
        } catch (_: Throwable) {
            null
        }
    }

    fun mark(ctx: Context, state: String) {
        try { prefs(ctx)?.edit()?.putString(K_STATE, state)?.apply() } catch (_: Throwable) {}
    }

    fun clear(ctx: Context) {
        try { prefs(ctx)?.edit()?.clear()?.apply() } catch (_: Throwable) {}
    }
}

/**
 * Notifications for the Call assistant: the high-importance `solar_call_screening` channel with
 * the exact "Do you want me to answer?" prompt + Yes / No, the ongoing "Solar is answering"
 * notification with Stop, and one-line status notices for missing permissions.
 */
object CallNotifier {
    private val main = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val ch = NotificationChannel(
                    CallScreeningLogic.CHANNEL_ID,
                    CallScreeningLogic.CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                )
                ch.description = CallScreeningLogic.CHANNEL_DESC
                nm.createNotificationChannel(ch)
            } catch (_: Throwable) {}
        }
    }

    private fun actionIntent(ctx: Context, action: String, callId: String, reqCode: Int): PendingIntent {
        val i = Intent(ctx, CallActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("solarcall://" + callId))
        return PendingIntent.getBroadcast(
            ctx, reqCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** The interactive heads-up prompt: "Do you want me to answer?" with Yes / No. */
    fun notifyPrompt(ctx: Context, callId: String, callerLabel: String): Boolean {
        if (!SolarNotifier.canPost(ctx)) return false
        return try {
            ensureChannel(ctx)
            val yes = actionIntent(ctx, CallActionRouter.ACTION_YES, callId, 29501)
            val no = actionIntent(ctx, CallActionRouter.ACTION_NO, callId, 29502)
            val n = NotificationCompat.Builder(ctx, CallScreeningLogic.CHANNEL_ID)
                .setSmallIcon(R.drawable.solar_phone_linear)
                .setContentTitle(CallScreeningLogic.PROMPT_TITLE)
                .setContentText(callerLabel)
                .setSubText(callerLabel)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(false)
                .setTimeoutAfter(CallScreeningLogic.PROMPT_TIMEOUT_MS)
                .addAction(0, CallScreeningLogic.BUTTON_YES, yes)
                .addAction(0, CallScreeningLogic.BUTTON_NO, no)
                .build()
            NotificationManagerCompat.from(ctx).run { notify(CallScreeningLogic.PROMPT_NOTIFICATION_ID, n) }
            armTimeout(ctx, callId)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Auto-dismiss the prompt after 30 s: cancel it and record the call as missed. */
    fun armTimeout(ctx: Context, callId: String) {
        timeoutRunnable?.let { main.removeCallbacks(it) }
        val app = ctx.applicationContext
        val r = Runnable {
            try {
                val pending = CallPromptStore.peek(app)
                if (pending != null && pending.callId == callId && pending.state == CallPromptState.PROMPTED.name) {
                    cancelPrompt(app)
                    CallPromptStore.mark(app, CallActionRouter.afterTimeout(CallPromptState.PROMPTED).name)
                    CallRecordStore.add(app, ScreenedCallRecord(
                        timestamp = pending.startedAt,
                        callerLabel = pending.label,
                        decision = CallScreeningLogic.DECISION_MISSED
                    ))
                    CallPromptStore.clear(app)
                }
            } catch (_: Throwable) {}
        }
        timeoutRunnable = r
        main.postDelayed(r, CallScreeningLogic.PROMPT_TIMEOUT_MS)
    }

    fun ongoingNotification(ctx: Context, callerLabel: String): Notification {
        ensureChannel(ctx)
        val stop = actionIntent(ctx, CallActionRouter.ACTION_STOP, "ongoing", 29503)
        return NotificationCompat.Builder(ctx, CallScreeningLogic.CHANNEL_ID)
            .setSmallIcon(R.drawable.solar_phone_linear)
            .setContentTitle("Solar is answering")
            .setContentText(callerLabel + " · Tap Stop to take over")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, CallScreeningLogic.BUTTON_STOP, stop)
            .build()
    }

    /** One-line status notice instead of crashing when a permission is missing. */
    fun notifyStatus(ctx: Context, message: String): Boolean {
        if (!SolarNotifier.canPost(ctx)) return false
        return try {
            ensureChannel(ctx)
            val n = NotificationCompat.Builder(ctx, CallScreeningLogic.CHANNEL_ID)
                .setSmallIcon(R.drawable.solar_phone_linear)
                .setContentTitle("Solar call assistant")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(ctx).run { notify(CallScreeningLogic.STATUS_NOTIFICATION_ID, n) }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun cancelPrompt(ctx: Context) {
        try { NotificationManagerCompat.from(ctx).cancel(CallScreeningLogic.PROMPT_NOTIFICATION_ID) } catch (_: Throwable) {}
    }

    fun cancelOngoing(ctx: Context) {
        try { NotificationManagerCompat.from(ctx).cancel(CallScreeningLogic.ONGOING_NOTIFICATION_ID) } catch (_: Throwable) {}
    }
}

/**
 * Watches the telephony call state to auto-cancel the prompt (call ended / missed / answered on
 * the phone) and to end an answered AI session when the caller hangs up.
 */
object CallStateWatcher {
    // v2.9.6 — ON_INCOMING_OR_ACTIVE fires the moment a real phone call starts ringing or goes
    // off-hook while an AI Voice Call is running, so the AI call can end cleanly first.
    enum class WatchMode { UNTIL_RING_ENDS, UNTIL_CALL_ENDS, ON_INCOMING_OR_ACTIVE }

    private var telephonyCallback: Any? = null
    private var legacyListener: Any? = null
    private var lastState: Int = android.telephony.TelephonyManager.CALL_STATE_IDLE
    private var mode: WatchMode = WatchMode.UNTIL_RING_ENDS
    private var onEnd: (() -> Unit)? = null

    fun start(ctx: Context, watchMode: WatchMode, onEnd: () -> Unit) {
        stop()
        mode = watchMode
        this.onEnd = onEnd
        try {
            val app = ctx.applicationContext
            lastApp = app
            val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager ?: return
            lastState = try { tm.callState } catch (_: Throwable) { android.telephony.TelephonyManager.CALL_STATE_IDLE }
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = object : android.telephony.TelephonyCallback(),
                    android.telephony.TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) { handle(state) }
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(app.mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val l = object : android.telephony.PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) { handle(state) }
                }
                legacyListener = l
                @Suppress("DEPRECATION")
                tm.listen(l, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (_: Throwable) {}
    }

    private fun handle(state: Int) {
        val prev = lastState
        if (state == prev) return
        lastState = state
        val fire = when (mode) {
            WatchMode.UNTIL_RING_ENDS ->
                prev == android.telephony.TelephonyManager.CALL_STATE_RINGING &&
                    state != android.telephony.TelephonyManager.CALL_STATE_RINGING
            WatchMode.UNTIL_CALL_ENDS ->
                prev != android.telephony.TelephonyManager.CALL_STATE_IDLE &&
                    state == android.telephony.TelephonyManager.CALL_STATE_IDLE
            WatchMode.ON_INCOMING_OR_ACTIVE ->
                prev == android.telephony.TelephonyManager.CALL_STATE_IDLE &&
                    state != android.telephony.TelephonyManager.CALL_STATE_IDLE
        }
        if (fire) {
            val cb = onEnd
            onEnd = null
            stopInternal()
            try { cb?.invoke() } catch (_: Throwable) {}
        }
    }

    private fun stopInternal() {
        try {
            val tm = (lastApp?.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager)
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = telephonyCallback as? android.telephony.TelephonyCallback
                if (tm != null && cb != null) tm.unregisterTelephonyCallback(cb)
            } else {
                @Suppress("DEPRECATION")
                val l = legacyListener as? android.telephony.PhoneStateListener
                if (tm != null && l != null) tm.listen(l, android.telephony.PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Throwable) {}
        telephonyCallback = null
        legacyListener = null
        lastApp = null
    }

    private var lastApp: Context? = null

    fun stop() {
        onEnd = null
        stopInternal()
    }
}
