package app.darlex.workspace

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Solar 2.9.5 — real Android CallScreeningService bound with BIND_SCREENING_SERVICE.
 *
 * When Solar holds the call screening role (Settings → Call assistant) and the master toggle
 * "Answer anonymous calls" is on, every anonymous / hidden caller (and unsaved numbers when
 * "Include unsaved numbers" is on) triggers the high-importance
 * "Do you want me to answer?" prompt with Yes / No. Saved contacts always ring normally and
 * the call is never blocked here — Solar allows it to ring and lets the user decide.
 */
class SolarCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        var responded = false
        try {
            val settings = DataStore.load(filesDir).settings
            val handle = callDetails.handle
            val number = try { handle?.schemeSpecificPart } catch (_: Throwable) { null }
            val presentation = try { callDetails.handlePresentation } catch (_: Throwable) { CallPresentation.ALLOWED }
            val inContacts = ContactLookup.isSavedContact(applicationContext, handle)
            val caller = CallScreeningLogic.classify(presentation, number, inContacts)
            if (CallScreeningLogic.shouldPrompt(settings, caller)) {
                val label = CallScreeningLogic.callerLabel(
                    presentation, number, inContacts,
                    maskDetails = settings.notifications.anonymousReminder
                )
                val callId = "call_" + System.currentTimeMillis()
                val now = System.currentTimeMillis()
                CallPromptStore.save(applicationContext, CallPromptStore.Pending(
                    callId = callId, label = label, startedAt = now, state = CallPromptState.PROMPTED.name
                ))
                val posted = CallNotifier.notifyPrompt(applicationContext, callId, label)
                if (posted) {
                    CallStateWatcher.start(applicationContext, CallStateWatcher.WatchMode.UNTIL_RING_ENDS) {
                        val p = CallPromptStore.peek(applicationContext)
                        if (p != null && p.callId == callId && p.state == CallPromptState.PROMPTED.name) {
                            // The call ended, was missed or was answered on the phone before a tap.
                            CallNotifier.cancelPrompt(applicationContext)
                            CallPromptStore.mark(applicationContext, CallActionRouter.afterCallEnded(CallPromptState.PROMPTED).name)
                            CallRecordStore.add(applicationContext, ScreenedCallRecord(
                                timestamp = p.startedAt,
                                callerLabel = p.label,
                                decision = CallScreeningLogic.DECISION_MISSED
                            ))
                            CallPromptStore.clear(applicationContext)
                        }
                    }
                }
            }
            // Never block: allow the call to ring while the user chooses Yes / No.
            respondToCall(callDetails, CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build())
            responded = true
        } catch (_: Throwable) {
        } finally {
            if (!responded) {
                try { respondToCall(callDetails, CallResponse.Builder().build()) } catch (_: Throwable) {}
            }
        }
    }
}
