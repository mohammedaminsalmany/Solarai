package app.darlex.workspace

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.camera.core.CameraXConfig
import app.darlex.workspace.ui.CameraEngineConfig

/**
 * Records uncaught exceptions into filesDir/last_crash.txt (never looping) and then
 * delegates to the platform's default handler so Android's normal crash flow is preserved.
 * On the next launch DarlexViewModel reads that file and MainActivity shows a dismissible
 * crash dialog with a Copy button.
 */
class DarlexApp : Application(), CameraXConfig.Provider {
    /**
     * v2.7.3 — hand CameraX its configuration directly instead of letting it reflectively read the
     * MetadataHolderService manifest meta-data (Camera2 backend, explicit Camera2Config.defaultConfig()).
     */
    override fun getCameraXConfig(): CameraXConfig = CameraEngineConfig.config()

    // v2.8.1 — English-only UI: wrap the Application base context in en-US + LTR so Android
    // never swaps resource strings or formats numbers in Persian/Arabic-Indic digits.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleLock.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        LocaleLock.applyProcessDefault()
        try { BrowserPageReader.initialize(this) } catch (_: Throwable) {}
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sb = StringBuilder()
                sb.append("Time: ").append(java.util.Date().toString()).append("\n")
                sb.append("Thread: ").append(thread.name).append("\n")
                sb.append("App: Solar ").append(BuildConfig.VERSION_NAME)
                    .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                    .append(" — Android ").append(Build.VERSION.RELEASE)
                    .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n")
                sb.append(Log.getStackTraceString(throwable))
                DataStore.writeCrash(filesDir, sb.toString())
            } catch (_: Throwable) {}
            if (previous != null) {
                try {
                    previous.uncaughtException(thread, throwable)
                } catch (_: Throwable) {
                    try { android.os.Process.killProcess(android.os.Process.myPid()) } catch (_: Throwable) {}
                }
            } else {
                try { android.os.Process.killProcess(android.os.Process.myPid()) } catch (_: Throwable) {}
            }
        }
    }
}
