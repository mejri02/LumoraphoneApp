@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.lumora.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class PlayerControllerState(
    val attached: Boolean = false,
    val title: String = ""
)

/**
 * Owns the Media3 session and service hookup while AppVM remains the compatibility facade used by
 * the existing screens. Moving this boundary first avoids changing the player protocol in 7c.
 */
@OptIn(UnstableApi::class)
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext
    private val context: Context
) {
    private var mediaSession: MediaSession? = null
    private val controllerScope = CoroutineScope(SupervisorJob() + controllerDispatcher())
    private var sleepJob: Job? = null
    private var liveWatchJob: Job? = null
    private var videoWatchJob: Job? = null
    private var liveAutoRetryCount = 0
    private var playbackRetries = 0
    private val softwareForced = mutableSetOf<String>()
    private var liveFormatFallbackUsed = false
    private val _state = MutableStateFlow(PlayerControllerState())
    val state: StateFlow<PlayerControllerState> = _state.asStateFlow()

    fun attach(player: ExoPlayer, title: String) {
        releaseSession()
        mediaSession = runCatching { MediaSession.Builder(context, player).build() }.getOrNull()
        PlaybackService.session = mediaSession
        PlaybackService.start(context, title)
        _state.value = PlayerControllerState(attached = mediaSession != null, title = title)
    }

    fun release(player: ExoPlayer? = null) {
        liveWatchJob?.cancel()
        liveWatchJob = null
        videoWatchJob?.cancel()
        videoWatchJob = null
        releaseSession()
        player?.release()
        PlaybackService.stop(context)
    }

    fun buildPlayer(req: PlayReq, smartDecoderOn: Boolean, speed: Float): ExoPlayer {
        val http = if (req.kind == "live") Net.clientFor(20) else Net.client
        val target = splitStreamHeaders(req.url)
        val httpFactory = OkHttpDataSource.Factory(http)
            .setUserAgent(target.headers["User-Agent"] ?: Net.UA)
        val extraHeaders = target.headers.filterKeys { it != "User-Agent" }
        if (extraHeaders.isNotEmpty()) httpFactory.setDefaultRequestProperties(extraHeaders)
        val dataSource = DefaultDataSource.Factory(context, httpFactory)
        val mode = when {
            softwareForced.contains(req.url) -> "software"
            smartDecoderOn && req.kind == "live" -> {
                Store.decoderMode(req.src?.id.orEmpty(), req.item?.group.orEmpty())
            }
            else -> "auto"
        }
        val brokenHardware = Store.getString("hwBrokenMimes", "")
            .split(',')
            .filter { it.isNotBlank() }
            .toSet()
        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .forceDisableMediaCodecAsynchronousQueueing()
            .setMediaCodecSelector(adaptiveSelector(mode, brokenHardware))
        val extractors = DefaultExtractorsFactory().setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )
        val builder = ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
        if (req.kind == "live") {
            builder.setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(20_000, 60_000, 3_000, 6_000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
        }
        return builder.build().also { player ->
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            player.setPlaybackSpeed(if (req.kind == "live") 1f else speed)
            player.setMediaItem(
                MediaItem.Builder()
                    .setUri(target.url)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(req.title).build())
                    .build()
            )
        }
    }

    /**
     * Changes the stream on an already-running player. Keeping the ExoPlayer and PlayerView
     * instance is important for live zapping: replacing the media item avoids a route/surface
     * teardown and keeps fullscreen orientation stable.
     */
    fun switchMediaItem(player: ExoPlayer, req: PlayReq) {
        val target = splitStreamHeaders(req.url)
        // A manual audio-track choice belongs to the previous channel. Media3 keeps track
        // overrides when setMediaItem() is used for zapping; a stale group/index can select
        // a missing or silent track on the next Stalker channel. Restore automatic audio
        // selection for every live channel change.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(target.url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(req.title).build())
                .build()
        )
        player.playWhenReady = true
        player.prepare()
        PlaybackService.start(context, req.title)
    }

    fun isTransientError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        else -> false
    }

    fun resetPlaybackRetries() {
        playbackRetries = 0
    }

    fun canQuietlyReconnect(): Boolean = playbackRetries < 2

    fun handlePlaybackFailure(
        error: PlaybackException,
        player: ExoPlayer,
        live: Boolean,
        shouldContinue: () -> Boolean,
        onRetry: (Int, Int) -> Unit,
        onReconnectFailed: () -> Unit,
        onFinalFailure: (String) -> Unit
    ) {
        val maxRetries = if (live) 5 else 3
        if (playbackRetries < maxRetries) {
            playbackRetries++
            val attempt = playbackRetries
            val wait = (1000L * attempt).coerceAtMost(5000L)
            onRetry(attempt, maxRetries)
            scheduleReconnect(
                player = player,
                live = live,
                waitMs = wait,
                shouldContinue = shouldContinue,
                onFailure = onReconnectFailed
            )
        } else {
            onFinalFailure(friendlyPlaybackError(error))
        }
    }

    fun friendlyPlaybackError(error: PlaybackException): String {
        val detail = (error.cause?.message ?: error.message ?: "").lowercase()
        return when {
            "timeout" in detail || "timed out" in detail -> context.getString(R.string.error_playback_timeout)
            "404" in detail || "not found" in detail -> context.getString(R.string.error_playback_not_found)
            "401" in detail || "403" in detail || "unauthorized" in detail || "forbidden" in detail ->
                context.getString(R.string.error_playback_forbidden)
            "cleartext" in detail -> context.getString(R.string.error_playback_cleartext)
            "resolve host" in detail || "unknownhost" in detail || "network" in detail || "connect" in detail ->
                context.getString(R.string.error_playback_network)
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                context.getString(R.string.error_playback_format)
            else -> context.getString(R.string.error_playback_generic)
        }
    }

    fun reconnectLive(player: ExoPlayer) {
        player.stop()
        player.seekToDefaultPosition()
        player.prepare()
        player.playWhenReady = true
    }

    fun resetLiveAutoRetryCount() {
        liveAutoRetryCount = 0
    }

    fun resetLiveFormatFallback() {
        liveFormatFallbackUsed = false
    }

    fun alternateLiveRequest(request: PlayReq, item: Item?, source: Source?): PlayReq? {
        if (liveFormatFallbackUsed || request.kind != "live" || item == null || source?.type != "xtream") {
            return null
        }
        val alternate = Xtream.alternateLive(source, item)
        if (alternate.isBlank()) return null
        liveFormatFallbackUsed = true
        return request.copy(url = alternate)
    }

    fun watchVideoFreeze(
        player: ExoPlayer,
        url: String,
        isCurrent: () -> Boolean,
        onFrozen: (Long) -> Unit
    ) {
        videoWatchJob?.cancel()
        videoWatchJob = controllerScope.launch {
            var lastFrames = -1
            var frozenSince = 0L
            var saved = false
            while (isCurrent()) {
                delay(1000L)
                if (!isCurrent()) break
                if (!player.isPlaying || !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    lastFrames = -1
                    frozenSince = 0L
                    continue
                }
                val counters = player.videoDecoderCounters ?: continue
                counters.ensureUpdated()
                val frames = counters.renderedOutputBufferCount
                val now = System.currentTimeMillis()
                if (lastFrames < 0 || frames - lastFrames > 2) {
                    if (lastFrames >= 0 && softwareForced.contains(url) && !saved) {
                        rememberSoftwareMime(player)
                        saved = true
                    }
                    lastFrames = frames
                    frozenSince = now
                    continue
                }
                if (frozenSince == 0L) frozenSince = now
                if (now - frozenSince >= 3000L) {
                    if (!softwareForced.add(url)) break
                    onFrozen(player.currentPosition)
                    break
                }
            }
        }
    }

    fun watchLiveStall(
        player: ExoPlayer,
        isCurrent: () -> Boolean,
        onRetry: (Int) -> Unit,
        onRetriesExhausted: () -> Unit,
        onReconnectFailed: () -> Unit
    ) {
        liveWatchJob?.cancel()
        liveWatchJob = controllerScope.launch {
            var lastPosition = -1L
            var unchangedSince = 0L
            while (isCurrent()) {
                delay(5000L)
                if (!isCurrent()) break
                if (!player.playWhenReady) {
                    lastPosition = player.currentPosition
                    unchangedSince = 0L
                    continue
                }
                val position = player.currentPosition
                if (player.isPlaying) {
                    lastPosition = position
                    unchangedSince = 0L
                    continue
                }
                if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
                    if (lastPosition < 0L || position != lastPosition) {
                        lastPosition = position
                        unchangedSince = System.currentTimeMillis()
                    } else if (unchangedSince == 0L) {
                        unchangedSince = System.currentTimeMillis()
                    } else {
                        val stalledFor = System.currentTimeMillis() - unchangedSince
                        if (stalledFor >= 15_000L) {
                            if (liveAutoRetryCount < 5) {
                                liveAutoRetryCount++
                                onRetry(liveAutoRetryCount)
                                delay((1000L * liveAutoRetryCount).coerceAtMost(5000L))
                                if (isCurrent() && player.playWhenReady) {
                                    try {
                                        reconnectLive(player)
                                        lastPosition = -1L
                                        unchangedSince = System.currentTimeMillis()
                                    } catch (_: Exception) {
                                        onReconnectFailed()
                                    }
                                }
                            } else {
                                onRetriesExhausted()
                                break
                            }
                        }
                    }
                } else {
                    lastPosition = position
                    unchangedSince = 0L
                }
            }
        }
    }

    fun scheduleReconnect(
        player: ExoPlayer,
        live: Boolean,
        waitMs: Long,
        shouldContinue: () -> Boolean,
        onFailure: () -> Unit
    ) {
        controllerScope.launch {
            delay(waitMs)
            if (!shouldContinue()) return@launch
            try {
                if (live) player.seekToDefaultPosition()
                player.prepare()
                player.play()
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    fun setSleepTimer(minutes: Int, onFinished: () -> Unit): Long {
        sleepJob?.cancel()
        if (minutes <= 0) return 0L
        val deadline = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = controllerScope.launch {
            delay(minutes * 60_000L)
            onFinished()
        }
        return deadline
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
    }

    fun shutdown(player: ExoPlayer? = null) {
        cancelSleepTimer()
        controllerScope.cancel()
        release(player)
    }

    private fun releaseSession() {
        PlaybackService.session = null
        runCatching { mediaSession?.release() }
        mediaSession = null
        _state.value = PlayerControllerState()
    }

    private fun controllerDispatcher(): CoroutineDispatcher =
        runCatching {
            val main = Dispatchers.Main.immediate
            main.isDispatchNeeded(EmptyCoroutineContext)
            main
        }.getOrDefault(Dispatchers.Default)

    private fun rememberSoftwareMime(player: ExoPlayer) {
        val mime = player.videoFormat?.sampleMimeType ?: return
        val set = Store.getString("hwBrokenMimes", "")
            .split(',')
            .filter { it.isNotBlank() }
            .toMutableSet()
        set.add(mime)
        Store.putString("hwBrokenMimes", set.joinToString(","))
    }
}

private fun adaptiveSelector(mode: String, brokenHardware: Set<String>): MediaCodecSelector =
    object : MediaCodecSelector {
        override fun getDecoderInfos(
            mimeType: String,
            requiresSecureDecoder: Boolean,
            requiresTunnelingDecoder: Boolean
        ): List<MediaCodecInfo> {
            val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )
            if (!mimeType.startsWith("video/")) return infos
            return when {
                mode == "software" || mimeType in brokenHardware -> infos.sortedBy { it.hardwareAccelerated }
                mode == "hardware" -> infos.sortedByDescending { it.hardwareAccelerated }
                else -> infos
            }
        }
    }
