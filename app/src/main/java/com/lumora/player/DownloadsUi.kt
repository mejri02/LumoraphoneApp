@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.lumora.player

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** Small bar shown at the bottom while a video is minimized. Tap it to open the video again. */
@Composable
fun MiniPlayer(vm: AppVM, modifier: Modifier = Modifier, onExpand: () -> Unit = { vm.expand() }) {
    val req = vm.playing ?: return
    val primary = MaterialTheme.colorScheme.primary
    var pos by remember(req.url) { mutableLongStateOf(0L) }
    var dur by remember(req.url) { mutableLongStateOf(0L) }
    LaunchedEffect(req.url, req.kind, vm.isPlaying) {
        if (req.kind == "live") {
            // The mini-player only shows a LIVE label for channels; do not poll unused positions.
            pos = 0L
            dur = 0L
            return@LaunchedEffect
        }
        do {
            vm.exo?.let { player ->
                pos = player.currentPosition
                dur = player.duration.coerceAtLeast(0L)
            }
            if (!vm.isPlaying) break
            delay(500)
        } while (true)
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).clickable { onExpand() }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(56.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                val logo = req.item?.logo.orEmpty()
                if (logo.startsWith("http")) AsyncImage(model = logo, contentDescription = req.item?.name ?: req.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(req.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(
                    if (req.kind == "live") "● LIVE" else fmtTime(pos) + " / " + fmtTime(dur),
                    fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { vm.togglePlay() }) {
                Icon(if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(R.string.downloads_play_or_pause), tint = Color.White)
            }
            IconButton(onClick = { vm.closeDetail() }) { Icon(Icons.Default.Close, stringResource(R.string.common_close), tint = Color.White) }
        }
        if (req.kind != "live" && dur > 0L) {
            LinearProgressIndicator(
                progress = { (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = primary,
                trackColor = Color(0x33FFFFFF)
            )
        }
    }
}

/** Full list of downloaded movies and episodes, opened from the top bar. */
@Composable
fun DownloadsScreen(vm: AppVM, onBack: () -> Unit = { vm.showDownloads = false }) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().themeBackground().blockTouches().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.common_back)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_downloads), fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold)
                if (vm.downloads.isNotEmpty()) {
                    val used = vm.downloads.sumOf { d -> vm.dlInfo[d.item.key]?.done ?: 0L }
                    Text("${vm.downloads.size} item(s) · ${fmtBytes(used)} used", fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (vm.downloads.isEmpty()) {
            EmptyState(
                stringResource(R.string.downloads_empty_title),
                stringResource(R.string.downloads_empty_hint),
                illustration = R.drawable.empty_favorites
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize().restoreChildFocus(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(vm.downloads.toList(), key = { it.item.key }) { d ->
                    DownloadRow(vm, d, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
fun DownloadRow(vm: AppVM, d: Download, modifier: Modifier = Modifier) {
    val navigator = LocalAppNavigator.current
    val info = vm.dlInfo[d.item.key]
    val progressDescription = if (info != null && info.total > 0L) {
        stringResource(R.string.downloads_state_percent, info.percent)
    } else {
        stringResource(R.string.downloads_preparing)
    }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) ConfirmDialog(stringResource(R.string.downloads_delete_confirm), "\"" + d.item.name + "\" will be removed from this phone.", "Delete",
        { vm.deleteDownload(d) }, { confirmDelete = false }
    )
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = info?.status ?: stringResource(R.string.downloads_preparing)
                Text(
                    status,
                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    color = if (info?.failed == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { stateDescription = status }
                )
            }
            when {
                info?.ready == true -> IconButton(onClick = { navigator.openOffline(d) }) { Icon(Icons.Default.PlayArrow, stringResource(R.string.player_play)) }
                info?.failed == true -> IconButton(onClick = { vm.download(d.item) }) { Icon(Icons.Default.Refresh, stringResource(R.string.common_retry)) }
                info != null -> IconButton(onClick = { vm.download(d.item) }) {
                    Icon(
                        if (info.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        stringResource(if (info.paused) R.string.common_resume else R.string.common_pause)
                    )
                }
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.common_delete)) }
        }
        if (info != null && !info.ready && !info.failed) {
            Spacer(Modifier.height(8.dp))
            if (info.total > 0L) {
                LinearProgressIndicator(
                    progress = { info.percent / 100f },
                    modifier = Modifier.fillMaxWidth().semantics {
                        stateDescription = progressDescription
                    }
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().semantics {
                        stateDescription = progressDescription
                    }
                )
            }
            Text(
                "${info.percent}% · ${fmtBytes(info.done)} / ${fmtBytes(info.total)}",
                fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
