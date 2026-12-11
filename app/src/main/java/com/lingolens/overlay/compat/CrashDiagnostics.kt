package com.lingolens.overlay.compat

import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight local crash & error recorder so any exception on a real device
 * (e.g. Samsung S25 Ultra / Android 17 / One UI 9.0) is preserved and viewable in the UI.
 */
object CrashDiagnostics {

    private const val PREFS_NAME = "lingolens_crash_diag"
    private const val KEY_LAST_ERROR = "last_error"

    fun installUncaughtHandler(context: Context) {
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                recordError(appCtx, "Uncaught on ${thread.name}", throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun recordError(context: Context, stage: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val stack = sw.toString().lineSequence().take(12).joinToString("\n")
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = "[$time] $stage (${Build.MODEL} API ${Build.VERSION.SDK_INT}):\n$stack"
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_ERROR, entry)
            .commit()
    }

    fun recordMessage(context: Context, stage: String, detail: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = "[$time] $stage: $detail"
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_ERROR, entry)
            .apply()
    }

    fun getLastError(context: Context): String? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_ERROR, null)
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LAST_ERROR)
            .apply()
    }
}
