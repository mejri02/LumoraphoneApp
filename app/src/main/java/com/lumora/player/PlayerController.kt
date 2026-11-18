package com.lumora.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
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
        releaseSession()
        player?.release()
        PlaybackService.stop(context)
    }

    fun isTransientError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        else -> false
    }

    fun reconnectLive(player: ExoPlayer) {
        player.stop()
        player.seekToDefaultPosition()
        player.prepare()
        player.playWhenReady = true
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
}
