package com.projectconnect.emergency

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*

const val ACTION_SHOW = "com.projectconnect.emergency.SHOW"
const val ACTION_STOP = "com.projectconnect.emergency.STOP"
const val EX_ID = "id"
const val EX_TITLE = "title"
const val EX_BODY = "body"
const val EX_URGENT = "urgent"
private const val CH_URGENT = "urgent_v1"
private const val CH_NORMAL = "normal_v1"
private const val NOTIF_ID = 42

fun ensureChannels(ctx: Context) {
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (nm.getNotificationChannel(CH_URGENT) == null) {
        nm.createNotificationChannel(
            NotificationChannel(CH_URGENT, "Urgent alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setSound(null, null) // the alarm is played by AlarmController
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }
    if (nm.getNotificationChannel(CH_NORMAL) == null) {
        nm.createNotificationChannel(
            NotificationChannel(CH_NORMAL, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }
}

/** Show an alert on this phone. Urgent = alarm + flash + vibration; normal = loud notification. */
fun showAlert(ctx: Context, id: String, title: String, body: String, urgent: Boolean) {
    ensureChannels(ctx)
    AlertState.current.value = AlertInfo(id, title, body, urgent)
    if (urgent) {
        AlertState.stopRequested = false
        val i = Intent(ctx, AlertService::class.java).setAction(ACTION_SHOW)
            .putExtra(EX_ID, id).putExtra(EX_TITLE, title).putExtra(EX_BODY, body).putExtra(EX_URGENT, true)
        try {
            ContextCompat.startForegroundService(ctx, i)
            return
        } catch (_: Exception) { /* fall through to a plain notification */ }
    }
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.notify(NOTIF_ID, buildNotification(ctx, id, title, body, urgent))
}

private fun openIntent(ctx: Context, id: String, title: String, body: String, urgent: Boolean): PendingIntent {
    val i = Intent(ctx, AlarmActivity::class.java)
        .putExtra(EX_ID, id).putExtra(EX_TITLE, title).putExtra(EX_BODY, body).putExtra(EX_URGENT, urgent)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private fun buildNotification(ctx: Context, id: String, title: String, body: String, urgent: Boolean): Notification {
    val open = openIntent(ctx, id, title, body, urgent)
    val b = NotificationCompat.Builder(ctx, if (urgent) CH_URGENT else CH_NORMAL)
        .setSmallIcon(R.drawable.ic_launcher)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(open)
        .setAutoCancel(!urgent)
        .setDefaults(if (urgent) 0 else Notification.DEFAULT_ALL)
    if (urgent) {
        b.setFullScreenIntent(open, true)
        val stop = PendingIntent.getService(
            ctx, 1, Intent(ctx, AlertService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        b.addAction(0, "Stop alarm", stop).setOngoing(true)
    }
    return b.build()
}

/** Foreground service that rings the alarm on the student's phone for up to 60 seconds. */
class AlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AlertState.stopRequested = true
            return START_NOT_STICKY
        }
        val id = intent?.getStringExtra(EX_ID).orEmpty()
        val title = intent?.getStringExtra(EX_TITLE).orEmpty()
        val body = intent?.getStringExtra(EX_BODY).orEmpty()
        ensureChannels(this)
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(this, id, title, body, true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        job?.cancel()
        job = scope.launch {
            val alarm = AlarmController(this@AlertService)
            AlertState.alarmActive.value = true
            alarm.start()
            val began = System.currentTimeMillis()
            while (!AlertState.stopRequested && System.currentTimeMillis() - began < 60_000) {
                alarm.toggleTorch()
                delay(400)
            }
            alarm.stop()
            AlertState.alarmActive.value = false
            stopForeground(STOP_FOREGROUND_DETACH)
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(this@AlertService, id, title, body, false))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
