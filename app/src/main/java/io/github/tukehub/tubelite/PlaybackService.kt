package io.github.tukehub.tubelite

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.SystemClock

/**
 * Tweak 5 and 6: keeps the app alive while a video plays in the background,
 * and shows play/pause controls in the notification shade and on the lock screen.
 */
class PlaybackService : Service() {

    private lateinit var session: MediaSession
    private var playing = false
    private var title = ""
    private var positionMs = -1L
    private var durationMs = 0L
    private var rate = 1f
    private var positionAt = 0L

    override fun onCreate() {
        super.onCreate()
        running = true
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "ArTube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = Player.command("play")
                override fun onPause() = Player.command("pause")
                override fun onStop() = stopPlayback()
                override fun onSeekTo(pos: Long) {
                    // Move the bar at once; the page confirms a moment later.
                    positionMs = pos
                    positionAt = SystemClock.elapsedRealtime()
                    updateSession()
                    Player.command("seek", pos)
                }
                override fun onSkipToNext() = Player.command("next")
                override fun onSkipToPrevious() = Player.command("prev")
                override fun onFastForward() = Player.command("forward")
                override fun onRewind() = Player.command("back")
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> Player.command("play")
            ACTION_PAUSE -> Player.command("pause")
            ACTION_STOP -> {
                stopPlayback()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                playing = intent.getBooleanExtra(EXTRA_PLAYING, false)
                title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                positionMs = intent.getLongExtra(EXTRA_POSITION, -1L)
                durationMs = intent.getLongExtra(EXTRA_DURATION, 0L)
                rate = intent.getFloatExtra(EXTRA_RATE, 1f)
                positionAt = intent.getLongExtra(EXTRA_POSITION_AT, 0L)
            }
        }
        updateSession()
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        return START_NOT_STICKY
    }

    private fun stopPlayback() {
        Player.command("pause")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateSession() {
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title.ifBlank { getString(R.string.app_name) })
        if (durationMs > 0) meta.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        session.setMetadata(meta.build())
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_FAST_FORWARD or
                        PlaybackState.ACTION_REWIND
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    if (positionMs >= 0) positionMs else PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) rate else 0f,
                    if (positionAt > 0) positionAt else SystemClock.elapsedRealtime()
                )
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggle = if (playing) {
            action(android.R.drawable.ic_media_pause, getString(R.string.pause), ACTION_PAUSE, 1)
        } else {
            action(android.R.drawable.ic_media_play, getString(R.string.play), ACTION_PLAY, 2)
        }
        val close = action(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.close), ACTION_STOP, 3)

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title.ifBlank { getString(R.string.app_name) })
            .setContentIntent(openApp)
            .setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(toggle)
            .addAction(close)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    private fun action(icon: Int, label: String, action: String, requestCode: Int): Notification.Action {
        val pending = PendingIntent.getService(
            this, requestCode,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), label, pending).build()
    }

    override fun onDestroy() {
        running = false
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_UPDATE = "tubelite.UPDATE"
        const val ACTION_PLAY = "tubelite.PLAY"
        const val ACTION_PAUSE = "tubelite.PAUSE"
        const val ACTION_STOP = "tubelite.STOP"
        const val EXTRA_PLAYING = "playing"
        const val EXTRA_TITLE = "title"
        const val EXTRA_POSITION = "position"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_RATE = "rate"
        const val EXTRA_POSITION_AT = "position_at"
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1

        @Volatile
        var running = false
    }
}
