package dev.omalauncher.direct

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import dev.omalauncher.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DirectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            DirectRuntime.active()?.requestStop()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.direct_notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (watch == null) {
            watch =
                scope.launch {
                    DirectRuntime.active()?.state?.collect { manager.notify(ID, build(it)) }
                }
        }
        return START_NOT_STICKY
    }

    private fun build(state: DirectRuntime.State? = DirectRuntime.active()?.state?.value): Notification {
        val text =
            when (state?.phase) {
                DirectRuntime.Phase.Provisioning, DirectRuntime.Phase.Booting -> getString(R.string.direct_notification_booting)
                DirectRuntime.Phase.Stopping -> getString(R.string.direct_notification_stopping)
                else -> getString(R.string.direct_notification_running)
            }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, DirectActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, DirectService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification
            .Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.direct_app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_notification),
                    getString(R.string.direct_stop_debian),
                    stop,
                ).build(),
            )
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "direct"
        private const val ID = 1
        const val ACTION_STOP = "dev.omalauncher.direct.action.STOP"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, DirectService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DirectService::class.java))
        }
    }
}
