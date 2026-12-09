package net.tecwindow.a11yadbui.bridge.logging

import android.util.Log

object BridgeLogger {
    const val TAG = "A11yBridge"

    const val PRIORITY_VERBOSE = 2
    const val PRIORITY_DEBUG = 3
    const val PRIORITY_INFO = 4
    const val PRIORITY_WARN = 5
    const val PRIORITY_ERROR = 6

    var logHandler: (priority: Int, tag: String, message: String, throwable: Throwable?) -> Unit =
        { priority, tag, message, throwable ->
            try {
                when (priority) {
                    PRIORITY_DEBUG -> android.util.Log.d(tag, message, throwable)
                    PRIORITY_INFO -> android.util.Log.i(tag, message, throwable)
                    PRIORITY_WARN -> android.util.Log.w(tag, message, throwable)
                    PRIORITY_ERROR -> android.util.Log.e(tag, message, throwable)
                    else -> android.util.Log.v(tag, message, throwable)
                }
            } catch (_: Throwable) {
                // JVM environment fallback (e.g. during unit tests where android.util.Log is not mocked)
                val err = if (throwable != null) "\n${throwable.stackTraceToString()}" else ""
                println("[$tag] $message$err")
            }
        }

    fun d(message: String, tag: String = TAG) = logHandler(PRIORITY_DEBUG, tag, message, null)
    fun i(message: String, tag: String = TAG) = logHandler(PRIORITY_INFO, tag, message, null)
    fun w(message: String, throwable: Throwable? = null, tag: String = TAG) =
        logHandler(PRIORITY_WARN, tag, message, throwable)
    fun e(message: String, throwable: Throwable? = null, tag: String = TAG) =
        logHandler(PRIORITY_ERROR, tag, message, throwable)
}
