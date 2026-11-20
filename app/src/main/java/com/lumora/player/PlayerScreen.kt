@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.lumora.player

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import java.io.File
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

fun fmtTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val t = ms / 1000
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%d:%02d".format(Locale.US, m, s)
}

@Composable
private fun CtrlBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, size: Int = 44, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(size.dp).clip(CircleShape).background(Color(0x33000000))
    ) {
        Icon(icon, desc, tint = if (enabled) Color.White else Color(0x55FFFFFF), modifier = Modifier.size((size * 0.62f).dp))
    }
}

/**
 * Video surface with our own controls. The player itself lives in AppVM, so this pane can
 * leave the screen (minimize) or move into picture-in-picture without stopping the video.
 */
@Composable
fun PlayerPane(
    vm: AppVM,
    req: PlayReq,
    full: Boolean,
    pip: Boolean,
    onToggleFull: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val exo = vm.exo ?: return
    val ctx = LocalContext.current
    val live = req.kind == "live"
    val isPlaying = vm.isPlaying
    val buffering = vm.buffering
    val errorMsg = vm.playerError
    var show by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    val resize = when (vm.aspectMode) {
        "zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    var pos by remember(req.url) { mutableLongStateOf(0L) }
    var dur by remember(req.url) { mutableLongStateOf(0L) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var hint by remember { mutableStateOf("") }
    var showSubtitles by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showAudio by remember { mutableStateOf(false) }
    var audioTick by remember { mutableIntStateOf(0) }
    var showGuide by remember { mutableStateOf(false) }
    var showChannelList by remember { mutableStateOf(false) }
    val channelListState = androidx.compose.foundation.lazy.rememberLazyListState()
    var temporarySpeed by remember { mutableStateOf(false) }
    var previousSpeed by remember { mutableFloatStateOf(1f) }
    var programmes by remember(req.url) { mutableStateOf<List<Programme>>(emptyList()) }
    val guideOk = live && req.src?.type == "xtream" && req.item != null
    val focus = remember { FocusRequester() }
    var subtitleFile by remember(req.url) { mutableStateOf<File?>(null) }
    var subtitleOffset by remember(req.url) { mutableIntStateOf(0) }
    var subtitleStatus by remember { mutableStateOf("") }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                val name = uri.lastPathSegment.orEmpty()
                val ext = if (name.substringAfterLast('.', "").equals("vtt", true)) "vtt" else "srt"
                val file = File(ctx.cacheDir, "subtitle_${System.currentTimeMillis()}.$ext")
                val input = ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("cannot open the file")
                input.use { inp ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val read = inp.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > 32L * 1024L * 1024L) {
                                throw java.io.IOException("Subtitle file is larger than 32 MB")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
                subtitleFile = file
                subtitleOffset = 0
                val error = applySubtitleFile(exo, req.url, file, 0)
                subtitleStatus = if (error == null) "Subtitle loaded: ${file.name}" else "Could not apply subtitle: $error"
            } catch (e: Exception) { subtitleStatus = "Could not read subtitle file: ${e.message ?: "unknown error"}" }
        }
    }

    LaunchedEffect(req.url) {
        val ch = req.item
        val src = req.src
        if (guideOk && ch != null && src != null) programmes = Epg.load(src, ch)
    }

    LaunchedEffect(show) {
        if (!show) runCatching { focus.requestFocus() }
    }

    LaunchedEffect(exo, isPlaying, live) {
        if (live) {
            // Live streams have no seek bar; avoid waking/recomposing the whole player twice per second.
            pos = 0L
            dur = 0L
            return@LaunchedEffect
        }
        do {
            pos = exo.currentPosition
            dur = exo.duration.coerceAtLeast(0L)
            if (!isPlaying) break
            delay(500)
        } while (true)
    }

    LaunchedEffect(show, isPlaying, tick, drag) {
        if (show && isPlaying && drag == null) {
            delay(4000)
            show = false
        }
    }

    LaunchedEffect(hint) {
        if (hint.isNotEmpty()) {
            delay(700)
            hint = ""
        }
    }

    LaunchedEffect(showChannelList) {
        if (showChannelList) {
            delay(8_000)
            showChannelList = false
        }
    }

    LaunchedEffect(temporarySpeed) {
        if (temporarySpeed) {
            delay(1_500)
            if (exo.playbackParameters.speed == 2f) exo.setPlaybackSpeed(previousSpeed)
            temporarySpeed = false
        }
    }

    DisposableEffect(exo) {
        onDispose {
            if (temporarySpeed && exo.playbackParameters.speed == 2f) exo.setPlaybackSpeed(previousSpeed)
        }
    }

    fun seekBy(ms: Long) {
        val t = (exo.currentPosition + ms).coerceAtLeast(0L)
        val d = exo.duration
        exo.seekTo(if (d > 0) t.coerceAtMost(d) else t)
        hint = if (ms > 0) "+${ms / 1000}s" else "${ms / 1000}s"
        tick++
    }

    val nowSec = System.currentTimeMillis() / 1000L
    val currentProgramme = programmes.firstOrNull { nowSec >= it.start && nowSec < it.stop }

    Box(
        modifier.background(Color.Black).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { vm.togglePlay(); tick++; true }
                Key.MediaFastForward -> { if (!live) seekBy(30_000L); true }
                Key.MediaRewind -> { if (!live) seekBy(-30_000L); true }
                Key.MediaNext, Key.ChannelUp -> { if (vm.canStep(1)) vm.step(1); true }
                Key.MediaPrevious, Key.ChannelDown -> { if (vm.canStep(-1)) vm.step(-1); true }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!show) { show = true; tick++; true } else false
                Key.DirectionLeft -> if (!show) { if (live) show = true else seekBy(-10_000L); tick++; true } else false
                Key.DirectionRight -> if (!show) { if (live) show = true else seekBy(10_000L); tick++; true } else false
                Key.DirectionUp -> if (!show) { if (live && vm.canStep(-1)) vm.step(-1) else show = true; tick++; true } else false
                Key.DirectionDown -> if (!show) { if (live && vm.canStep(1)) vm.step(1) else show = true; tick++; true } else false
                else -> false
            }
        }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                (android.view.LayoutInflater.from(c).inflate(R.layout.player_texture, null) as PlayerView).apply {
                    this.player = exo
                    useController = false
                    keepScreenOn = vm.keepOn
                    resizeMode = resize
                }
            },
            update = {
                if (it.player !== exo) it.player = exo
                if (it.resizeMode != resize) it.resizeMode = resize
                if (it.keepScreenOn != vm.keepOn) it.keepScreenOn = vm.keepOn
            }
        )

        if (!pip) {
            var gestureValue by remember { mutableFloatStateOf(0f) }
            var gestureSide by remember { mutableIntStateOf(-1) }
            var gestureStartLevel by remember { mutableFloatStateOf(0f) }
            var gestureStartY by remember { mutableFloatStateOf(0f) }
            var dragActive by remember { mutableStateOf(false) }
            var hideIndicatorToken by remember { mutableIntStateOf(0) }
            val audioManager = remember(ctx) { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
            val activityWindow = remember(ctx) { ctx.findActivity()?.window }

            LaunchedEffect(hideIndicatorToken, dragActive) {
                if (hideIndicatorToken > 0 && !dragActive) {
                    val token = hideIndicatorToken
                    delay(700L)
                    if (hideIndicatorToken == token && !dragActive) gestureSide = -1
                }
            }

            // One visual gesture layer owns taps and vertical drags. Tap recognition does not
            // activate the brightness/volume UI; the drag detector only wins after touch slop.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(live, full) {
                        detectTapGestures(
                            onTap = {
                                show = !show
                                tick++
                            },
                            onDoubleTap = { position ->
                                if (!live) seekBy(if (position.x < size.width / 2f) -10_000L else 10_000L)
                            },
                            onLongPress = {
                                if (!live) {
                                    previousSpeed = exo.playbackParameters.speed
                                    exo.setPlaybackSpeed(2f)
                                    hint = ctx.getString(R.string.player_speed_temporary)
                                    temporarySpeed = true
                                    tick++
                                }
                            }
                        )
                    }
                    .pointerInput(live, full) {
                        val window = activityWindow
                        val maxVolume = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                        detectVerticalDragGestures(
                            onDragStart = { start ->
                                dragActive = true
                                hideIndicatorToken++
                                gestureSide = if (start.x < size.width / 2f) 0 else 1
                                val attrs = window?.attributes
                                val brightness = attrs?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                                val volume = if (maxVolume > 0) {
                                    audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / maxVolume
                                } else {
                                    0f
                                }
                                gestureStartLevel = if (gestureSide == 0) brightness else volume
                                gestureValue = gestureStartLevel
                                gestureStartY = start.y
                            },
                            onVerticalDrag = { change, _ ->
                                val level = verticalGestureProgress(
                                    gestureStartLevel,
                                    gestureStartY - change.position.y,
                                    size.height.toFloat()
                                )
                                gestureValue = level
                                if (gestureSide == 0 && window != null) {
                                    window.attributes = window.attributes.apply {
                                        screenBrightness = level.coerceAtLeast(0.05f)
                                    }
                                } else if (gestureSide == 1 && maxVolume > 0) {
                                    val volume = (level * maxVolume).toInt().coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, volume, 0)
                                    gestureValue = volume.toFloat() / maxVolume
                                }
                                change.consume()
                            },
                            onDragEnd = {
                                dragActive = false
                                hideIndicatorToken++
                            },
                            onDragCancel = {
                                dragActive = false
                                gestureSide = -1
                            }
                        )
                    }
            )
            if (gestureSide >= 0) {
                val label = stringResource(if (gestureSide == 0) R.string.player_brightness else R.string.player_volume)
                Column(
                    Modifier.align(if (gestureSide == 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 20.dp).clip(RoundedCornerShape(18.dp))
                        .background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 16.dp)
                        .width(58.dp).height(190.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        if (gestureSide == 0) Icons.Default.Brightness6 else Icons.Default.VolumeUp,
                        label,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.width(8.dp).weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.28f)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight(gestureValue.coerceIn(0f, 1f))
                                .background(Color.White)
                        )
                    }
                }
            }
        }

        if (buffering && errorMsg.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
        }

        if (hint.isNotEmpty()) {
            Text(
                hint, Modifier.align(Alignment.Center).clip(RoundedCornerShape(20.dp)).background(Color(0x99000000)).padding(horizontal = 16.dp, vertical = 8.dp),
                color = Color.White, fontWeight = FontWeight.SemiBold
            )
        }

        if (errorMsg.isNotEmpty()) {
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color(0xCC000000)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(errorMsg, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.retryPlayback() }) { Text(stringResource(R.string.common_retry)) }
            }
        }

        if (show && !pip) {
            // top shade + bar
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CtrlBtn(Icons.Default.ArrowBack, "Minimize", 44) { onBack() }
                Text(
                    req.title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.Medium
                )
                CtrlBtn(Icons.Default.Cast, "Cast", 40) {
                    vm.cast(req, if (live) 0L else exo.currentPosition / 1000, true)
                }
                CtrlBtn(Icons.Default.PictureInPictureAlt, "PiP", 40) {
                    (ctx.findActivity() as? MainActivity)?.enterPip()
                }
            }

            // centre controls
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (full) 28.dp else 12.dp)
            ) {
                CtrlBtn(Icons.Default.SkipPrevious, "Previous", 46, vm.canStep(-1)) { vm.step(-1) }
                if (!live) CtrlBtn(Icons.Default.Replay10, "Back 10", 46) { seekBy(-10_000L) }
                Box(
                    Modifier.size(if (full) 68.dp else 58.dp).clip(CircleShape).background(Color(0xE6FFFFFF))
                        .clickable {
                            vm.togglePlay()
                            tick++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause",
                        tint = Color.Black, modifier = Modifier.size(34.dp)
                    )
                }
                if (!live) CtrlBtn(Icons.Default.Forward10, "Forward 10", 46) { seekBy(10_000L) }
                CtrlBtn(Icons.Default.SkipNext, "Next", 46, vm.canStep(1)) { vm.step(1) }
            }

            // bottom bar
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(horizontal = 12.dp)
            ) {
                if (!live) {
                    Slider(
                        value = drag ?: (if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f),
                        onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let { exo.seekTo((it * dur).toLong()) }
                            drag = null
                            tick++
                        },
                        modifier = Modifier.fillMaxWidth().height(22.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color(0x55FFFFFF)
                        )
                    )
                }
                if (full) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (live) {
                            Text(
                                stringResource(R.string.player_live),
                                color = Color.White,
                                fontSize = MaterialTheme.typography.labelSmall.fontSize,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(7.dp))
                                    .background(Color(0xFFE5173F)).padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                            currentProgramme?.let { cp ->
                                Text(
                                    cp.title,
                                    color = Color.White,
                                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 10.dp).weight(1f)
                                )
                            }
                        } else {
                            val shownPos = drag?.let { (it * dur).toLong() } ?: pos
                            Text(
                                fmtTime(shownPos) + " / " + fmtTime(dur),
                                color = Color.White,
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (live) {
                            TextButton(
                                onClick = { showChannelList = !showChannelList; show = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Icon(if (showChannelList) Icons.Default.Close else Icons.Default.List, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.player_channel_list))
                            }
                        } else {
                            TextButton(
                                onClick = { vm.cycleSpeed(); tick++ },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) { Text(vm.speedLabel(), color = Color.White, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(Color(0x55000000)).padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (guideOk) CtrlBtn(Icons.Default.Schedule, "Guide", 40) { showGuide = true; show = true }
                        CtrlBtn(Icons.Default.Audiotrack, "Audio track", 40) { showAudio = true; show = true }
                        if (!live) CtrlBtn(Icons.Default.Subtitles, "Subtitles", 40) { showSubtitles = true; show = true }
                        IconButton(onClick = { showSleep = true; show = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Timer, "Sleep timer", tint = if (vm.sleepAt > 0L) MaterialTheme.colorScheme.primary else Color.White)
                        }
                        CtrlBtn(Icons.Default.AspectRatio, "Aspect", 40) {
                            vm.cycleAspect()
                            hint = vm.aspectLabel()
                            tick++
                        }
                        CtrlBtn(Icons.Default.FullscreenExit, "Exit fullscreen", 40) { onToggleFull() }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (live) {
                            Text(
                                stringResource(R.string.player_live),
                                color = Color.White,
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFE5173F)).padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                            CtrlBtn(
                                if (showChannelList) Icons.Default.Close else Icons.Default.List,
                                stringResource(if (showChannelList) R.string.player_close_channel_list else R.string.player_open_channel_list),
                                40
                            ) { showChannelList = !showChannelList; show = true }
                            currentProgramme?.let { cp ->
                                Text(
                                    cp.title,
                                    color = Color.White,
                                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false)
                                )
                            }
                        } else {
                            val shownPos = drag?.let { (it * dur).toLong() } ?: pos
                            Text(fmtTime(shownPos) + " / " + fmtTime(dur), color = Color.White, fontSize = MaterialTheme.typography.bodySmall.fontSize)
                        }
                        Spacer(Modifier.weight(1f))
                        if (!live) TextButton(
                            onClick = { vm.cycleSpeed(); tick++ },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text(vm.speedLabel(), color = Color.White, fontSize = MaterialTheme.typography.bodyMedium.fontSize) }
                        if (guideOk) CtrlBtn(Icons.Default.Schedule, "Guide", 40) { showGuide = true; show = true }
                        CtrlBtn(Icons.Default.Audiotrack, "Audio track", 40) { showAudio = true; show = true }
                        if (!live) CtrlBtn(Icons.Default.Subtitles, "Subtitles", 40) { showSubtitles = true; show = true }
                        IconButton(onClick = { showSleep = true; show = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Timer, "Sleep timer", tint = if (vm.sleepAt > 0L) MaterialTheme.colorScheme.primary else Color.White)
                        }
                        CtrlBtn(Icons.Default.AspectRatio, "Aspect", 40) {
                            vm.cycleAspect()
                            hint = vm.aspectLabel()
                            tick++
                        }
                        CtrlBtn(Icons.Default.Fullscreen, "Fullscreen", 40) { onToggleFull() }
                    }
                }
            }
        }

        val channels = vm.playList.toList()
        val currentKey = vm.detail?.takeIf { it.kind == "live" && it.srcId == req.src?.id }?.key ?: req.item?.key
        LaunchedEffect(showChannelList, currentKey, channels) {
            if (showChannelList) {
                val selectedIndex = channels.indexOfFirst { it.key == currentKey }
                if (selectedIndex >= 0) channelListState.scrollToItem(selectedIndex + 1)
            }
        }
        if (showChannelList && live) {
            androidx.compose.foundation.lazy.LazyColumn(
                state = channelListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(0.82f).widthIn(max = 320.dp)
                    .padding(end = 12.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    Text(
                        stringResource(R.string.player_channel_list),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                if (channels.isEmpty()) item {
                    Text(
                        stringResource(R.string.player_channel_list_empty),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                items(channels, key = { it.key }) { channel ->
                    TextButton(
                        onClick = { vm.zapTo(channel); showChannelList = false; show = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(
                            channel.name,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (channel.key == currentKey) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (showGuide) {
            val fmt = remember { java.text.SimpleDateFormat("EEE HH:mm", Locale.getDefault()) }
            val ch = req.item
            AlertDialog(
                onDismissRequest = { showGuide = false },
                title = { Text(stringResource(R.string.player_programme_guide)) },
                text = {
                    if (programmes.isEmpty()) {
                        Text(stringResource(R.string.player_no_programme_info))
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(programmes) { p ->
                                val isNow = nowSec >= p.start && nowSec < p.stop
                                val canWatch = p.archive && p.stop < nowSec
                                Column(
                                    Modifier.fillMaxWidth()
                                        .then(if (canWatch && ch != null) Modifier.clickable { showGuide = false; vm.playCatchup(ch, p) } else Modifier)
                                        .padding(vertical = 6.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(fmt.format(java.util.Date(p.start * 1000L)), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            p.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal
                                        )
                                        if (canWatch) Icon(Icons.Default.History, stringResource(R.string.player_catch_up), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                    if (p.desc.isNotBlank()) Text(
                                        p.desc, fontSize = MaterialTheme.typography.bodySmall.fontSize, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showGuide = false }) { Text(stringResource(R.string.common_close)) } }
            )
        }

        if (showAudio) {
            // audioTick is read so the list (and the selected mark) refreshes after a choice.
            val tick2 = audioTick
            val audioGroups = exo.currentTracks.groups.filter { g -> g.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            AlertDialog(
                onDismissRequest = { showAudio = false },
                title = { Text(stringResource(R.string.player_audio_track)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                        var n = 0
                        audioGroups.forEach { g ->
                            for (i in 0 until g.length) {
                                if (!g.isTrackSupported(i)) continue
                                n++
                                val label = audioLabel(g.getTrackFormat(i), n)
                                val on = g.isTrackSelected(i)
                                TextButton(
                                    onClick = {
                                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, false)
                                            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i))
                                            .build()
                                        audioTick = tick2 + 1
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text((if (on) "✓  " else "     ") + label, Modifier.fillMaxWidth(), color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        if (n == 0) Text(stringResource(R.string.player_no_audio_tracks), style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = { TextButton(onClick = { showAudio = false }) { Text(stringResource(R.string.common_close)) } }
            )
        }

        if (showSleep) AlertDialog(
            onDismissRequest = { showSleep = false },
            title = { Text(stringResource(R.string.player_sleep_timer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (vm.sleepAt > 0L) {
                        val left = ((vm.sleepAt - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L) + 1L
                        Text("Pauses in about $left min", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(stringResource(R.string.player_pause_after), style = MaterialTheme.typography.bodySmall)
                    }
                    listOf(0 to "Off", 15 to "15 minutes", 30 to "30 minutes", 60 to "1 hour", 90 to "1.5 hours", 120 to "2 hours").forEach { (m, label) ->
                        TextButton(onClick = { vm.setSleepTimer(m); showSleep = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(label, Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleep = false }) { Text(stringResource(R.string.common_close)) } }
        )

        if (showSubtitles) AlertDialog(
            onDismissRequest = { showSubtitles = false },
            title = { Text(stringResource(R.string.player_subtitles)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.player_subtitles_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { subtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.player_choose_subtitle))
                    }
                    if (subtitleFile != null) {
                        Divider()
                        Text("Sync: ${if (subtitleOffset > 0) "+" else ""}%.1f s".format(Locale.US, subtitleOffset / 1000.0))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = {
                                subtitleFile?.let { file ->
                                    subtitleOffset -= 500
                                    subtitleStatus = applySubtitleFile(exo, req.url, file, subtitleOffset)
                                        ?.let { "Could not sync subtitle: $it" } ?: "Subtitle synchronization updated"
                                }
                            }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.player_subtitle_minus_half)) }
                            OutlinedButton(onClick = {
                                subtitleFile?.let { file ->
                                    subtitleOffset += 500
                                    subtitleStatus = applySubtitleFile(exo, req.url, file, subtitleOffset)
                                        ?.let { "Could not sync subtitle: $it" } ?: "Subtitle synchronization updated"
                                }
                            }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.player_subtitle_plus_half)) }
                            TextButton(onClick = {
                                subtitleFile?.let { file ->
                                    subtitleOffset = 0
                                    subtitleStatus = applySubtitleFile(exo, req.url, file, 0)
                                        ?.let { "Could not sync subtitle: $it" } ?: "Subtitle synchronization reset"
                                }
                            }) { Text(stringResource(R.string.player_subtitle_reset)) }
                        }
                    }
                    if (subtitleStatus.isNotBlank()) Text(subtitleStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitles = false }) { Text(stringResource(R.string.common_done)) } }
        )
    }
}

/** "English · 6ch", "Arabic", or "Track 2" when the stream does not name its audio tracks. */
private fun audioLabel(f: androidx.media3.common.Format, n: Int): String {
    val code = f.language.orEmpty()
    val lang = if (code.isNotBlank() && code != "und") java.util.Locale(code).displayLanguage.ifBlank { code } else ""
    val name = f.label.orEmpty().ifBlank { lang }.ifBlank { "Track $n" }
    val ch = if (f.channelCount > 0) " · ${f.channelCount}ch" else ""
    return name + ch
}

private fun applySubtitleFile(player: androidx.media3.exoplayer.ExoPlayer, videoUrl: String, original: File, offsetMs: Int): String? {
    return try {
        if (original.length() > 32L * 1024L * 1024L) {
            throw java.io.IOException("Subtitle file is larger than 32 MB")
        }
        val raw = decodeSubtitle(original.readBytes())
        val shifted = shiftSubtitleTimestamps(raw, offsetMs)
        // Trust the file content as well as the extension: some pickers report a generic name.
        val isVtt = original.extension.equals("vtt", true) || raw.trimStart().startsWith("WEBVTT", ignoreCase = true)
        // Reuse one derived file instead of leaving a new cache file behind for every sync tap.
        val out = File(original.parentFile, "${original.nameWithoutExtension}_lumora.${if (isVtt) "vtt" else "srt"}")
        out.writeText(shifted, Charsets.UTF_8)
        val mime = if (isVtt) "text/vtt" else "application/x-subrip"
        val config = androidx.media3.common.MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(out))
            .setMimeType(mime).setLanguage("und").setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT).build()
        val item = androidx.media3.common.MediaItem.Builder().setUri(splitStreamHeaders(videoUrl).url).setSubtitleConfigurations(listOf(config)).build()
        val position = player.currentPosition
        // isPlaying is false during buffering; playWhenReady preserves the user's intent.
        val shouldResume = player.playWhenReady
        player.replaceMediaItem(player.currentMediaItemIndex.coerceAtLeast(0), item)
        player.seekTo(position)
        player.playWhenReady = shouldResume
        null
    } catch (e: Exception) {
        e.message ?: "unknown error"
    }
}

/**
 * Subtitle files are often not UTF-8 (Arabic files are commonly windows-1256), and reading them as
 * UTF-8 turns every letter into "?". Detect the encoding instead of assuming one.
 */
internal fun decodeSubtitle(b: ByteArray): String {
    if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return String(b, 3, b.size - 3, Charsets.UTF_8)
    if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
    if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
    try {
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(b)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
    }
    val high = b.count { it.toInt() and 0x80 != 0 }
    val arabic = try { String(b, java.nio.charset.Charset.forName("windows-1256")) } catch (_: Exception) { null }
    if (arabic != null && high > 0 && arabic.count { it in '؀'..'ۿ' } * 2 >= high) return arabic
    return try { String(b, java.nio.charset.Charset.forName("windows-1252")) } catch (_: Exception) { String(b, Charsets.ISO_8859_1) }
}

private fun shiftSubtitleTimestamps(text: String, offsetMs: Int): String {
    // Standard SRT/VTT timestamps are HH:MM:SS,mmm, but some files use MM:SS,mmm.
    val regex = Regex("(?m)(?<!\\d)(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})[,.](\\d{3})")
    return regex.replace(text) { match ->
        val hadHours = match.groupValues[1].isNotEmpty()
        val h0 = match.groupValues[1].toLongOrNull() ?: 0L
        val m0 = match.groupValues[2].toLong()
        val s0 = match.groupValues[3].toLong()
        val ms0 = match.groupValues[4].toLong()
        val millis = ((h0 * 3600 + m0 * 60 + s0) * 1000 + ms0 + offsetMs).coerceAtLeast(0L)
        val h = millis / 3600000
        val m = (millis % 3600000) / 60000
        val sec = (millis % 60000) / 1000
        val ms = millis % 1000
        val separator = if (match.value.contains('.')) '.' else ','
        if (hadHours || h > 0) "%02d:%02d:%02d%s%03d".format(Locale.US, h, m, sec, separator, ms)
        else "%02d:%02d%s%03d".format(Locale.US, m, sec, separator, ms)
    }
}
