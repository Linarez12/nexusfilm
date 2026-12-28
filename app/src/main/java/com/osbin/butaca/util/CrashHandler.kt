package com.osbin.butaca.util

import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Maneja excepciones no capturadas y las reporta a Firebase Crashlytics (portado de Nexus).
 */
class CrashHandler private constructor() : Thread.UncaughtExceptionHandler {

    companion object {
        private const val TAG = "CrashHandler"
        private var defaultHandler: Thread.UncaughtExceptionHandler? = null

        fun initialize() {
            if (defaultHandler != null) return
            defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler(CrashHandler())
        }
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val stackTrace = StringWriter()
            throwable.printStackTrace(PrintWriter(stackTrace))
            Log.e(TAG, "CRASH [${thread.name}]: ${throwable.message}\n$stackTrace")
            runCatching {
                FirebaseCrashlytics.getInstance().recordException(throwable)
            }
        } catch (_: Throwable) {
        } finally {
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
