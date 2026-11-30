package com.mlmvpn.scanner.engines.rstaspoof

import android.content.Context
import android.util.Log

/** In-memory bounded log with optional private app-file persistence. */
object SniLog {
    const val PREF_NO_PERSISTENT = "sni_no_persistent_logs"
    private const val FILE_NAME = "rstaspoof.log"
    private const val MAX_MEMORY_LINES = 2_000
    private const val MAX_FILE_BYTES = 512 * 1024
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    @Volatile private var appContext: Context? = null

    fun configure(context: Context) { appContext = context.applicationContext }

    fun noPersistent(context: Context = requireNotNull(appContext)): Boolean =
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_NO_PERSISTENT, false)

    fun setNoPersistent(context: Context, enabled: Boolean) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(PREF_NO_PERSISTENT, enabled).apply()
        synchronized(lock) {
            if (enabled) logFile(context).delete()
        }
        write(context, if (enabled) "persistent logs disabled" else "persistent logs enabled")
    }

    fun write(context: Context?, message: String) {
        val line = "${System.currentTimeMillis()} $message"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_MEMORY_LINES) lines.removeFirst()
            val ctx = context?.applicationContext ?: appContext
            if (ctx != null && !noPersistent(ctx)) {
                runCatching {
                    val file = logFile(ctx)
                    file.parentFile?.mkdirs()
                    file.appendText(line + "\n")
                    if (file.length() > MAX_FILE_BYTES) {
                        val tail = file.readLines().takeLast(1_000)
                        file.writeText(tail.joinToString("\n", postfix = "\n"))
                    }
                }
            }
        }
        Log.d("SniFront", message)
    }

    fun lastLines(context: Context? = appContext, count: Int = 200): List<String> = synchronized(lock) {
        val ctx = context?.applicationContext
        val fromFile = if (ctx != null && !noPersistent(ctx)) runCatching { logFile(ctx).readLines() }.getOrDefault(emptyList()) else emptyList()
        (if (fromFile.isNotEmpty()) fromFile else lines.toList()).takeLast(count.coerceIn(1, 2_000))
    }

    fun clear(context: Context? = appContext) {
        synchronized(lock) {
            lines.clear()
            context?.let { runCatching { logFile(it.applicationContext).delete() } }
        }
    }

    private fun logFile(context: Context) = java.io.File(context.filesDir, FILE_NAME)
}
