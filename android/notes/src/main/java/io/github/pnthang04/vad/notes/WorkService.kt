package io.github.pnthang04.vad.notes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TaskStackBuilder
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Keeps the app running with the screen off while it records or still has sentences to write down. */
internal class WorkService : Service() {
    private val app get() = application as NotesApp
    private lateinit var wakeLock: PowerManager.WakeLock
    private var shown: List<Any?>? = null
    private var recording: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.work_channel), NotificationManager.IMPORTANCE_LOW))
        }
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "notes:work")
        wakeLock.acquire(LONGEST_MS)
        app.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The system expects a notification after every start, even when the work has just ended.
        recording = null
        show()
        if (intent?.action == STOP) app.recorder.stop()
        refresh()
        return START_NOT_STICKY
    }

    /** Shows the current work, or ends the service when there is none. */
    fun refresh() {
        if (recording == null) return
        if (app.recorder.active || app.scribe.busy) return show()
        app.service = null
        stopSelf()
    }

    private fun show() {
        val recorder = app.recorder
        val id = recorder.id ?: app.scribe.current
        val waiting = id?.let { app.library[it] }?.waiting ?: 0
        val content = listOf(recorder.active, recorder.state == Recorder.State.INTERRUPTED, id, if (recorder.active) 0 else waiting)
        if (recording == recorder.active) {
            if (content != shown) getSystemService(NotificationManager::class.java).notify(ID, notification(id, waiting))
        } else {
            recording = recorder.active
            val notification = notification(id, waiting)
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(ID, notification, if (recorder.active) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else startForeground(ID, notification)
        }
        shown = content
    }

    private fun notification(id: Long?, waiting: Int): Notification {
        val recorder = app.recorder
        val screen = if (id != null) Intent(this, NoteActivity::class.java).putExtra(NoteActivity.ID, id)
            else Intent(this, NotesActivity::class.java)
        val open = TaskStackBuilder.create(this).addNextIntentWithParentStack(screen)
            .getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION") // Channels need API 26.
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.ic_microphone).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
        if (recorder.active) {
            val stop = PendingIntent.getService(this, 1, Intent(this, WorkService::class.java).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE)
            builder.setContentTitle(getString(R.string.recording)).addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_microphone),
                getString(R.string.stop), stop).build())
            if (recorder.state == Recorder.State.INTERRUPTED) builder.setContentText(getString(R.string.interrupted))
            else builder.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - recorder.milliseconds)
        } else {
            builder.setContentTitle(getString(R.string.work_title))
            if (waiting > 0) builder.setContentText(resources.getQuantityString(R.plurals.waiting, waiting, waiting))
        }
        return builder.build()
    }

    /** Android 15 limits this kind of work to some hours a day. The rest continues when the app is opened. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        app.service = null
        stopSelf()
    }

    override fun onDestroy() {
        if (app.service === this) app.service = null
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "work"
        const val STOP = "io.github.pnthang04.vad.notes.STOP"
        const val ID = 1
        const val LONGEST_MS = 12L * 60 * 60 * 1000
    }
}
