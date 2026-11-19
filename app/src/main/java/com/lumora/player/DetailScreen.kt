@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.lumora.player

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.drawable.ColorDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage

@Composable
fun DetailScreen(
    vm: AppVM,
    item: Item,
    fullscreenRoute: Boolean = false,
    onOpenPlayer: () -> Unit = {},
    onExitPlayer: () -> Unit = {}
) {
    val act = LocalContext.current as Activity
    val adaptiveInfo = androidx.compose.material3.adaptive.currentWindowAdaptiveInfo()
    val expandedWindow = adaptiveInfo.windowSizeClass.isWidthAtLeastBreakpoint(
        androidx.window.core.layout.WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND
    )
    val req = vm.playing
    val full = req != null && vm.full
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    fun toggleFull() {
        if (full) {
            vm.full = false
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            if (fullscreenRoute) onExitPlayer()
        } else {
            onOpenPlayer()
        }
    }

    DisposableEffect(full) {
        val w = act.window
        val c = WindowCompat.getInsetsController(w, w.decorView)
        val previousBackground = w.decorView.background
        val previousCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            w.attributes.layoutInDisplayCutoutMode
        } else {
            null
        }
        if (full) {
            WindowCompat.setDecorFitsSystemWindows(w, false)
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
            w.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        } else {
            // MainActivity uses edge-to-edge for the normal UI as well. Explicitly restore
            // the normal window state after fullscreen so a subsequent screen is not left
            // with fullscreen's hidden bars or cutout configuration.
            WindowCompat.setDecorFitsSystemWindows(w, false)
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (full) {
                c.show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(w, false)
                w.setBackgroundDrawable(previousBackground)
                if (previousCutoutMode != null) {
                    w.attributes = w.attributes.apply {
                        layoutInDisplayCutoutMode = previousCutoutMode
                    }
                }
            }
        }
    }

    BackHandler(enabled = !vm.pip) {
        if (full) toggleFull() else if (req != null) vm.minimize() else vm.closeDetail()
    }

    val rootModifier = if (full) Modifier.fillMaxSize().background(Color.Black)
    else Modifier.fillMaxSize().themeBackground()
    BoxWithConstraints(rootModifier) {
        val playerH = maxWidth * 9f / 16f
        if (vm.pip && req != null) {
            PlayerPane(
                vm,
                req,
                full = true,
                pip = true,
                onToggleFull = {},
                onBack = {},
                modifier = Modifier.fillMaxSize()
            )
        } else {
            /*
             * Keep the PlayerPane at one stable composition position. Moving an AndroidView
             * between a tablet Row and a fullscreen branch makes Compose dispose the PlayerView,
             * briefly detaches the ExoPlayer surface, and produces the fullscreen flicker reported
             * when rotating or zapping. Only the wrapper's layout changes now; the PlayerView and
             * ExoPlayer stay attached to the same composition node.
             */
            if (!full) {
                if (expandedWindow && req != null) {
                    DetailContent(
                        vm,
                        item,
                        0.dp,
                        playing = true,
                        modifier = Modifier.fillMaxWidth(0.5f).fillMaxHeight().align(Alignment.TopEnd)
                    )
                } else {
                    DetailContent(
                        vm,
                        item,
                        if (req != null) statusTop + playerH else 0.dp,
                        req != null
                    )
                }
            }

            if (req != null) {
                key("stable-player-pane") {
                    Box(
                        modifier = when {
                            full -> Modifier.fillMaxSize().align(Alignment.TopStart)
                            expandedWindow -> Modifier.fillMaxWidth(0.5f).fillMaxHeight().align(Alignment.TopStart)
                            else -> Modifier.fillMaxWidth().padding(top = statusTop).height(playerH).align(Alignment.TopStart)
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        PlayerPane(
                            vm,
                            req,
                            full = full,
                            pip = false,
                            onToggleFull = { toggleFull() },
                            onBack = { if (full) toggleFull() else vm.minimize() },
                            modifier = if (full || !expandedWindow) Modifier.fillMaxSize()
                            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCell(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clickable { onClick() }.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailContent(
    vm: AppVM,
    item: Item,
    topPad: Dp,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val meta = vm.meta
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val isSeries = item.kind == "series"
    val isLive = item.kind == "live"
    val seasons = remember(vm.episodes) { vm.episodes.map { it.season }.distinct() }
    var sel by remember(item.id, vm.episodes.size) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
    val curEp = vm.playing?.item
    LaunchedEffect(curEp?.id) {
        if (curEp != null && curEp.kind == "ep" && curEp.season > 0) sel = curEp.season
    }
    var moreText by remember(item.id) { mutableStateOf(false) }
    val poster = meta?.poster?.ifBlank { null } ?: item.logo
    val shown = remember(vm.episodes, sel) { vm.episodes.filter { it.season == sel } }

    LazyColumn(modifier.fillMaxSize().restoreChildFocus(), contentPadding = PaddingValues(top = topPad, bottom = 28.dp + navBottom)) {
        // ---------- header ----------
        item {
            if (!playing) {
                Box(Modifier.fillMaxWidth()) {
                    val back = meta?.backdrop?.ifBlank { null } ?: poster
                    if (back.startsWith("http")) {
                        AsyncImage(
                            model = back, contentDescription = item.name, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(430.dp), alpha = 0.35f
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().height(430.dp)
                            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f), MaterialTheme.colorScheme.background)))
                    )
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.width(if (isLive) 170.dp else 200.dp).aspectRatio(if (isLive) 1f else 2f / 3f)
                                .clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (poster.startsWith("http")) {
                                AsyncImage(
                                    model = poster, contentDescription = item.name,
                                    contentScale = if (isLive) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().then(if (isLive) Modifier.padding(20.dp) else Modifier)
                                )
                            } else {
                                Text(item.name.take(2).uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.headlineLarge.fontSize, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Box(
                        Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(48.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)).clickable { vm.closeDetail() },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Close, stringResource(R.string.common_close), tint = MaterialTheme.colorScheme.onSurface) }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(60.dp).aspectRatio(if (isLive) 1f else 2f / 3f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        if (poster.startsWith("http")) AsyncImage(
                            model = poster, contentDescription = item.name,
                            contentScale = if (isLive) ContentScale.Fit else ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(vm.playing?.title ?: item.name, fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        MetaLine(item, meta)
                    }
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable { vm.closeDetail() },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Close, stringResource(R.string.common_close), modifier = Modifier.size(20.dp)) }
                }
            }
        }

        // ---------- title block (only before playing) ----------
        if (!playing) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (item.group.isNotBlank()) Text(
                    item.group, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(item.name, fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = MaterialTheme.typography.titleLarge.lineHeight)
                Spacer(Modifier.height(6.dp))
                MetaLine(item, meta, center = true)
            }
        }

        // ---------- play + actions ----------
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (!playing) {
                    val target: Item? = if (isSeries) vm.nextEpisodeFor(item) else item
                    val prog = target?.let { t -> vm.progressOf(t) }
                    val label = when {
                        isSeries && target != null ->
                            (if (prog != null || vm.progress.any { p -> p.item.parent == item.id }) "Resume" else "Play") + "  S${target.season}E${target.num}"
                        prog != null && vm.resumeOn -> "Resume  " + fmtTime(prog)
                        else -> "Play"
                    }
                    val enabled = !isSeries || target != null
                    Box(
                        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (enabled) Brush.horizontalGradient(listOf(primary, accent2())) else Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)))
                            .clickable(enabled = enabled) {
                                if (isSeries) vm.nextEpisodeFor(item)?.let { e -> vm.playEpisode(item, e) } else vm.play(item)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSeries && vm.episodesLoading) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(label, color = MaterialTheme.colorScheme.onPrimary, fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    val fav = vm.isFav(item)
                    ActionCell(
                        if (fav) Icons.Default.Star else Icons.Default.StarBorder, if (fav) "Saved" else "Favorite",
                        if (fav) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)
                    ) { vm.toggleFav(item) }
                    ActionCell(Icons.Default.Cast, "Cast to TV", if (TvLink.paired()) primary else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)) {
                        vm.castItem(item)
                    }
                    if (item.kind == "vod" || item.kind == "ep") {
                        val d = vm.dlInfo[item.key]
                        ActionCell(
                            when {
                                d?.ready == true -> Icons.Default.Check
                                d?.paused == true -> Icons.Default.PlayArrow
                                d?.failed == true -> Icons.Default.Refresh
                                d != null -> Icons.Default.Pause
                                else -> Icons.Default.Download
                            },
                            when {
                                d == null -> "Download"
                                d.ready -> "Offline"
                                d.paused -> "Resume"
                                d.failed -> "Retry"
                                else -> "${d.percent}%"
                            },
                            if (d?.ready == true) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)
                        ) { vm.download(item) }
                    }
                }
            }
        }

        // ---------- description ----------
        val plot = meta?.plot.orEmpty()
        if (plot.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(
                    plot, fontSize = MaterialTheme.typography.bodyMedium.fontSize, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight, color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (moreText) 50 else 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { moreText = !moreText }
                )
                if (!meta?.cast.isNullOrBlank()) Text(
                    "Cast: " + meta!!.cast, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (moreText) 6 else 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)
                )
                if (!meta?.director.isNullOrBlank()) Text(
                    "Director: " + meta!!.director, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        // ---------- series: seasons + episodes ----------
        if (isSeries) {
            if (vm.episodesLoading) item {
                DetailLoadingSkeleton()
            } else if (vm.episodes.isEmpty()) item {
                Text(stringResource(R.string.detail_no_episodes), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                item {
                    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.detail_episodes), fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(pluralStringResource(R.plurals.episode_count, vm.episodes.size, vm.episodes.size), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (seasons.size > 1) item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { sn ->
                            val on = sn == sel
                            Text(
                                "Season $sn", fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(20.dp))
                                    .background(if (on) primary else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { sel = sn }.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                items(shown) { e -> EpisodeRow(vm, item, e, curEp?.id == e.id) }
            }
        }

        // ---------- live: more channels in the same category ----------
        if (isLive && vm.playList.size > 1) {
            item {
                Text(
                    "More in " + item.group, fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)
                )
            }
            items(vm.playList) { c ->
                val cur = c.id == (vm.playing?.item?.id ?: item.id)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (cur) primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface)
                        .clickable { vm.zapTo(c) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        if (c.logo.startsWith("http")) AsyncImage(model = c.logo, contentDescription = c.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp))
                        else Text(c.name.take(2).uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (cur) FontWeight.SemiBold else FontWeight.Normal)
                    if (cur) Icon(Icons.Default.PlayArrow, null, tint = primary)
                }
            }
        }
    }
}

@Composable
private fun MetaLine(item: Item, meta: Meta?, center: Boolean = false) {
    val parts = ArrayList<String>()
    val r = meta?.rating?.takeIf { it > 0.0 } ?: item.rating.takeIf { it > 0.0 }
    if (r != null) parts.add("★ " + "%.1f".format(r))
    meta?.year?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    meta?.duration?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    meta?.genre?.takeIf { it.isNotBlank() }?.let { parts.add(it.split(",", "/").first().trim()) }
    if (item.kind == "live") parts.add("Live")
    if (parts.isEmpty()) return
    Text(
        parts.joinToString("  ·  "), fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (center) TextAlign.Center else TextAlign.Start, modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun EpisodeRow(vm: AppVM, serie: Item, e: Item, current: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    val prog = vm.progress.firstOrNull { p -> p.item.key == e.key }
    val frac = if (prog != null && prog.dur > 0) (prog.pos.toFloat() / prog.dur.toFloat()).coerceIn(0f, 1f) else 0f
    val dl = vm.dlInfo[e.key]
    val offlineFile = vm.downloads.firstOrNull { d -> d.item.key == e.key }
    val named = e.copy(name = serie.name + " · S" + e.season + "E" + e.num)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(16.dp))
            .background(if (current) primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
            .then(if (current) Modifier.border(1.dp, primary.copy(alpha = 0.6f), RoundedCornerShape(16.dp)) else Modifier)
            .clickable { vm.playEpisode(serie, e) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (e.logo.startsWith("http")) AsyncImage(model = e.logo, contentDescription = e.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                Icon(if (current) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(28.dp))
            }
            if (frac > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(3.dp).background(primary))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "EPISODE ${e.num}" + (if (current) "  ·  NOW PLAYING" else ""), fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.Bold,
                color = primary, letterSpacing = 0.6.sp
            )
            Text(e.name, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            val sub = e.info.ifBlank { e.plot }
            if (sub.isNotBlank()) Text(sub, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        IconButton(onClick = {
            val ready = offlineFile
            when {
                // A finished file usually means "watch offline"; a missing file is re-downloaded.
                dl?.ready == true && ready != null -> vm.playOffline(ready)
                dl?.ready == true -> vm.download(named)
                else -> vm.download(named)
            }
        }) {
            when {
                dl?.ready == true -> Icon(Icons.Default.PlayArrow, stringResource(R.string.downloads_state_ready), tint = MaterialTheme.colorScheme.tertiary)
                dl?.failed == true -> Icon(Icons.Default.Refresh, stringResource(R.string.downloads_retry), tint = MaterialTheme.colorScheme.error)
                dl?.paused == true -> Icon(Icons.Default.PlayArrow, stringResource(R.string.downloads_resume), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                dl != null -> Text("${dl.percent}%", fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Icon(Icons.Default.Download, stringResource(R.string.common_download), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
