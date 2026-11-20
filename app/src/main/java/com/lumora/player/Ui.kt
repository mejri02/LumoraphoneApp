@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.lumora.player

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.paging.compose.LazyPagingItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun accent2(): Color = MaterialTheme.colorScheme.tertiary

@Composable
fun sectionGradient(): Brush = Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, accent2()))

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(sectionGradient()))
        Spacer(Modifier.width(10.dp))
        Text(title, fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(action, fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    sub: String = "",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector = Icons.Default.LiveTv,
    modifier: Modifier = Modifier,
    illustration: Int? = null
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (illustration != null) {
            androidx.compose.foundation.Image(
                painter = painterResource(illustration),
                contentDescription = title,
                modifier = Modifier.size(160.dp),
                contentScale = ContentScale.Fit
            )
        } else {
            Box(
                Modifier.size(76.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), accent2().copy(alpha = 0.18f)))),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp)) }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.SemiBold)
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(sub, fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = MaterialTheme.typography.titleMedium.lineHeight)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            Button(onClick = onAction, shape = RoundedCornerShape(24.dp)) { Text(actionLabel) }
        }
    }
}

/** Low-cost animated shimmer used by catalog, category and detail loading placeholders. */
fun Modifier.shimmer(): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val offset by transition.animateFloat(
        initialValue = -360f,
        targetValue = 720f,
        animationSpec = infiniteRepeatable(tween(1_150, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer-offset"
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    background(
        Brush.linearGradient(
            colors = listOf(base.copy(alpha = 0.55f), highlight, base.copy(alpha = 0.55f)),
            start = Offset(offset, 0f),
            end = Offset(offset + 360f, 160f)
        )
    )
}

@Composable
fun Modifier.tvFocusRing(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val isTelevision = LocalIsTelevision.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isTelevision && focused) 1.06f else 1f,
        label = "tv-focus-scale"
    )
    return this
        .onFocusChanged { focused = it.isFocused }
        .scale(scale)
        .then(
            if (isTelevision) Modifier.border(
                width = if (focused) 3.dp else 0.dp,
                color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = shape
            ) else Modifier
        )
}

/**
 * Keeps the last focused child of a scrolling collection when focus leaves for an overlay
 * (details, Settings, or a dialog) and then returns.
 */
fun Modifier.restoreChildFocus(): Modifier = focusRestorer()

@Composable
fun CatalogLoadingSkeleton(rows: Int = 7) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(rows) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).shimmer())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.62f).height(14.dp).clip(RoundedCornerShape(8.dp)).shimmer())
                    Box(Modifier.fillMaxWidth(0.38f).height(10.dp).clip(RoundedCornerShape(8.dp)).shimmer())
                }
                Box(Modifier.size(28.dp).clip(CircleShape).shimmer())
            }
        }
    }
}

@Composable
fun PosterGridLoadingSkeleton(modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        userScrollEnabled = false
    ) {
        items(12) { index ->
            Column {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(14.dp)).shimmer()
                )
                Spacer(Modifier.height(7.dp))
                Box(
                    Modifier.fillMaxWidth(if (index % 3 == 0) 0.58f else 0.82f)
                        .height(13.dp).clip(RoundedCornerShape(6.dp)).shimmer()
                )
                Box(
                    Modifier.padding(top = 4.dp).fillMaxWidth(0.46f)
                        .height(10.dp).clip(RoundedCornerShape(6.dp)).shimmer()
                )
            }
        }
    }
}

@Composable
fun DetailLoadingSkeleton() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(4) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).shimmer())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.8f).height(13.dp).clip(RoundedCornerShape(7.dp)).shimmer())
                    Box(Modifier.fillMaxWidth(0.46f).height(10.dp).clip(RoundedCornerShape(7.dp)).shimmer())
                }
            }
        }
    }
}

/** Rounded poster with an optional progress line, favourite star and download badge. */
@Composable
fun PosterCard(
    item: Item,
    modifier: Modifier = Modifier,
    ratio: Float = 2f / 3f,
    progress: Float = -1f,
    fav: Boolean = false,
    dl: DlInfo? = null,
    onClick: () -> Unit,
    onLong: () -> Unit = {}
) {
    val radius = LocalThemeSpec.current?.corner ?: 16.dp
    val favoriteDescription = stringResource(if (fav) R.string.actions_remove_favorite else R.string.actions_add_favorite)
    val downloadDescription = when {
        dl?.ready == true -> stringResource(R.string.downloads_state_ready)
        dl?.failed == true -> stringResource(R.string.downloads_state_failed)
        dl?.paused == true -> stringResource(R.string.downloads_state_paused)
        dl != null -> stringResource(R.string.downloads_state_percent, dl.percent)
        progress >= 0f -> stringResource(R.string.playback_progress_percent, (progress * 100).toInt())
        else -> ""
    }
    val cardStateDescription = listOfNotNull(
        favoriteDescription.takeIf { fav },
        downloadDescription.takeIf { it.isNotBlank() }
    ).joinToString(", ")
    Column(
        modifier
            .clip(RoundedCornerShape(radius))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .tvFocusRing(RoundedCornerShape(radius))
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = item.name
                if (cardStateDescription.isNotBlank()) stateDescription = cardStateDescription
            }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(radius))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (item.logo.startsWith("http")) {
                AsyncImage(
                    model = item.logo, contentDescription = item.name, contentScale = ContentScale.Crop,
                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(item.name.take(2).uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Bold)
                }
            }
            if (item.rating > 0.0) {
                Text(
                    "★ %.1f".format(item.rating),
                    color = MaterialTheme.colorScheme.tertiary, fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(7.dp)
                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)).padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
            val favoriteVisibility by animateFloatAsState(
                targetValue = if (fav) 1f else 0f,
                label = "favorite-visibility"
            )
            Icon(
                Icons.Default.Star,
                stringResource(if (fav) R.string.actions_remove_favorite else R.string.actions_add_favorite),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).size(16.dp)
                    .scale(0.8f + favoriteVisibility * 0.2f).alpha(favoriteVisibility)
                    .clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)).padding(2.dp)
            )
            if (dl != null) DownloadBadge(dl, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            if (progress >= 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        Text(
            item.name, fontSize = MaterialTheme.typography.bodySmall.fontSize, fontWeight = FontWeight.Medium, maxLines = 2,
            overflow = TextOverflow.Ellipsis, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp)
        )
    }
}

/** Landscape "hero" tile used by the widescreen and dashboard home layouts. */
@Composable
fun WideCard(
    item: Item,
    modifier: Modifier = Modifier,
    progress: Float = -1f,
    kicker: String? = null,
    onClick: () -> Unit
) {
    val radius = LocalThemeSpec.current?.corner ?: 16.dp
    Box(
        modifier.width(264.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onClick() }
    ) {
        if (item.logo.startsWith("http")) AsyncImage(
            model = item.logo, contentDescription = item.name, contentScale = ContentScale.Crop,
            placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))))
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            if (kicker != null) Text(kicker.uppercase(), color = MaterialTheme.colorScheme.primary, fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (progress >= 0f) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}

/** A compact horizontal row: small artwork, title, subtitle and optional progress. */
@Composable
fun MediaRow(
    item: Item,
    subtitle: String = "",
    progress: Float = -1f,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalThemeSpec.current?.corner ?: 16.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) 0.72f else 0.55f))
            .clickable { onClick() }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(58.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (item.logo.startsWith("http")) AsyncImage(model = item.logo, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(item.name.take(1).uppercase(), modifier = Modifier.align(Alignment.Center), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (progress >= 0f) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = progress.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
            }
        }
        if (trailing != null) { Spacer(Modifier.width(6.dp)); trailing() }
        else Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun DownloadBadge(dl: DlInfo, modifier: Modifier = Modifier) {
    val (icon, tint) = when {
        dl.failed -> Icons.Default.ErrorOutline to MaterialTheme.colorScheme.error
        dl.ready -> Icons.Default.OfflinePin to MaterialTheme.colorScheme.tertiary
        dl.paused -> Icons.Default.PauseCircle to MaterialTheme.colorScheme.onSurfaceVariant
        else -> Icons.Default.Downloading to MaterialTheme.colorScheme.primary
    }
    Box(
        modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.animation.AnimatedContent(targetState = icon, label = "download-state") { stateIcon ->
            Icon(stateIcon, dl.status, tint = tint, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Text(
        text, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) primary else MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    )
}

@Composable
fun SortPills(vm: AppVM) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items = ITEM_SORTS) { (key, label) ->
            Pill(label, vm.itemSort == key) { vm.changeItemSort(key) }
        }
    }
}

@Composable
fun PosterGrid(
    vm: AppVM,
    list: List<Item>,
    modifier: Modifier = Modifier,
    preserveOrder: Boolean = false
) {
    val navigator = LocalAppNavigator.current
    val minTile = when (vm.gridSize) {
        0 -> 86.dp
        2 -> 132.dp
        else -> 104.dp
    }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selectedSort = vm.itemSort
    val sorted by produceState(
        initialValue = list.take(3000).distinctBy { it.key },
        list,
        selectedSort,
        preserveOrder
    ) {
        value = withContext(Dispatchers.Default) {
            gridCatalogItems(list, selectedSort, preserveOrder)
        }
    }
    val progressByKey = remember(vm.progress.toList()) { vm.progress.associateBy { it.item.key } }
    val favoriteKeys = remember(vm.favs.toList()) { vm.favs.mapTo(HashSet()) { it.key } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minTile),
        modifier = modifier.fillMaxSize().restoreChildFocus(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp + nav),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(sorted, key = { it.key }) { item ->
            val prog = progressByKey[item.key]
            PosterCard(
                item = item,
                modifier = Modifier.animateItem(),
                progress = if (prog != null && prog.dur > 0) (prog.pos.toFloat() / prog.dur.toFloat()).coerceIn(0f, 1f) else -1f,
                fav = item.key in favoriteKeys,
                dl = vm.dlInfo[item.key],
                onClick = { navigator.openItem(item, true) },
                onLong = { vm.actionItem = item }
            )
        }
    }
}

@Composable
fun PagingPosterGrid(
    vm: AppVM,
    items: LazyPagingItems<Item>,
    modifier: Modifier = Modifier
) {
    val navigator = LocalAppNavigator.current
    val minTile = when (vm.gridSize) {
        0 -> 86.dp
        2 -> 132.dp
        else -> 104.dp
    }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val progressByKey = remember(vm.progress.toList()) { vm.progress.associateBy { it.item.key } }
    val favoriteKeys = remember(vm.favs.toList()) { vm.favs.mapTo(HashSet()) { it.key } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minTile),
        modifier = modifier.fillMaxSize().restoreChildFocus(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp + nav),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(
            count = items.itemCount,
            key = { index -> items.peek(index)?.key ?: "paging-placeholder-$index" }
        ) { index ->
            val item = items[index] ?: return@items
            val prog = progressByKey[item.key]
            PosterCard(
                item = item,
                modifier = Modifier.animateItem(),
                progress = if (prog != null && prog.dur > 0) {
                    (prog.pos.toFloat() / prog.dur.toFloat()).coerceIn(0f, 1f)
                } else {
                    -1f
                },
                fav = item.key in favoriteKeys,
                dl = vm.dlInfo[item.key],
                onClick = { navigator.openItem(item, true) },
                onLong = { vm.actionItem = item }
            )
        }
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, fontSize = MaterialTheme.typography.bodyMedium.fontSize) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onValueChange("") }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun StatTile(label: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier.clip(RoundedCornerShape(LocalThemeSpec.current?.corner ?: 16.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(14.dp)
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(10.dp))
        Text(value, fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** A widescreen hero panel for the Cinema home layout. */
@Composable
fun HeroBanner(
    item: Item,
    kicker: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onDetails: () -> Unit
) {
    val radius = LocalThemeSpec.current?.corner ?: 16.dp
    Box(modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val art = item.logo
        if (art.startsWith("http")) {
            AsyncImage(
                model = art, contentDescription = item.name, contentScale = ContentScale.Crop,
                placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), MaterialTheme.colorScheme.surface))
            )
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)) {
            Text(kicker.uppercase(), color = MaterialTheme.colorScheme.primary, fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(6.dp))
            Text(item.name, color = MaterialTheme.colorScheme.onSurface, fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Black, lineHeight = MaterialTheme.typography.headlineSmall.lineHeight, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodySmall.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.height(42.dp).clip(RoundedCornerShape(23.dp)).background(sectionGradient())
                        .clickable { onPlay() }.padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.player_play), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold, fontSize = MaterialTheme.typography.bodyMedium.fontSize)
                    }
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(onClick = onDetails, shape = RoundedCornerShape(23.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                    Text(stringResource(R.string.player_details), fontSize = MaterialTheme.typography.bodyMedium.fontSize)
                }
            }
        }
    }
}

@Composable
fun GlassSurface(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(22.dp), content: @Composable ColumnScope.() -> Unit) {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (light) 0.82f else 0.92f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { Column(Modifier.padding(14.dp), content = content) }
}

/** The Lumora word mark: gradient tile with an L, used on the home bar and in About. */
@Composable
fun BrandMark(size: Dp = 34.dp, showName: Boolean = true, subtitle: String? = null, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape((size.value * 0.3f).dp)).background(sectionGradient()),
            contentAlignment = Alignment.Center
        ) {
            Text("L", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Black, fontSize = (size.value * 0.52f).sp)
        }
        if (showName) {
            Spacer(Modifier.width(9.dp))
            Column {
                Text(
                    "LUMORA", color = MaterialTheme.colorScheme.onSurface, fontSize = MaterialTheme.typography.bodyLarge.fontSize,
                    fontWeight = FontWeight.Black, letterSpacing = 2.6.sp
                )
                Text(
                    subtitle ?: "IPTV PLAYER", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = MaterialTheme.typography.labelSmall.fontSize,
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/** A small rounded label used for categories, live badges and metadata. */
@Composable
fun Tag(text: String, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

@Composable
fun Modifier.blockTouches(): Modifier {
    val src = remember { MutableInteractionSource() }
    return this.clickable(interactionSource = src, indication = null) {}
}
