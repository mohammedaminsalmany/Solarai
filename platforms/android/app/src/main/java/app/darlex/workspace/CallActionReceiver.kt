package app.darlex.workspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Solar 2.9.5 — receives Yes / No / Stop from the Call assistant notifications.
 *
 *  - Yes: cancels the prompt immediately and starts [CallAssistantService], which picks up the
 *    call (acceptRingingCall), switches to speakerphone, speaks Solar's greeting and runs the
 *    listen → AI reply → speak loop.
 *  - No: cancels the prompt immediately and ignores the call (endCall when permitted, ringer
 *    silence fallback otherwise).
 *  - Stop: stops an AI-handled call so the user can take over.
 */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        try {
            when (CallActionRouter.actionFor(intent.action)) {
                CallAction.YES -> handleYes(context)
                CallAction.NO -> handleNo(context)
                CallAction.STOP -> handleStop(context)
                null -> {}
            }
        } catch (_: Throwable) {}
    }

    private fun handleYes(ctx: Context) {
        val pending = CallPromptStore.peek(ctx)
        val label = pending?.label ?: intentLabel(ctx) ?: CallScreeningLogic.LABEL_ANONYMOUS
        val at = pending?.startedAt?.takeIf { it > 0L } ?: System.currentTimeMillis()
        CallNotifier.cancelPrompt(ctx)
        CallPromptStore.mark(ctx, CallActionRouter.onYes().name)

        val granted = CallPlatform.grantedMap(ctx)
        val blocked = CallPermissions.fallbackStatus(granted)
        if (blocked != null) {
            // Missing ANSWER_PHONE_CALLS / RECORD_AUDIO: clear one-line status, never a crash.
            CallNotifier.notifyStatus(ctx, blocked)
            CallRecordStore.add(ctx, ScreenedCallRecord(
                timestamp = at, callerLabel = label, decision = CallScreeningLogic.DECISION_MISSED
            ))
            CallPromptStore.clear(ctx)
            return
        }
        val svc = Intent(ctx, CallAssistantService::class.java)
            .setAction(CallAssistantService.ACTION_ANSWER)
            .putExtra(CallAssistantService.EXTRA_CALLER_LABEL, label)
            .putExtra(CallAssistantService.EXTRA_STARTED_AT, at)
        try {
            ContextCompat.startForegroundService(ctx, svc)
        } catch (_: Throwable) {
            CallNotifier.notifyStatus(ctx, "Solar could not start answering — tap Answer on your phone.")
            CallPromptStore.clear(ctx)
        }
    }

    private fun handleNo(ctx: Context) {
        val pending = CallPromptStore.peek(ctx)
        val label = pending?.label ?: CallScreeningLogic.LABEL_ANONYMOUS
        val at = pending?.startedAt?.takeIf { it > 0L } ?: System.currentTimeMillis()
        CallNotifier.cancelPrompt(ctx)
        CallPromptStore.mark(ctx, CallActionRouter.onNo().name)
        CallEndHelper.endRingingCall(ctx)
        CallRecordStore.add(ctx, ScreenedCallRecord(
            timestamp = at, callerLabel = label, decision = CallScreeningLogic.DECISION_IGNORED
        ))
        CallPromptStore.clear(ctx)
    }

    private fun handleStop(ctx: Context) {
        try {
            ctx.startService(Intent(ctx, CallAssistantService::class.java).setAction(CallAssistantService.ACTION_STOP))
        } catch (_: Throwable) {}
    }

    private fun intentLabel(ctx: Context): String? = try {
        CallPromptStore.peek(ctx)?.label
    } catch (_: Throwable) {
        null
    }
}
