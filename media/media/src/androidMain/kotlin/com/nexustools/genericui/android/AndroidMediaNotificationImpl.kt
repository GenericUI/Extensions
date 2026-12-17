package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.appcompat.content.res.AppCompatResources
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaNotificationAction
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl
import kotlinx.coroutines.Job

private val catchLogger = NullLogger("genericui:media")

/**
 * Android `MediaSession` + `Notification.MediaStyle` + foreground `Service` implementation
 * of [MediaNotificationNativeImpl].
 */
class AndroidMediaNotificationImpl : MediaNotificationNativeImpl {

    private var channelId: String = "genericui_media_playback"
    private var channelName: String = "Media Playback"
    private var channelDescription: String = "Ongoing media playback and casting controls"

    private var currentMetadata: MediaSessionMetadata = MediaSessionMetadata(title = "")
    private var isPlaying: Boolean = false
    private var isBuffering: Boolean = false
    private var positionSeconds: Double = 0.0
    private var durationSeconds: Double = 0.0
    private var actions: List<MediaNotificationAction> = emptyList()

    private var onPlay: (() -> Unit)? = null
    private var onPause: (() -> Unit)? = null
    private var onTogglePlayPause: (() -> Unit)? = null
    private var onNext: (() -> Unit)? = null
    private var onPrevious: (() -> Unit)? = null
    private var onStop: (() -> Unit)? = null
    private var onSeekTo: ((Double) -> Unit)? = null
    private var onAction: ((String) -> Unit)? = null

    private data class SessionMetadataSnapshot(
        val metadata: MediaSessionMetadata,
        val durationMs: Long,
        val artworkBitmap: Bitmap?
    )

    private data class SessionPlaybackStateSnapshot(
        val stateCode: Int,
        val positionMs: Long,
        val playbackSpeed: Float
    )

    private data class NotificationStructuralSnapshot(
        val notificationId: Int,
        val channelId: String,
        val channelName: String,
        val title: String,
        val artist: String,
        val album: String,
        val artworkBitmap: Bitmap?,
        val isPlaying: Boolean,
        val isBuffering: Boolean,
        val isForegroundServiceBound: Boolean,
        val actions: List<MediaNotificationAction>
    )

    private var activeNotificationId: Int = 1001
    internal var isShowing: Boolean = false
        private set
    internal var boundService: Service? = null
        private set
    private var hostContext: Context? = null
    private var mediaSession: MediaSession? = null
    private var sessionActivitySet: Boolean = false
    private var lastSessionMetadataSnapshot: SessionMetadataSnapshot? = null
    private var lastSessionPlaybackStateSnapshot: SessionPlaybackStateSnapshot? = null
    private var lastPostedNotificationSnapshot: NotificationStructuralSnapshot? = null
    private var actionReceiver: BroadcastReceiver? = null
    private var receiverContext: Context? = null
    private var requestedArtworkUrl: String? = null
    @Volatile
    private var loadedArtworkUrl: String? = null
    @Volatile
    private var loadedArtworkBitmap: Bitmap? = null
    private var artworkLoadGeneration: Int = 0
    private var artworkLoadJob: Job? = null

    @Volatile
    var latestMediaMetadata: MediaMetadata? = null
        private set

    internal var latestPlaybackState: PlaybackState? = null
        private set

    internal var latestSessionActivity: PendingIntent? = null
        private set

    internal val currentMediaSession: MediaSession?
        get() = mediaSession

    internal var notificationPostCount: Int = 0
        private set

    internal var sessionMetadataSetCount: Int = 0
        private set

    internal var sessionPlaybackStateSetCount: Int = 0
        private set

    override fun configureChannel(channelId: String, channelName: String, description: String) {
        this.channelId = channelId
        this.channelName = channelName
        this.channelDescription = description
        resolveContext()?.let { ensureNotificationChannel(it) }
        refreshNotificationIfActive()
    }

    override fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double) {
        this.currentMetadata = metadata
        if (durationSeconds >= 0.0) {
            this.durationSeconds = durationSeconds
        }
        ensureArtworkLoadedFor(metadata.artworkUrl)
        refreshNotificationIfActive()
    }

    override fun updatePlaybackState(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionSeconds: Double,
        durationSeconds: Double
    ) {
        this.isPlaying = isPlaying
        this.isBuffering = isBuffering
        this.positionSeconds = positionSeconds.coerceAtLeast(0.0)
        this.durationSeconds = durationSeconds.coerceAtLeast(0.0)
        refreshNotificationIfActive()
    }

    override fun setActions(actions: List<MediaNotificationAction>) {
        this.actions = actions.toList()
        refreshNotificationIfActive()
    }

    override fun setCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onTogglePlayPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onStop: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?,
        onAction: ((String) -> Unit)?
    ) {
        this.onPlay = onPlay
        this.onPause = onPause
        this.onTogglePlayPause = onTogglePlayPause
        this.onNext = onNext
        this.onPrevious = onPrevious
        this.onStop = onStop
        this.onSeekTo = onSeekTo
        this.onAction = onAction
    }

    override fun show(notificationId: Int) {
        this.activeNotificationId = notificationId
        this.isShowing = true
        if (requestedArtworkUrl == null && currentMetadata.artworkUrl != null) {
            ensureArtworkLoadedFor(currentMetadata.artworkUrl)
        }
        refreshNotificationIfActive(forceNotify = true)
    }

    private fun buildFallbackForegroundNotification(context: Context): Notification {
        ensureNotificationChannel(context)
        val smallIcon = context.applicationInfo?.icon?.takeIf { it != 0 }
            ?: android.R.drawable.ic_media_play
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return builder.setSmallIcon(smallIcon)
            .setContentTitle(currentMetadata.title.ifBlank { channelName })
            .setContentText(currentMetadata.artist.ifBlank { currentMetadata.album })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    internal fun attachToService(
        service: Service,
        notificationId: Int,
        foregroundServiceType: Int? = null
    ): Boolean {
        this.activeNotificationId = notificationId
        this.isShowing = true
        this.boundService = service
        this.hostContext = service.applicationContext ?: service
        ensureNotificationChannel(service)
        if (requestedArtworkUrl == null && currentMetadata.artworkUrl != null) {
            ensureArtworkLoadedFor(currentMetadata.artworkUrl)
        }
        val session = ensureMediaSession(service)
        val notification = buildNotification(service, session) ?: buildFallbackForegroundNotification(service)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolvedForegroundServiceType =
                    foregroundServiceType ?: ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                service.startForeground(
                    notificationId,
                    notification,
                    resolvedForegroundServiceType
                )
            } else {
                service.startForeground(notificationId, notification)
            }
            lastPostedNotificationSnapshot = currentNotificationStructuralSnapshot()
            true
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            this.isShowing = false
            this.boundService = null
            lastPostedNotificationSnapshot = null
            false
        }
    }

    override fun cancel(notificationId: Int) {
        isShowing = false
        lastPostedNotificationSnapshot = null
        val service = boundService
        if (service != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    service.stopForeground(true)
                }
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
            boundService = null
        }
        val context = resolveContext() ?: return
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notificationId)
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
        }
    }

    private fun resolveContext(): Context? =
        boundService ?: hostContext ?: AndroidViewHandle.activeContext

    private fun currentNotificationStructuralSnapshot(): NotificationStructuralSnapshot =
        NotificationStructuralSnapshot(
            notificationId = activeNotificationId,
            channelId = channelId,
            channelName = channelName,
            title = currentMetadata.title,
            artist = currentMetadata.artist,
            album = currentMetadata.album,
            artworkBitmap = activeArtworkBitmap(),
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            isForegroundServiceBound = boundService != null,
            actions = actions
        )

    private fun refreshNotificationIfActive(forceNotify: Boolean = false) {
        if (!isShowing && boundService == null) return
        val context = resolveContext() ?: return
        try {
            val session = ensureMediaSession(context)
            val structuralSnapshot = currentNotificationStructuralSnapshot()
            if (!forceNotify && structuralSnapshot == lastPostedNotificationSnapshot) {
                return
            }
            val notification = buildNotification(context, session) ?: return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(activeNotificationId, notification)
            notificationPostCount++
            lastPostedNotificationSnapshot = structuralSnapshot
        } catch (caughtEx4: Throwable) {
            if (caughtEx4 is CancellationException) throw caughtEx4
            if (caughtEx4 is Error) throw caughtEx4
            catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
        }
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    channelId,
                    channelName,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = channelDescription
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            } catch (caughtEx5: Throwable) {
                if (caughtEx5 is CancellationException) throw caughtEx5
                if (caughtEx5 is Error) throw caughtEx5
                catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
            }
        }
    }

    private fun activeArtworkBitmap(): Bitmap? {
        val currentUrl = currentMetadata.artworkUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val bmp = loadedArtworkBitmap ?: return null
        if (bmp.isRecycled || loadedArtworkUrl != currentUrl) return null
        return bmp
    }

    private fun ensureArtworkLoadedFor(url: String?) {
        val trimmed = url?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmed == null) {
            artworkLoadJob?.cancel()
            artworkLoadJob = null
            artworkLoadGeneration++
            requestedArtworkUrl = null
            loadedArtworkUrl = null
            loadedArtworkBitmap = null
            return
        }
        if (trimmed == requestedArtworkUrl) {
            return
        }
        artworkLoadJob?.cancel()
        artworkLoadJob = null
        requestedArtworkUrl = trimmed
        val gen = ++artworkLoadGeneration
        loadedArtworkUrl = null
        loadedArtworkBitmap = null

        if (trimmed.startsWith("memory://", ignoreCase = true)) {
            val buf = ImageLoader.resolveMemoryBuffer(trimmed)
            val bmp = buf?.let { bufferToBitmap(it) }
            if (bmp != null) {
                loadedArtworkUrl = trimmed
                loadedArtworkBitmap = bmp
            }
            return
        }

        if (trimmed.startsWith("data:image/", ignoreCase = true) && trimmed.contains(";base64,")) {
            val bmp = try {
                val b64 = trimmed.substringAfter(";base64,")
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (caughtEx6: Throwable) {
                if (caughtEx6 is CancellationException) throw caughtEx6
                if (caughtEx6 is Error) throw caughtEx6
                catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}")
                null
            }
            if (bmp != null) {
                loadedArtworkUrl = trimmed
                loadedArtworkBitmap = bmp
            }
            return
        }

        if (trimmed.startsWith("android.resource://", ignoreCase = true)) {
            val ctx = resolveContext()
            val idPart = trimmed.substringAfterLast('/').toIntOrNull()
            val bmp = if (ctx != null && idPart != null && idPart != 0) {
                try {
                    val drawable = AppCompatResources.getDrawable(ctx, idPart)
                    if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
                        drawable.bitmap
                    } else if (drawable != null) {
                        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 512
                        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 512
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { out ->
                            val canvas = Canvas(out)
                            drawable.setBounds(0, 0, w, h)
                            drawable.draw(canvas)
                        }
                    } else {
                        null
                    }
                } catch (caughtEx7: Throwable) {
                    if (caughtEx7 is CancellationException) throw caughtEx7
                    if (caughtEx7 is Error) throw caughtEx7
                    catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
                    null
                }
            } else {
                null
            }
            if (bmp != null) {
                loadedArtworkUrl = trimmed
                loadedArtworkBitmap = bmp
            } else if (ctx == null) {
                requestedArtworkUrl = null
            }
            return
        }

        artworkLoadJob = ImageLoader.launchLoad(
            source = ImageSource.fromUrl(trimmed),
            options = ImageDecodeOptions(
                targetWidth = 512,
                targetHeight = 512,
                preserveAspectRatio = true,
                antialiasing = true
            ),
            onLoaded = { buf ->
                if (gen != artworkLoadGeneration) return@launchLoad
                val bmp = bufferToBitmap(buf) ?: return@launchLoad
                loadedArtworkUrl = trimmed
                loadedArtworkBitmap = bmp
                AndroidViewHandle.runOnMainThread {
                    if (gen == artworkLoadGeneration) {
                        refreshNotificationIfActive()
                    }
                }
            },
            onError = {
                // Keep text/controls rendered without artwork if image fetch fails
            }
        )
    }

    private fun bufferToBitmap(buffer: ImageBuffer): Bitmap? = try {
        val w = buffer.width.coerceAtLeast(1)
        val h = buffer.height.coerceAtLeast(1)
        val totalPixels = w * h
        val pixels = IntArray(totalPixels)
        val raw = buffer.bytes
        val format = buffer.pixelFormat
        val expectedBytes = totalPixels * format.bytesPerPixel
        if (raw.size >= expectedBytes) {
            when (format) {
                PixelFormat.RGBA_8888 -> {
                    var idx = 0
                    for (i in 0 until totalPixels) {
                        val r = raw[idx].toInt() and 0xFF
                        val g = raw[idx + 1].toInt() and 0xFF
                        val b = raw[idx + 2].toInt() and 0xFF
                        val a = raw[idx + 3].toInt() and 0xFF
                        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        idx += 4
                    }
                }
                PixelFormat.BGRA_8888 -> {
                    var idx = 0
                    for (i in 0 until totalPixels) {
                        val b = raw[idx].toInt() and 0xFF
                        val g = raw[idx + 1].toInt() and 0xFF
                        val r = raw[idx + 2].toInt() and 0xFF
                        val a = raw[idx + 3].toInt() and 0xFF
                        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        idx += 4
                    }
                }
                PixelFormat.RGB_888 -> {
                    var idx = 0
                    for (i in 0 until totalPixels) {
                        val r = raw[idx].toInt() and 0xFF
                        val g = raw[idx + 1].toInt() and 0xFF
                        val b = raw[idx + 2].toInt() and 0xFF
                        pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        idx += 3
                    }
                }
                PixelFormat.GRAY_8 -> {
                    for (i in 0 until totalPixels) {
                        val lum = raw[i].toInt() and 0xFF
                        pixels[i] = (0xFF shl 24) or (lum shl 16) or (lum shl 8) or lum
                    }
                }
                PixelFormat.GRAY_ALPHA_88 -> {
                    var idx = 0
                    for (i in 0 until totalPixels) {
                        val lum = raw[idx].toInt() and 0xFF
                        val a = raw[idx + 1].toInt() and 0xFF
                        pixels[i] = (a shl 24) or (lum shl 16) or (lum shl 8) or lum
                        idx += 2
                    }
                }
                else -> {
                    for (y in 0 until h) {
                        val rowOff = y * w
                        for (x in 0 until w) {
                            val px = buffer.getPixel(x, y)
                            pixels[rowOff + x] = ((px.a and 0xFF) shl 24) or
                                ((px.r and 0xFF) shl 16) or
                                ((px.g and 0xFF) shl 8) or
                                (px.b and 0xFF)
                        }
                    }
                }
            }
        } else {
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val px = buffer.getPixel(x, y)
                    pixels[rowOff + x] = ((px.a and 0xFF) shl 24) or
                        ((px.r and 0xFF) shl 16) or
                        ((px.g and 0xFF) shl 8) or
                        (px.b and 0xFF)
                }
            }
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    } catch (caughtEx8: Throwable) {
        if (caughtEx8 is CancellationException) throw caughtEx8
        if (caughtEx8 is Error) throw caughtEx8
        catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}")
        null
    }

    private fun resolveLaunchPendingIntent(context: Context): PendingIntent? {
        val launchIntent = context.packageManager?.getLaunchIntentForPackage(context.packageName)
            ?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            ?: ((context as? Activity) ?: (AndroidViewHandle.activeContext as? Activity))?.let { activity ->
                Intent(context, activity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
            }
            ?: return null
        return PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureMediaSession(context: Context): MediaSession? = try {
        val existing = mediaSession
        val session = if (existing != null) {
            if (!existing.isActive) {
                existing.isActive = true
            }
            existing
        } else {
            val appCtx = context.applicationContext ?: context
            MediaSession(appCtx, "GenericUIMediaSession").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() {
                        (this@AndroidMediaNotificationImpl.onPlay ?: onTogglePlayPause)?.invoke()
                    }

                    override fun onPause() {
                        (this@AndroidMediaNotificationImpl.onPause ?: onTogglePlayPause)?.invoke()
                    }

                    override fun onSkipToNext() {
                        onNext?.invoke()
                    }

                    override fun onSkipToPrevious() {
                        onPrevious?.invoke()
                    }

                    override fun onStop() {
                        this@AndroidMediaNotificationImpl.onStop?.invoke()
                    }

                    override fun onSeekTo(pos: Long) {
                        this@AndroidMediaNotificationImpl.onSeekTo?.invoke(pos.toDouble() / 1000.0)
                    }

                    override fun onCustomAction(action: String, extras: Bundle?) {
                        dispatchActionId(action)
                    }
                })
                resolveLaunchPendingIntent(appCtx)?.let { pi ->
                    setSessionActivity(pi)
                    latestSessionActivity = pi
                    sessionActivitySet = true
                }
                isActive = true
                mediaSession = this
            }
        }
        if (!sessionActivitySet) {
            resolveLaunchPendingIntent(context)?.let { pi ->
                session.setSessionActivity(pi)
                latestSessionActivity = pi
                sessionActivitySet = true
            }
        }

        val durationMs = (durationSeconds * 1000.0).toLong().coerceAtLeast(0L)
        val artworkBitmap = activeArtworkBitmap()
        val metaSnapshot = SessionMetadataSnapshot(
            metadata = currentMetadata,
            durationMs = durationMs,
            artworkBitmap = artworkBitmap
        )
        if (metaSnapshot != lastSessionMetadataSnapshot) {
            val metaBuilder = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, currentMetadata.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, currentMetadata.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, currentMetadata.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            val artUri = currentMetadata.artworkUrl?.trim()?.takeIf { it.isNotEmpty() }
            if (artUri != null) {
                metaBuilder.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, artUri)
                metaBuilder.putString(MediaMetadata.METADATA_KEY_ART_URI, artUri)
                metaBuilder.putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, artUri)
            }
            if (artworkBitmap != null) {
                metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artworkBitmap)
                metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ART, artworkBitmap)
                metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, artworkBitmap)
            }
            val builtMeta = metaBuilder.build()
            latestMediaMetadata = builtMeta
            session.setMetadata(builtMeta)
            sessionMetadataSetCount++
            lastSessionMetadataSnapshot = metaSnapshot
        }

        val stateCode = when {
            isBuffering -> PlaybackState.STATE_BUFFERING
            isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val positionMs = (positionSeconds * 1000.0).toLong().coerceAtLeast(0L)
        val playbackSpeed = if (isPlaying) 1.0f else 0.0f
        val pbSnapshot = SessionPlaybackStateSnapshot(
            stateCode = stateCode,
            positionMs = positionMs,
            playbackSpeed = playbackSpeed
        )
        if (pbSnapshot != lastSessionPlaybackStateSnapshot) {
            val transportActions = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SEEK_TO
            val pbState = PlaybackState.Builder()
                .setActions(transportActions)
                .setState(stateCode, positionMs, playbackSpeed)
                .build()
            latestPlaybackState = pbState
            session.setPlaybackState(pbState)
            sessionPlaybackStateSetCount++
            lastSessionPlaybackStateSnapshot = pbSnapshot
        }
        session
    } catch (caughtEx9: Throwable) {
        if (caughtEx9 is CancellationException) throw caughtEx9
        if (caughtEx9 is Error) throw caughtEx9
        catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}")
        null
    }

    private fun ensureBroadcastReceiver(context: Context) {
        if (actionReceiver != null) return
        try {
            val appCtx = context.applicationContext ?: context
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != ACTION_MEDIA_NOTIFICATION_BUTTON) return
                    val actionId = intent.getStringExtra(EXTRA_ACTION_ID) ?: return
                    dispatchActionId(actionId)
                }
            }
            val filter = IntentFilter(ACTION_MEDIA_NOTIFICATION_BUTTON)
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appCtx.registerReceiver(receiver, filter)
            }
            actionReceiver = receiver
            receiverContext = appCtx
        } catch (caughtEx10: Throwable) {
            if (caughtEx10 is CancellationException) throw caughtEx10
            if (caughtEx10 is Error) throw caughtEx10
            catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}")
        }
    }

    private fun dispatchActionId(actionId: String) {
        val resolvedAction = actions.firstOrNull { it.id.equals(actionId, ignoreCase = true) }
            ?.standardAction
            ?: MediaNotification.resolveStandardControlAction(actionId)
        when (resolvedAction) {
            MediaControlAction.PLAY -> (onPlay ?: onTogglePlayPause)?.invoke()
            MediaControlAction.PAUSE -> (onPause ?: onTogglePlayPause)?.invoke()
            MediaControlAction.PLAY_PAUSE -> {
                val toggle = onTogglePlayPause
                if (toggle != null) {
                    toggle.invoke()
                } else if (isPlaying) {
                    onPause?.invoke()
                } else {
                    onPlay?.invoke()
                }
            }
            MediaControlAction.NEXT -> onNext?.invoke()
            MediaControlAction.PREVIOUS -> onPrevious?.invoke()
            MediaControlAction.STOP -> onStop?.invoke()
            else -> Unit
        }
        onAction?.invoke(actionId)
    }

    private fun buildNotification(context: Context, session: MediaSession? = ensureMediaSession(context)): Notification? = try {
        ensureNotificationChannel(context)
        ensureBroadcastReceiver(context)

        val smallIcon = context.applicationInfo?.icon?.takeIf { it != 0 }
            ?: if (isPlaying) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        builder.setSmallIcon(smallIcon)
            .setContentTitle(currentMetadata.title.ifBlank { channelName })
            .setContentText(currentMetadata.artist.ifBlank { currentMetadata.album })
            .setOngoing(isPlaying || boundService != null)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (currentMetadata.album.isNotBlank() && currentMetadata.artist.isNotBlank()) {
            builder.setSubText(currentMetadata.album)
        }
        activeArtworkBitmap()?.let { bmp ->
            builder.setLargeIcon(bmp)
        }

        resolveLaunchPendingIntent(context)?.let { contentPi ->
            builder.setContentIntent(contentPi)
        }

        val effectiveActions = actions.ifEmpty {
            listOf(
                MediaNotificationAction(
                    id = "prev",
                    title = "Previous",
                    showInCompactView = true,
                    standardAction = MediaControlAction.PREVIOUS
                ),
                MediaNotificationAction(
                    id = if (isPlaying) "pause" else "play",
                    title = if (isPlaying) "Pause" else "Play",
                    showInCompactView = true,
                    standardAction = if (isPlaying) MediaControlAction.PAUSE else MediaControlAction.PLAY
                ),
                MediaNotificationAction(
                    id = "next",
                    title = "Next",
                    showInCompactView = true,
                    standardAction = MediaControlAction.NEXT
                )
            )
        }

        val compactIndices = mutableListOf<Int>()
        for ((index, action) in effectiveActions.withIndex()) {
            val actionIcon = resolveActionIcon(context, action)
            val broadcastIntent = Intent(ACTION_MEDIA_NOTIFICATION_BUTTON).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_ACTION_ID, action.id)
            }
            val actionPi = PendingIntent.getBroadcast(
                context,
                100 + index,
                broadcastIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notifAction = Notification.Action.Builder(actionIcon, action.title, actionPi).build()
            builder.addAction(notifAction)
            if (action.showInCompactView && compactIndices.size < 3) {
                compactIndices.add(index)
            }
        }

        val mediaStyle = Notification.MediaStyle()
        if (session != null) {
            mediaStyle.setMediaSession(session.sessionToken)
        }
        if (compactIndices.isNotEmpty()) {
            mediaStyle.setShowActionsInCompactView(*compactIndices.toIntArray())
        }
        builder.setStyle(mediaStyle)
        builder.build()
    } catch (caughtEx11: Throwable) {
        if (caughtEx11 is CancellationException) throw caughtEx11
        if (caughtEx11 is Error) throw caughtEx11
        catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}")
        null
    }

    private fun resolveActionIcon(context: Context, action: MediaNotificationAction): Icon {
        val src = action.icon
        if (src != null) {
            src.memoryBuffer?.let { buffer ->
                bufferToBitmap(buffer)?.let { bmp -> return Icon.createWithBitmap(bmp) }
            }
            src.encodedBytes?.let { bytes ->
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    return Icon.createWithBitmap(bmp)
                }
            }
            src.resId?.let { resId ->
                val androidResId = context.resources.getIdentifier(resId.flatName, "drawable", context.packageName)
                if (androidResId != 0) {
                    return Icon.createWithResource(context, androidResId)
                }
            }
            val uri = src.uriOrPath?.trim().orEmpty()
            if (uri.startsWith("android.resource://", ignoreCase = true)) {
                val idPart = uri.substringAfterLast('/').toIntOrNull()
                if (idPart != null && idPart != 0) {
                    return Icon.createWithResource(context, idPart)
                }
            }
            if (src.isResource || uri.startsWith("memory://", ignoreCase = true) || uri.startsWith("data:", ignoreCase = true)) {
                val loaded = ImageLoader.load(src, ImageDecodeOptions(targetWidth = 96, targetHeight = 96))
                bufferToBitmap(loaded)?.let { bmp -> return Icon.createWithBitmap(bmp) }
            }
        }
        return Icon.createWithResource(context, resolveDefaultActionIconRes(action, isPlaying))
    }

    private fun resolveDefaultActionIconRes(action: MediaNotificationAction, playing: Boolean): Int {
        val resolvedAction = action.standardAction ?: MediaNotification.resolveStandardControlAction(action.id)
        return when (resolvedAction) {
            MediaControlAction.PREVIOUS -> android.R.drawable.ic_media_previous
            MediaControlAction.NEXT -> android.R.drawable.ic_media_next
            MediaControlAction.PAUSE -> android.R.drawable.ic_media_pause
            MediaControlAction.PLAY -> android.R.drawable.ic_media_play
            MediaControlAction.PLAY_PAUSE ->
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            MediaControlAction.FAST_FORWARD -> android.R.drawable.ic_media_ff
            MediaControlAction.REWIND -> android.R.drawable.ic_media_rew
            MediaControlAction.STOP -> android.R.drawable.ic_menu_close_clear_cancel
            else -> android.R.drawable.ic_media_play
        }
    }

    override fun dispose() {
        artworkLoadJob?.cancel()
        artworkLoadJob = null
        artworkLoadGeneration++
        requestedArtworkUrl = null
        loadedArtworkUrl = null
        loadedArtworkBitmap = null
        cancel(activeNotificationId)
        hostContext = null
        val receiver = actionReceiver
        val ctx = receiverContext
        if (receiver != null && ctx != null) {
            try {
                ctx.unregisterReceiver(receiver)
            } catch (caughtEx12: Throwable) {
                if (caughtEx12 is CancellationException) throw caughtEx12
                if (caughtEx12 is Error) throw caughtEx12
                catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}")
            }
        }
        actionReceiver = null
        receiverContext = null
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
        } catch (caughtEx13: Throwable) {
            if (caughtEx13 is CancellationException) throw caughtEx13
            if (caughtEx13 is Error) throw caughtEx13
            catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}")
        }
        mediaSession = null
        sessionActivitySet = false
        lastSessionMetadataSnapshot = null
        lastSessionPlaybackStateSnapshot = null
        lastPostedNotificationSnapshot = null
        latestMediaMetadata = null
        latestPlaybackState = null
        latestSessionActivity = null
    }

    companion object {
        const val ACTION_MEDIA_NOTIFICATION_BUTTON = "com.nexustools.genericui.MEDIA_NOTIFICATION_ACTION"
        const val EXTRA_ACTION_ID = "extra_action_id"
    }
}
