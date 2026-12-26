package lolz.planetofangels.fossick

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper

// Listens to the phone's own sound after Fossick has closed. Android only allows that as a
// screen recording, but no picture is ever taken. The song comes as a notification.
class ListenService : Service() {
    private var music: Music? = null
    private var projection: MediaProjection? = null
    private val notes get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            COPY -> {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", intent.getStringExtra("text")))
                notes.cancel(FOUND)
                if (music == null) stopSelf()
            }
            STOP -> stopSelf()
            START -> begin(intent)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(intent: Intent) {
        notes.createNotificationChannel(NotificationChannel("listening", "Listening", NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel("song", "Song found", NotificationManager.IMPORTANCE_HIGH))
        startForeground(LISTENING, listening("Waiting for sound…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        if (music != null) return
        notes.cancel(FOUND)
        @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("data")
        val p = runCatching { getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data!!) }.getOrNull()
        if (p == null) { tell(Music.Result(null, "", "", "Android didn't allow recording the sound")); return stopSelf() }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() = stopSelf() }, Handler(Looper.getMainLooper()))
        val tor = Prefs(this).torMusic
        if (tor) Tor.start(this)
        music = Music(applicationContext, tor, p, { notes.notify(LISTENING, listening(it)) }) { tell(it); stopSelf() }.also { it.start() }
    }

    override fun onDestroy() {
        music?.stop()
        projection?.stop()
        Tor.stopLater()
        super.onDestroy()
    }

    private fun listening(text: String) = Notification.Builder(this, "listening").setSmallIcon(R.drawable.ic_music_note)
        .setContentTitle(text).setOngoing(true).setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(Notification.Action.Builder(null, "Stop", own(STOP, null)).build()).build()

    private fun tell(r: Music.Result) {
        val b = Notification.Builder(this, "song").setSmallIcon(R.drawable.ic_music_note).setAutoCancel(true)
        if (r.title == null) b.setContentTitle("Song not found").setContentText(r.problem).setStyle(Notification.BigTextStyle().bigText(r.problem))
        else {
            Songs.add(this, r.title, r.artist)
            val text = listOf(r.title, r.artist).filter { it.isNotBlank() }.joinToString(" - ")
            val copy = own(COPY, text)
            val search = PendingIntent.getActivity(this, 0, CircleActivity.searching(this, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.setContentTitle(r.title).setContentText(r.artist).setContentIntent(search).addAction(Notification.Action.Builder(null, "Copy", copy).build())
        }
        notes.notify(FOUND, b.build())
    }

    private fun own(action: String, text: String?) = PendingIntent.getService(this, 0, Intent(this, ListenService::class.java).setAction(action).putExtra("text", text),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val START = "start"
        private const val STOP = "stop"
        private const val COPY = "copy"
        private const val LISTENING = 1
        private const val FOUND = 2

        fun start(context: Context, allowed: Intent) {
            context.startForegroundService(Intent(context, ListenService::class.java).setAction(START).putExtra("data", allowed))
        }
    }
}
