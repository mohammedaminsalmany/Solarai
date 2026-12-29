package app.solar.wear

import android.app.Application
import java.util.Locale

/**
 * Solar for Wear OS — application entry. Locks the process to English (Locale.US) so every
 * number, date and time renders with Western digits and the UI stays English-only.
 */
class SolarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Locale.setDefault(Locale.US)
    }
}
