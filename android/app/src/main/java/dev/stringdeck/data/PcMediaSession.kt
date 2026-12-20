package dev.stringdeck.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.stringdeck.MainActivity
import dev.stringdeck.R

/**
 * Shows what the PC is playing in the phone's own media controls (notification shade, lock screen, and headphone
 * buttons), and sends their taps back to the PC. Media notifications need no notification permission.
 */
class PcMediaSession(private val ctx: Context, private val send: (String, Map<String, Any>) -> Unit) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val session = MediaSession(ctx, "StringDeck-PC").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = send("media_play", emptyMap())
            override fun onPause() = send("media_pause", emptyMap())
            override fun onSkipToNext() = send("media_next", emptyMap())
            override fun onSkipToPrevious() = send("media_prev", emptyMap())
            override fun onFastForward() = send("media_skip", mapOf("by" to 10))
            override fun onRewind() = send("media_skip", mapOf("by" to -10))
            override fun onSeekTo(pos: Long) = send("media_seek", mapOf("pos" to pos / 1000.0))
        })
    }
    private var shown = false
    private var lastMeta: Triple<String, String, Bitmap?>? = null

    // Buttons in the notification itself (older Android versions draw these; newer ones use the session).
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACT_TOGGLE -> send("media_toggle", emptyMap())
                ACT_NEXT -> send("media_next", emptyMap())
                ACT_PREV -> send("media_prev", emptyMap())
            }
        }
    }

    init {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playing on your PC", NotificationManager.IMPORTANCE_LOW).apply {
            description = "What your PC is playing, with controls"
            setShowBadge(false)
        })
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter().apply { addAction(ACT_TOGGLE); addAction(ACT_NEXT); addAction(ACT_PREV) },
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun update(m: MediaState?, art: Bitmap?) {
        if (m == null || !m.active || (m.title.isBlank() && m.artist.isBlank())) {
            if (shown) nm.cancel(NOTE_ID)
            shown = false
            session.isActive = false
            return
        }
        val meta = Triple(m.title, m.artist, art)
        if (meta != lastMeta || !shown) {
            lastMeta = meta
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, m.title.ifBlank { m.app })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, m.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, m.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (m.canSeek) (m.dur * 1000).toLong() else -1L)
                .apply { if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art) }
                .build())
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
        if (m.canNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (m.canPrev) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (m.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(actions)
            .setState(if (m.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                (m.posNow() * 1000).toLong(), if (m.playing) m.rate.toFloat() else 0f, SystemClock.elapsedRealtime())
            .build())
        session.isActive = true

        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(icon: Int, label: String, action: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(ctx, icon), label,
            PendingIntent.getBroadcast(ctx, action.hashCode(), Intent(action).setPackage(ctx.packageName), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        val note = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_media)
            .setContentTitle(m.title.ifBlank { m.app })
            .setContentText(listOf(m.artist, "on your PC · ${m.app}").filter { it.isNotBlank() }.joinToString(" · "))
            .setSubText("String Deck")
            .apply { if (art != null) setLargeIcon(art) }
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(m.playing)
            .addAction(act(android.R.drawable.ic_media_previous, "Previous", ACT_PREV))
            .addAction(act(if (m.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (m.playing) "Pause" else "Play", ACT_TOGGLE))
            .addAction(act(android.R.drawable.ic_media_next, "Next", ACT_NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        runCatching { nm.notify(NOTE_ID, note); shown = true }
    }

    fun release() {
        runCatching { ctx.unregisterReceiver(receiver) }
        nm.cancel(NOTE_ID)
        session.release()
    }

    private companion object {
        const val CHANNEL = "pc_media"
        const val NOTE_ID = 4201
        const val ACT_TOGGLE = "dev.stringdeck.media.TOGGLE"
        const val ACT_NEXT = "dev.stringdeck.media.NEXT"
        const val ACT_PREV = "dev.stringdeck.media.PREV"
    }
}
