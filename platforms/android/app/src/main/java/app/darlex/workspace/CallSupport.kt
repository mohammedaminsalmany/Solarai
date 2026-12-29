package app.darlex.workspace

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.TelecomManager

/** Saved-contact lookup for the screening gate (honest false when Contacts is not granted). */
object ContactLookup {
    fun isSavedContact(ctx: Context, handle: Uri?): Boolean {
        if (handle == null) return false
        if (!CallPlatform.isGranted(ctx, CallPermissions.CONTACTS)) return false
        val number = try { handle.schemeSpecificPart } catch (_: Throwable) { null }
        if (number.isNullOrBlank()) return false
        var cursor: android.database.Cursor? = null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            cursor = ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            cursor != null && cursor.moveToFirst()
        } catch (_: Throwable) {
            false
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
    }
}

/** Ends the ringing call on No (ANSWER_PHONE_CALLS, API 28+); silences the ringer otherwise. */
object CallEndHelper {
    fun endRingingCall(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 28 && CallPlatform.isGranted(ctx, CallPermissions.ANSWER_CALLS)) {
            try {
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                if (tm != null && tm.endCall()) return true
            } catch (_: Throwable) {}
        }
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                @Suppress("DEPRECATION")
                am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
            }
        } catch (_: Throwable) {}
        return false
    }
}

/** Speakerphone routing for an answered call (API 31+ communication device, older fallback). */
object CallAudio {
    fun speakerOn(am: AudioManager?): Boolean {
        if (am == null) return false
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val speaker = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker != null && am.setCommunicationDevice(speaker)) return true
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
            return true
        } catch (_: Throwable) {
            return false
        }
    }

    fun speakerOff(am: AudioManager?) {
        if (am == null) return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                try { am.clearCommunicationDevice() } catch (_: Throwable) {}
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        } catch (_: Throwable) {}
    }
}

/** Appends a [ScreenedCallRecord] to the local screened-call log (respects "Save call transcripts"). */
object CallRecordStore {
    fun load(ctx: Context): List<ScreenedCallRecord> = try {
        // v3.1.0 — accounts removed: every screened call lives in the single local darlex_data.json.
        DataStore.load(ctx.filesDir).screenedCalls
    } catch (_: Throwable) {
        emptyList()
    }

    fun add(ctx: Context, record: ScreenedCallRecord, respectSetting: Boolean = true): Boolean {
        return try {
            val dir = ctx.filesDir
            val st = DataStore.load(dir)
            if (respectSetting && !st.settings.callAutoSaveTranscript) return false
            val rec = if (record.id.isBlank()) record.copy(id = DataStore.newId()) else record
            // v3.1.0 — writes straight to the single local darlex_data.json (accounts removed).
            DataStore.save(st.copy(screenedCalls = ScreenedCalls.add(st.screenedCalls, rec)), dir)
        } catch (_: Throwable) {
            false
        }
    }
}
