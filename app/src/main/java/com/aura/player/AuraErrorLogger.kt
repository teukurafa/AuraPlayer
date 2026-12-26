package com.aura.player

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AuraErrorLogger {
    private const val LOG_FILE_NAME = "aura_error.log"
    private const val MAX_LOG_SIZE_BYTES = 128 * 1024L // 128 KB

    private val lock = Any()
    @Volatile
    private var isInitialized = false

    fun init(context: Context) {
        if (isInitialized) return
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                log(
                    context = appContext,
                    tag = "CRASH",
                    message = "Uncaught exception di thread '${thread.name}'",
                    throwable = throwable
                )
            } catch (_: Exception) {
                // Pastikan handler asli tetap terpanggil
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        isInitialized = true
    }

    fun log(
        context: Context,
        tag: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val appContext = context.applicationContext
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
            .format(Date())

        val sb = StringBuilder()
        sb.append("[$timestamp] [$tag] ")
        sb.append("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) | ")
        sb.append("${Build.MANUFACTURER} ${Build.MODEL}\n")
        sb.append("Pesan: $message\n")

        if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sb.append(sw.toString())
        }
        sb.append("--------------------------------------------------\n")

        synchronized(lock) {
            val file = getLogFile(appContext)
            if (file.exists() && file.length() > MAX_LOG_SIZE_BYTES) {
                trimOldLogs(file)
            }
            file.appendText(sb.toString())
        }
    }

    fun readLogs(context: Context): String {
        val appContext = context.applicationContext
        return synchronized(lock) {
            val file = getLogFile(appContext)
            if (!file.exists() || file.length() == 0L) {
                ""
            } else {
                runCatching { file.readText() }.getOrDefault("")
            }
        }
    }

    fun clearLogs(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val file = getLogFile(appContext)
            if (file.exists()) {
                runCatching { file.writeText("") }
            }
        }
    }

    fun getLogFile(context: Context): File {
        return File(context.applicationContext.filesDir, LOG_FILE_NAME)
    }

    private fun trimOldLogs(file: File) {
        runCatching {
            val content = file.readText()
            val keepFrom = (content.length / 2).coerceAtLeast(0)
            val nextEntry = content.indexOf("--------------------------------------------------\n", keepFrom)
            val trimmed = if (nextEntry != -1) {
                content.substring(nextEntry + 51)
            } else {
                content.takeLast((MAX_LOG_SIZE_BYTES / 2).toInt())
            }
            file.writeText(trimmed)
        }
    }
}
