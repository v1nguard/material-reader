package com.voicereader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.voicereader.MainActivity
import com.voicereader.R

/**
 * Two-way pipe between the Compose reader and [TtsMediaService]:
 * ReaderScreen pushes display state + action callbacks in, the service
 * reports transport actions (notification buttons / lock screen / headset)
 * back through the same callbacks. A plain object keeps both sides in one
 * process without binding machinery.
 */
object TtsMediaBridge {

    /** Live service instance while it runs; null when stopped. */
    @Volatile
    var service: TtsMediaService? = null

    // --- display state pushed by the reader ---
    @Volatile var title: String = ""
    @Volatile var subtitle: String = ""
    @Volatile var progress: String = ""
    @Volatile var cover: Bitmap? = null
    @Volatile var playing: Boolean = false

    // --- transport callbacks registered by the reader ---
    @Volatile var onPlayPause: (() -> Unit)? = null
    @Volatile var onPrevious: (() -> Unit)? = null
    @Volatile var onNext: (() -> Unit)? = null
    @Volatile var onStop: (() -> Unit)? = null

    /** Reader screen went away — nothing may call into a dead composition. */
    fun clear() {
        onPlayPause = null
        onPrevious = null
        onNext = null
        onStop = null
    }
}

/**
 * Media playback foreground service behind the TTS notification.
 *
 * Started when TTS begins and updated on every state/metadata change.
 * Its `Stop` action only PAUSES: the player stays in the shade (Play in
 * the center, STATE_PAUSED) and the next Play resumes from the very same
 * paragraph. The notification is dismissed only when the user closes the
 * in-app voice player or leaves the reader (both go through the reader
 * screen). The notification carries Book Title, chapter line and the
 * cover bitmap (launcher icon fallback) with four actions bound to the
 * reader's own TTS functions: Previous, Play/Pause, Next, Stop.
 */
class TtsMediaService : Service() {

    private var session: MediaSessionCompat? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSessionCompat(this, "tts-reader").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (!TtsMediaBridge.playing) TtsMediaBridge.onPlayPause?.invoke()
                }

                override fun onPause() {
                    if (TtsMediaBridge.playing) TtsMediaBridge.onPlayPause?.invoke()
                }

                override fun onSkipToPrevious() {
                    TtsMediaBridge.onPrevious?.invoke()
                }

                override fun onSkipToNext() {
                    TtsMediaBridge.onNext?.invoke()
                }

                override fun onStop() {
                    TtsMediaBridge.onStop?.invoke()
                }
            })
            isActive = true
        }
        TtsMediaBridge.service = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> TtsMediaBridge.onPlayPause?.invoke()
            ACTION_PREVIOUS -> TtsMediaBridge.onPrevious?.invoke()
            ACTION_NEXT -> TtsMediaBridge.onNext?.invoke()
            ACTION_STOP -> {
                // Stop = PAUSE IN PLACE — never dismiss here. The reader
                // drops the utterance but keeps book/chapter/paragraph;
                // we re-publish a PAUSED session and rebuild the
                // notification so the center button shows Play and the
                // player stays in the shade, ready to resume exactly
                // where it left off.
                val onStop = TtsMediaBridge.onStop
                if (onStop == null) {
                    // no reader left to resume into — nothing to control
                    promote() // this intent may be what started us (O+ contract)
                    stopEverything()
                    return START_NOT_STICKY
                }
                onStop() // tts.pause() — progress preserved
                TtsMediaBridge.playing = false // the pause is real — reflect it at once
                promote() // rebuilds the notification: center button → Play
                publishSessionState() // STATE_PAUSED for lock screen / routes
                return START_NOT_STICKY
            }
        }
        // (re)enter the foreground with the freshest state
        promote()
        publishSessionState()
        return START_NOT_STICKY
    }

    /** Idempotent startForeground with the current notification + type. */
    private fun promote() {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIF_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        TtsMediaBridge.service = null
        runCatching { session?.release() }
        session = null
        super.onDestroy()
    }

    /** Rebuilds the notification in place (same id, stays foreground). */
    fun refresh() {
        promote()
        publishSessionState()
    }

    private fun stopEverything() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun publishSessionState() {
        val s = session ?: return
        val b = TtsMediaBridge
        s.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                )
                .setState(
                    if (b.playing) PlaybackStateCompat.STATE_PLAYING
                    else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    if (b.playing) 1f else 0f
                )
                .build()
        )
        s.setMetadata(
            android.support.v4.media.MediaMetadataCompat.Builder()
                .putString(
                    android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE,
                    b.title
                )
                .putString(
                    android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST,
                    b.subtitle
                )
                .putBitmap(
                    android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART,
                    b.cover ?: appIcon()
                )
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val b = TtsMediaBridge
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionIntent(action: String): PendingIntent {
            val intent = Intent(this, TtsMediaService::class.java).setAction(action)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            // O+ background-start rules: deliver through startForegroundService
            return if (Build.VERSION.SDK_INT >= 26) {
                PendingIntent.getForegroundService(this, action.hashCode(), intent, flags)
            } else {
                PendingIntent.getService(this, action.hashCode(), intent, flags)
            }
        }

        val style = MediaStyle()
            .setMediaSession(session?.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reader)
            .setContentTitle(b.title.ifEmpty { getString(R.string.app_name) })
            .setContentText(b.subtitle)
            .setSubText(b.progress.ifEmpty { null })
            .setLargeIcon(b.cover ?: appIcon())
            .setContentIntent(openApp)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(b.playing)
            .setShowWhen(false)
            .setStyle(style)
            .addAction(
                R.drawable.ic_notification_previous, "Previous",
                actionIntent(ACTION_PREVIOUS)
            )
            .addAction(
                if (b.playing) R.drawable.ic_notification_pause
                else R.drawable.ic_notification_play,
                if (b.playing) "Pause" else "Play",
                actionIntent(ACTION_PLAY_PAUSE)
            )
            .addAction(
                R.drawable.ic_notification_next, "Next",
                actionIntent(ACTION_NEXT)
            )
            .addAction(
                R.drawable.ic_notification_stop, "Stop",
                actionIntent(ACTION_STOP)
            )
            .build()
    }

    private fun appIcon(): Bitmap =
        runCatching {
            BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher)
        }.getOrNull() ?: Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Reading controls",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Play, pause and stop text-to-speech reading"
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "tts_playback"
        private const val NOTIF_ID = 42

        const val ACTION_PLAY_PAUSE = "com.voicereader.tts.PLAY_PAUSE"
        const val ACTION_PREVIOUS = "com.voicereader.tts.PREVIOUS"
        const val ACTION_NEXT = "com.voicereader.tts.NEXT"
        const val ACTION_STOP = "com.voicereader.tts.STOP"

        /** Brings the service up (foreground-safe: called while user is in-app). */
        fun start(context: Context) {
            val intent = Intent(context, TtsMediaService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        /** Stops the service and dismisses the notification. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, TtsMediaService::class.java)) }
        }

        /** Updates the running service in place; no-op when it isn't running. */
        fun update(context: Context) {
            TtsMediaBridge.service?.refresh()
        }
    }
}
