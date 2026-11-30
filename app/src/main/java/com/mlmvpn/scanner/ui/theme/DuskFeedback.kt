package com.mlmvpn.scanner.ui.theme

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mlmvpn.scanner.R

/**
 * Shared app feedback for code that has no Compose callback at its call site.
 *
 * While the Soft Dusk host is composed, messages use its DuskSnackbar. Startup, widget, tile and
 * service messages wait briefly for that host; if none appears, they become a private app
 * notification instead of an unthemed Android Toast.
 */
object DuskFeedback {
    private const val CHANNEL_ID = "dusk_feedback"
    private const val NOTIFICATION_ID = 0x4455534B
    private const val HOST_WAIT_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val pending = mutableListOf<PendingMessage>() // main-thread only

    @Volatile
    private var snackbarAction: ((String) -> Unit)? = null

    private class PendingMessage(
        val context: Context,
        val message: String,
    ) {
        lateinit var timeout: Runnable
    }

    /** Show via DuskSnackbar when its host is available, otherwise notify after a short grace. */
    fun show(context: Context, message: String) {
        val app = context.applicationContext
        main.post {
            val action = snackbarAction
            if (action != null) {
                action(message)
                return@post
            }

            val queued = PendingMessage(app, message)
            queued.timeout = Runnable {
                if (pending.remove(queued)) notify(app, message)
            }
            pending += queued
            main.postDelayed(queued.timeout, HOST_WAIT_MS)
        }
    }

    internal fun bind(action: (String) -> Unit) {
        main.post {
            snackbarAction = action
            val waiting = pending.toList()
            pending.clear()
            waiting.forEach { queued ->
                main.removeCallbacks(queued.timeout)
                action(queued.message)
            }
        }
    }

    internal fun unbind(action: (String) -> Unit) {
        main.post {
            if (snackbarAction === action) snackbarAction = null
        }
    }

    private fun notify(context: Context, message: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java)
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            context.getString(R.string.dusk_feedback_channel),
                            NotificationManager.IMPORTANCE_DEFAULT,
                        ).apply {
                            description = context.getString(R.string.dusk_feedback_channel_desc)
                        },
                    )
                }
            }

            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val contentIntent = launchIntent?.let {
                PendingIntent.getActivity(
                    context,
                    0,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
            contentIntent?.let(builder::setContentIntent)
            notifications.notify(NOTIFICATION_ID, builder.build())
        }
    }
}
