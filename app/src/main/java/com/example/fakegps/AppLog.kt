package com.example.fakegps

import android.content.Context
import android.util.Log
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.android.core.SentryAndroid

object AppLog {
    private const val DEFAULT_TAG = "FakeGPS"

    fun init(context: Context) {
        val dsn = BuildConfig.SENTRY_DSN.trim()
        if (dsn.isEmpty()) return
        try {
            SentryAndroid.init(context) { options ->
                options.dsn = dsn
                options.environment = if (BuildConfig.DEBUG) "debug" else "release"
                options.tracesSampleRate = 0.0
                options.isEnableUncaughtExceptionHandler = true
                options.isAnrEnabled = true
                options.isAttachScreenshot = false
                options.isAttachViewHierarchy = false
                options.setDiagnosticLevel(SentryLevel.WARNING)
            }
        } catch (e: Exception) {
            Log.e(DEFAULT_TAG, "Sentry init failed", e)
            LogCollector.append("E", DEFAULT_TAG, "Sentry init failed", e)
        }
    }

    fun info(message: String, tag: String = DEFAULT_TAG) {
        Log.i(tag, message)
        LogCollector.append("I", tag, message, null)
        if (Sentry.isEnabled()) {
            Sentry.addBreadcrumb(message, tag)
        }
    }

    fun warn(message: String, throwable: Throwable? = null, tag: String = DEFAULT_TAG) {
        Log.w(tag, message, throwable)
        LogCollector.append("W", tag, message, throwable)
        if (!Sentry.isEnabled()) return
        if (throwable != null) {
            Sentry.captureException(throwable) { scope ->
                scope.setTag("component", tag)
                scope.setExtra("message", message)
            }
        } else {
            Sentry.captureMessage(message, SentryLevel.WARNING) { scope ->
                scope.setTag("component", tag)
            }
        }
    }

    fun error(message: String, throwable: Throwable? = null, tag: String = DEFAULT_TAG) {
        Log.e(tag, message, throwable)
        LogCollector.append("E", tag, message, throwable)
        if (!Sentry.isEnabled()) return
        if (throwable != null) {
            Sentry.captureException(throwable) { scope ->
                scope.setTag("component", tag)
                scope.setExtra("message", message)
            }
        } else {
            Sentry.captureMessage(message, SentryLevel.ERROR) { scope ->
                scope.setTag("component", tag)
            }
        }
    }
}
