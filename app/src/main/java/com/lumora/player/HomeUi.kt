@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lumora.player

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

// ======================= HOME =======================

@Composable
fun HomeTab(
    vm: AppVM,
    onSeeAll: () -> Unit,
    onFavorites: () -> Unit,
    onAddSource: () -> Unit,
    onOpenCatalog: (String) -> Unit
) {
    LaunchedEffect(vm.activeSrc) {
        vm.load("live")
        vm.load("vod")
        vm.load("series")
    }
    when (currentLayout()) {
        UiLayout.CINEMA -> HomeCinema(vm, onSeeAll, onAddSource)
        UiLayout.GLASS -> HomeGlass(vm, onSeeAll, onAddSource)
        UiLayout.NEON -> HomeNeon(vm, onSeeAll, onFavorites, onAddSource, onOpenCatalog)
        else -> HomeClassic(vm, onSeeAll, onAddSource)
    }
}

private data class HomeData(
    val cw: List<Progress>,
    val live: ImmutableList<Item>,
    val vod: ImmutableList<Item>,
    val ser: ImmutableList<Item>,
    val channels: List<Item>,
    val movies: List<Item>,
    val shows: List<Item>
)

@Composable
private fun homeHighlights(list: ImmutableList<Item>, unlocked: Boolean, pin: String): List<Item> {
    val highlights by produceState(emptyList<Item>(), list, unlocked, pin) {
        value = withContext(Dispatchers.Default) {
            list.asSequence()
                .filter { unlocked || pin.isEmpty() || !ADULT.containsMatchIn(it.group) }
                .distinctBy { it.key }
                .sortedByDescending { it.added }
                .take(14)
                .toList()
        }
    }
    return highlights
}

@Composable
private fun homeData(vm: AppVM): HomeData {
    val live = vm.visibleItems("live")
    val vod = vm.visibleItems("vod")
    val ser = vm.visibleItems("series")
    val movies = homeHighlights(vod, vm.unlocked, vm.pin)
    val shows = homeHighlights(ser, vm.unlocked, vm.pin)
    return HomeData(
        cw = vm.continueWatching(),
        live = live, vod = vod, ser = ser,
        channels = vm.mostViewed().map { vm.displayItem(it.item) }.filter(vm::isItemVisible)
            .ifEmpty { live.take(12) }.filter { !vm.locked(it.group) }.distinctBy { it.key },
        movies = movies,
        shows = shows
    )
}

@Composable
private fun HomeClassic(vm: AppVM, onSeeAll: () -> Unit, onAddSource: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val h = homeData(vm)
    val cw = h.cw
    val channels = h.channels
    val movies = h.movies
    val shows = h.shows
    val busy = vm.isLoading("live") || vm.isLoading("vod") || vm.isLoading("series")

    LazyColumn(Modifier.fillMaxSize().restoreChildFocus(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) }
        if (vm.sources.isEmpty()) item {
            Column(
                Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), accent2().copy(alpha = 0.25f))))
                    .padding(22.dp)
            ) {
                Text(stringResource(R.string.home_welcome), fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.home_add_source_description), Modifier.padding(top = 6.dp, bottom = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onAddSource) { Text(stringResource(R.string.source_add_title)) }
            }
        }
        if (cw.isNotEmpty()) {
            item { SectionHeader("Continue watching", null) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(cw) { p ->
                        PosterCard(
                            item = p.item,
                            modifier = Modifier.width(128.dp),
                            ratio = 2f / 3f,
                            progress = if (p.dur > 0) p.pos.toFloat() / p.dur.toFloat() else 0f,
                            onClick = { navigator.openItem(p.item, true) },
                            onLong = { vm.actionItem = p.item }
                        )
                    }
                }
            }
        }
        if (channels.isNotEmpty()) {
            item { SectionHeader("Channels", "See all", onSeeAll) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(channels) { ch ->
                        PosterCard(
                            item = ch, modifier = Modifier.width(104.dp), ratio = 1f, fav = vm.isFav(ch),
                            onClick = { navigator.openItem(ch, false) }, onLong = { vm.actionItem = ch }
                        )
                    }
                }
            }
        }
        if (movies.isNotEmpty()) {
            item { SectionHeader("New movies", "See all", onSeeAll) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(movies) { m ->
                        PosterCard(
                            item = m, modifier = Modifier.width(116.dp), ratio = 2f / 3f,
                            fav = vm.isFav(m), dl = vm.dlInfo[m.key],
                            onClick = { navigator.openItem(m, false) }, onLong = { vm.actionItem = m }
                        )
                    }
                }
            }
        }
        if (shows.isNotEmpty()) {
            item { SectionHeader("New series", "See all", onSeeAll) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shows) { m ->
                        PosterCard(
                            item = m, modifier = Modifier.width(116.dp), ratio = 2f / 3f, fav = vm.isFav(m),
                            onClick = { navigator.openItem(m, false) }, onLong = { vm.actionItem = m }
                        )
                    }
                }
            }
        }
    }
}

// ======================= CATALOG (categories) =======================

data class GroupInfo(val name: String, val count: Int, val logo: String)

fun buildGroups(all: ImmutableList<Item>, sort: String): List<GroupInfo> {
    val counts = LinkedHashMap<String, Int>()
    val logos = HashMap<String, String>()
    for (it in all) {
        val g = groupName(it.group)
        counts[g] = (counts[g] ?: 0) + 1
        if (!logos.containsKey(g) && it.logo.startsWith("http")) logos[g] = it.logo
    }
    val list = counts.map { e -> GroupInfo(e.key, e.value, logos[e.key] ?: "") }
    return if (sort == "az") list.sortedBy { g -> g.name.lowercase() } else list.sortedByDescending { g -> g.count }
}

@Composable
private fun GroupCard(
    g: GroupInfo,
    kind: String,
    icon: ImageVector,
    all: Boolean,
    locked: Boolean,
    pinnedLabel: String? = null,
    itemModifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val categoryTitle = pinnedLabel ?: if (all) stringResource(R.string.category_all_titles)
    else g.name.ifBlank { stringResource(R.string.category_uncategorized) }
    val categoryCount = pluralStringResource(R.plurals.item_count, g.count, g.count)
    val categoryDescription = listOfNotNull(
        categoryTitle,
        g.name.takeIf { pinnedLabel != null && it.isNotBlank() },
        categoryCount
    ).joinToString(", ")
    Row(
        itemModifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface).clickable { onClick() }
            .tvFocusRing(RoundedCornerShape(20.dp))
            .clearAndSetSemantics {
                contentDescription = categoryDescription
                role = Role.Button
            }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(58.dp).clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.linearGradient(
                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!all && !locked && g.logo.isNotEmpty()) {
                AsyncImage(
                    model = g.logo, contentDescription = g.name.ifBlank { stringResource(R.string.category_all_titles) },
                    contentScale = if (kind == "live") ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (kind == "live") Modifier.padding(8.dp) else Modifier)
                )
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.13f)))
            } else {
                Icon(if (locked) Icons.Default.Lock else icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                categoryTitle,
                fontSize = MaterialTheme.typography.bodyLarge.fontSize, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (pinnedLabel != null) {
                Text(g.name, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(pluralStringResource(R.plurals.item_count, g.count, g.count), fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun CatalogTab(vm: AppVM, requestedKind: String = "vod", onSelectKind: (String) -> Unit = {}) {
    val navigator = LocalAppNavigator.current
    val kinds = listOf(
        Triple("live", stringResource(R.string.catalog_live_tv), Icons.Default.LiveTv),
        Triple("vod", stringResource(R.string.home_movies), Icons.Default.Movie),
        Triple("series", stringResource(R.string.home_series), Icons.Default.Subscriptions)
    )
    var k by rememberSaveable { mutableIntStateOf(kinds.indexOfFirst { it.first == requestedKind }.coerceAtLeast(0)) }
    LaunchedEffect(requestedKind) {
        k = kinds.indexOfFirst { it.first == requestedKind }.coerceAtLeast(0)
    }
    var gq by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    val kind = kinds[k].first
    LaunchedEffect(kind, vm.activeSrc) { vm.load(kind) }
    val all = vm.visibleItems(kind)
    val groupSort = vm.sort
    val groups by produceState<List<GroupInfo>?>(null, all, groupSort) {
        value = withContext(Dispatchers.Default) { buildGroups(all, groupSort) }
    }
    val shown = remember(groups, gq) {
        groups?.let { current ->
            if (gq.isBlank()) current else current.filter { g -> g.name.contains(gq.trim(), ignoreCase = true) }
        }
    }
    val recentlyOpened = remember(groups, kind, vm.activeSrc) {
        val recentName = vm.recentCategory(kind)
        groups?.firstOrNull { it.name == recentName }
    }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val loading = vm.isLoading(kind)
    val updated = vm.updatedAt[kind] ?: 0L

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_catalog), fontSize = MaterialTheme.typography.headlineMedium.fontSize, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        loading && all.isNotEmpty() -> "Updating…"
                        updated > 0L -> stringResource(
                            R.string.catalog_updated,
                            DateUtils.getRelativeTimeSpanString(updated, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        )
                        else -> " "
                    }, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { searchExpanded = !searchExpanded; if (!searchExpanded) gq = "" }) {
                Icon(
                    if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                    stringResource(if (searchExpanded) R.string.common_close else R.string.common_search)
                )
            }
        }
        // kind switcher
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface).padding(4.dp)
        ) {
            kinds.forEachIndexed { i, p ->
                val on = i == k
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (on) Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, accent2())) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { k = i; gq = ""; onSelectKind(p.first) }
                    .semantics { selected = on; role = Role.Tab }
                    .heightIn(min = 48.dp).padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(p.third, null, tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(p.second, fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(visible = searchExpanded) {
            OutlinedTextField(
                value = gq, onValueChange = { v -> gq = v }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(18.dp),
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (gq.isNotEmpty()) IconButton(onClick = { gq = "" }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) } },
                placeholder = { Text(stringResource(R.string.home_search_categories)) },
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = Color.Transparent
                )
            )
        }
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = { vm.load(kind, force = true) },
            modifier = Modifier.fillMaxSize()
        ) {
        when {
            vm.src() == null -> EmptyState(
                stringResource(R.string.home_no_sources),
                stringResource(R.string.empty_add_source),
                illustration = R.drawable.empty_sources
            )
            loading && all.isEmpty() -> CatalogLoadingSkeleton()
            all.isEmpty() && !vm.catalogErrors[kind].isNullOrBlank() -> EmptyState(
                stringResource(R.string.error_connection),
                vm.catalogErrors[kind].orEmpty(),
                stringResource(R.string.common_retry),
                onAction = { vm.load(kind, true) }
            )
            all.isEmpty() -> EmptyState(
                stringResource(R.string.home_no_items),
                stringResource(R.string.home_load_failed),
                stringResource(R.string.common_retry),
                onAction = { vm.load(kind, true) },
                illustration = R.drawable.empty_results
            )
            groups == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> {
                val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(Modifier.fillMaxSize().restoreChildFocus(), contentPadding = PaddingValues(bottom = 12.dp + nav)) {
                    vm.catalogErrors[kind]?.takeIf { it.isNotBlank() }?.let { error ->
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                                TextButton(onClick = { vm.load(kind, true) }) {
                                    Text(stringResource(R.string.common_retry), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                    if (gq.isBlank() && recentlyOpened != null) item {
                        val lockedRecent = vm.locked(recentlyOpened.name)
                        GroupCard(
                            recentlyOpened,
                            kind,
                            kinds[k].third,
                            all = false,
                            locked = lockedRecent,
                            pinnedLabel = stringResource(R.string.home_recently_opened)
                        ) {
                            if (lockedRecent) pending = recentlyOpened.name
                            else navigator.openCategory(GroupRef(kind, recentlyOpened.name))
                        }
                    }
                    if (gq.isBlank()) item {
                        GroupCard(GroupInfo("", all.size, ""), kind, kinds[k].third, true, false) { navigator.openCategory(GroupRef(kind, "")) }
                    }
                items(shown.orEmpty()) { g ->
                        val lk = vm.locked(g.name)
                        GroupCard(g, kind, kinds[k].third, false, lk, itemModifier = Modifier.animateItem()) {
                            if (lk) pending = g.name else navigator.openCategory(GroupRef(kind, g.name))
                        }
                    }
                }
            }
        }
        }
    }
    pending?.let { g -> PinUnlock(vm, { navigator.openCategory(GroupRef(kind, g)); pending = null }) { pending = null } }
}

@Composable
fun CategoryScreen(vm: AppVM, ref: GroupRef, onBack: () -> Unit = { vm.openGroup = null }) {
    BackHandler { onBack() }
    val source = vm.src()
    LaunchedEffect(source?.id, ref.kind) { vm.load(ref.kind) }
    val all = vm.visibleItems(ref.kind)
    var q by remember(ref) { mutableStateOf("") }
    var channelSort by rememberSaveable(ref.kind, ref.name) { mutableStateOf("name") }
    var favoritesOnly by rememberSaveable(ref.kind, ref.name) { mutableStateOf(false) }
    var debouncedQuery by remember(ref) { mutableStateOf("") }
    LaunchedEffect(q) {
        delay(200)
        debouncedQuery = q
    }
    val favoriteItems = vm.favoriteItems()
    val favoriteSnapshot = remember(favoriteItems) { favoriteItems.mapTo(hashSetOf()) { it.key } }
    val unlocked = vm.unlocked
    val pin = vm.pin
    val query = debouncedQuery.trim()
    val roomReady by produceState<Boolean?>(null, source?.id, source?.url, ref.kind) {
        value = source?.let { vm.hasCatalogSnapshot(it, ref.kind) }
    }
    val pagingEnabled = roomReady == true &&
        query.isBlank() &&
        !vm.hasCatalogCustomization() &&
        !favoritesOnly &&
        (pin.isEmpty() || unlocked) &&
        (ref.kind != "live" || channelSort == "name")
    val pagingFlow = remember(source?.id, source?.url, ref, pagingEnabled, channelSort, vm.itemSort) {
        if (pagingEnabled && source != null) {
            val sort = if (ref.kind == "live") "name" else vm.itemSort
            vm.catalogPaging(source, ref.kind, sort, ref.name)
        } else {
            emptyFlow()
        }
    }
    val pagedItems = pagingFlow.collectAsLazyPagingItems()
    val filtered by produceState(
        initialValue = CategoryItems(),
        all,
        ref,
        unlocked,
        pin,
        query,
        favoritesOnly,
        favoriteSnapshot,
        channelSort
    ) {
        value = withContext(Dispatchers.Default) {
            val results = ArrayList<Item>()
            var baseCount = 0
            val adultRestricted = pin.isNotEmpty() && !unlocked
            var scanned = 0
            for (item in all) {
                if ((scanned++ and 0x3ff) == 0) coroutineContext.ensureActive()
                val inCategory = (!adultRestricted || !ADULT.containsMatchIn(item.group)) &&
                    (ref.name.isEmpty() || groupName(item.group) == ref.name)
                if (!inCategory) continue
                baseCount++
                if (query.isNotEmpty() && !item.name.contains(query, ignoreCase = true)) continue
                if (favoritesOnly && item.key !in favoriteSnapshot) continue
                results.add(item)
            }
            if (ref.kind == "live") {
                val comparator = if (channelSort == "category") {
                    compareBy<Item> { it.group.lowercase() }.thenBy { it.name.lowercase() }
                } else {
                    compareBy<Item> { it.name.lowercase() }
                }
                results.sortWith(comparator)
            }
            CategoryItems(baseCount, results, ready = true)
        }
    }
    val title = if (ref.name.isEmpty()) when (ref.kind) { "live" -> "All channels"; "vod" -> "All movies"; else -> "All series" } else ref.name
    Column(Modifier.fillMaxSize().themeBackground().blockTouches().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.common_back)) }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.item_count, filtered.baseCount, filtered.baseCount), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(18.dp),
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) } },
            placeholder = { Text(stringResource(R.string.home_search_category)) },
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = Color.Transparent
            )
        )
        if (ref.kind == "live") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(selected = channelSort == "name", onClick = { channelSort = "name" }, label = { Text(stringResource(R.string.home_sort_name)) })
                FilterChip(selected = channelSort == "category", onClick = { channelSort = "category" }, label = { Text(stringResource(R.string.home_sort_category)) })
                FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text(stringResource(R.string.home_favorites_filter)) })
            }
        } else {
            SortPills(vm)
        }
        if (pagingEnabled) {
            when {
                pagedItems.loadState.refresh is LoadState.Loading && pagedItems.itemCount == 0 ->
                    PosterGridLoadingSkeleton(Modifier.weight(1f))
                pagedItems.itemCount == 0 && pagedItems.loadState.refresh is LoadState.NotLoading ->
                    EmptyState(
                        if (favoritesOnly) stringResource(R.string.home_no_favorites) else stringResource(R.string.home_no_results),
                        if (favoritesOnly) stringResource(R.string.home_favorites_hint) else stringResource(R.string.home_try_another_word),
                        illustration = if (favoritesOnly) R.drawable.empty_favorites else R.drawable.empty_results
                    )
                else -> PagingPosterGrid(vm, pagedItems, Modifier.weight(1f))
            }
        } else if (!filtered.ready) {
            PosterGridLoadingSkeleton(Modifier.weight(1f))
        } else if (filtered.items.isEmpty()) {
            val error = vm.catalogErrors[ref.kind].orEmpty()
            if (error.isNotBlank()) {
                EmptyState(
                    stringResource(R.string.error_connection),
                    error,
                    stringResource(R.string.common_retry),
                    onAction = { vm.load(ref.kind, force = true) }
                )
            } else {
                EmptyState(
                    if (favoritesOnly) stringResource(R.string.home_no_favorites) else stringResource(R.string.home_no_results),
                    if (favoritesOnly) stringResource(R.string.home_favorites_hint) else stringResource(R.string.home_try_another_word),
                    illustration = if (favoritesOnly) R.drawable.empty_favorites else R.drawable.empty_results
                )
            }
        } else {
            PosterGrid(vm, filtered.items, Modifier.weight(1f), preserveOrder = ref.kind == "live")
        }
    }
}

private data class CategoryItems(
    val baseCount: Int = 0,
    val items: List<Item> = emptyList(),
    val ready: Boolean = false
)

// ======================= FAVORITES / SEARCH =======================

@Composable
fun FavoritesTab(vm: AppVM) {
    val favorites = vm.favoriteItems()
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.home_favorites), fontSize = MaterialTheme.typography.headlineMedium.fontSize, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        if (favorites.isEmpty()) {
            EmptyState(
                stringResource(R.string.home_no_favorites),
                stringResource(R.string.home_favorites_hint),
                illustration = R.drawable.empty_favorites
            )
        } else {
            SortPills(vm)
            PosterGrid(vm, favorites, Modifier.weight(1f))
        }
    }
}

@Composable
fun SearchTab(vm: AppVM) {
    val navigator = LocalAppNavigator.current
    var q by remember { mutableStateOf("") }
    val source = vm.src()
    val roomSearchReady by produceState<Boolean?>(null, source?.id, source?.url) {
        value = source?.let { vm.hasCatalogSnapshots(it, listOf("live", "vod", "series")) }
    }
    LaunchedEffect(vm.activeSrc, roomSearchReady, vm.unlocked, vm.pin, vm.hasCatalogCustomization()) {
        // Room-backed FTS search is paged. Do not also hydrate all three full catalogs into
        // ViewModel memory unless a fallback/customized search path actually needs them.
        val needsInMemoryCatalog = roomSearchReady == false ||
            vm.hasCatalogCustomization() ||
            (vm.pin.isNotEmpty() && !vm.unlocked)
        if (needsInMemoryCatalog) {
            listOf("live", "vod", "series").forEach { vm.load(it) }
        }
    }
    val live = vm.visibleItems("live")
    val vod = vm.visibleItems("vod")
    val ser = vm.visibleItems("series")
    var tab by remember { mutableStateOf("all") }
    // Search keys are computed once per catalog, off the main thread.
    val index by produceState<List<Triple<String, Item, String>>>(emptyList(), live, vod, ser) {
        value = withContext(Dispatchers.Default) {
            val out = ArrayList<Triple<String, Item, String>>()
            for ((kind, list) in listOf("vod" to vod, "series" to ser, "live" to live))
                list.forEach { out.add(Triple(kind, it, searchKey(it.name))) }
            out
        }
    }
    // Wait 300 ms after the last keystroke before searching.
    var dq by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(300); dq = q }
    val found by produceState<Map<String, List<Item>>>(emptyMap(), dq, index, vm.unlocked) {
        val t = searchKey(dq)
        value = if (t.length < 2) emptyMap() else withContext(Dispatchers.Default) {
            index.filter { it.third.contains(t) && !vm.locked(it.second.group) }
                .groupBy({ it.first }, { it.second })
        }
    }
    val tabs = buildList {
        add(Triple("all", "All", found.values.sumOf { it.size }))
        add(Triple("vod", "Movies", found["vod"]?.size ?: 0))
        add(Triple("series", "Series", found["series"]?.size ?: 0))
        if ((found["live"]?.size ?: 0) > 0) add(Triple("live", "Live", found["live"]?.size ?: 0))
    }
    var limit by remember { mutableStateOf(300) }
    LaunchedEffect(dq, tab) { limit = 300 }
    val res = remember(found, tab, limit) {
        (if (tab == "all") (found["vod"].orEmpty() + found["series"].orEmpty() + found["live"].orEmpty()) else found[tab].orEmpty()).distinctBy { it.key }.take(limit)
    }
    val usePagingSearch = roomSearchReady == true &&
        dq.trim().length >= 2 &&
        !vm.hasCatalogCustomization() &&
        (vm.pin.isEmpty() || vm.unlocked)
    Column(Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
            shape = RoundedCornerShape(18.dp),
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) } },
            placeholder = { Text(stringResource(R.string.home_search_all)) },
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = Color.Transparent
            )
        )
        if (q.isBlank() && vm.recentSearches.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.home_recent), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                vm.recentSearches.forEach { r ->
                    AssistChip(onClick = { q = r }, label = { Text(r, fontSize = MaterialTheme.typography.bodySmall.fontSize) })
                }
                TextButton(onClick = { vm.clearRecentSearches() }) { Text(stringResource(R.string.common_clear), fontSize = MaterialTheme.typography.bodySmall.fontSize) }
            }
        }
        if (q.trim().length < 2) EmptyState(stringResource(R.string.home_search_everything), "Type at least 2 letters")
        else if (usePagingSearch && source != null) {
            PagingSearchResults(vm, source, dq, tab, { tab = it }, navigator, Modifier.weight(1f))
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                tabs.forEach { (k, label, n) ->
                    val sel = tab == k
                    Column(
                        Modifier.heightIn(min = 48.dp).clickable { tab = k }
                            .semantics { selected = sel; role = Role.Tab }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            "$label ($n)", fontWeight = FontWeight.Bold,
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                        )
                        Box(Modifier.padding(top = 4.dp).height(3.dp).fillMaxWidth().background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent))
                    }
                }
            }
            val total = if (tab == "all") found.values.sumOf { it.size } else found[tab]?.size ?: 0
            if (res.isEmpty()) EmptyState(
                stringResource(R.string.home_no_results),
                stringResource(R.string.home_try_another_word),
                illustration = R.drawable.empty_results
            )
            else {
                val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(Modifier.weight(1f).restoreChildFocus(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + nav), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(res, key = { it.key }) {
                        item -> SearchRow(vm, item, Modifier.animateItem()) {
                            vm.addRecentSearch(dq)
                            navigator.openItem(item, false)
                        }
                    }
                    if (total > res.size) item {
                        TextButton(onClick = { limit += 300 }, modifier = Modifier.fillMaxWidth()) {
                            val remaining = total - res.size
                            Text(stringResource(R.string.home_show_more, remaining))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PagingSearchResults(
    vm: AppVM,
    source: Source,
    query: String,
    selectedTab: String,
    onTabSelected: (String) -> Unit,
    navigator: AppNavigator,
    modifier: Modifier
) {
    // Keep each Pager flow stable across unrelated recompositions; otherwise every UI update
    // recreates the PagingSource and can restart all three searches.
    val liveFlow = remember(source, query) { vm.catalogSearchPaging(source, "live", query) }
    val vodFlow = remember(source, query) { vm.catalogSearchPaging(source, "vod", query) }
    val seriesFlow = remember(source, query) { vm.catalogSearchPaging(source, "series", query) }
    val live = liveFlow.collectAsLazyPagingItems()
    val vod = vodFlow.collectAsLazyPagingItems()
    val series = seriesFlow.collectAsLazyPagingItems()
    val tabs = buildList {
        add(Triple("all", "All", vod.itemCount + series.itemCount + live.itemCount))
        add(Triple("vod", "Movies", vod.itemCount))
        add(Triple("series", "Series", series.itemCount))
        if (live.itemCount > 0) add(Triple("live", "Live", live.itemCount))
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        tabs.forEach { (kind, label, count) ->
            val selected = selectedTab == kind
            Column(
                Modifier.heightIn(min = 48.dp).clickable { onTabSelected(kind) }
                    .semantics { this.selected = selected; role = Role.Tab }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    "$label ($count)",
                    fontWeight = FontWeight.Bold,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                )
                Box(
                    Modifier.padding(top = 4.dp).height(3.dp).fillMaxWidth()
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                )
            }
        }
    }
    val selectedItems = when (selectedTab) {
        "vod" -> vod
        "series" -> series
        "live" -> live
        else -> null
    }
    if (selectedItems != null) {
        if (selectedItems.itemCount == 0 && selectedItems.loadState.refresh is LoadState.Loading) {
            Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (selectedItems.itemCount == 0) {
            EmptyState(
                stringResource(R.string.home_no_results),
                stringResource(R.string.home_try_another_word),
                illustration = R.drawable.empty_results
            )
        } else {
            PagingSearchList(vm, selectedItems, modifier, navigator)
        }
    } else {
        val total = vod.itemCount + series.itemCount + live.itemCount
        if (total == 0 && listOf(vod, series, live).all { it.loadState.refresh is LoadState.Loading }) {
            Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (total == 0) {
            EmptyState(
                stringResource(R.string.home_no_results),
                stringResource(R.string.home_try_another_word),
                illustration = R.drawable.empty_results
            )
        } else {
            val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                modifier.fillMaxWidth().restoreChildFocus(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + nav),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(vod.itemCount, key = { index -> vod.peek(index)?.key ?: "vod-$index" }) { index ->
                    vod[index]?.let { item ->
                        SearchRow(vm, item, Modifier.animateItem()) { navigator.openItem(item, false) }
                    }
                }
                items(series.itemCount, key = { index -> series.peek(index)?.key ?: "series-$index" }) { index ->
                    series[index]?.let { item ->
                        SearchRow(vm, item, Modifier.animateItem()) { navigator.openItem(item, false) }
                    }
                }
                items(live.itemCount, key = { index -> live.peek(index)?.key ?: "live-$index" }) { index ->
                    live[index]?.let { item ->
                        SearchRow(vm, item, Modifier.animateItem()) { navigator.openItem(item, false) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PagingSearchList(
    vm: AppVM,
    items: androidx.paging.compose.LazyPagingItems<Item>,
    modifier: Modifier,
    navigator: AppNavigator
) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier.fillMaxWidth().restoreChildFocus(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + nav),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items.itemCount, key = { index -> items.peek(index)?.key ?: "search-$index" }) { index ->
            items[index]?.let { item ->
                SearchRow(vm, item, Modifier.animateItem()) { navigator.openItem(item, false) }
            }
        }
    }
}

@Composable
private fun SearchRow(vm: AppVM, it: Item, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val navigator = LocalAppNavigator.current
    val live = it.kind == "live"
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onOpen?.invoke() ?: navigator.openItem(it, false) }
            .semantics { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.width(if (live) 64.dp else 72.dp).aspectRatio(if (live) 1f else 2f / 3f)
                .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (it.logo.startsWith("http")) {
                AsyncImage(
                    model = it.logo, contentDescription = it.name, modifier = Modifier.fillMaxSize(),
                    contentScale = if (live) ContentScale.Fit else ContentScale.Crop
                )
            } else {
                Text(it.name.take(2).uppercase(), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(it.name, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = MaterialTheme.typography.bodyLarge.fontSize, fontWeight = FontWeight.SemiBold)
            Text(
                when (it.kind) { "vod" -> "Movie"; "series" -> "Series"; else -> "Live" },
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize, modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

// ======================= CINEMA / GLASS / NEON HOME LAYOUTS =======================

@Composable
private fun WideRail(vm: AppVM, items: List<Item>, kicker: String? = null) {
    val navigator = LocalAppNavigator.current
    val progressByKey = remember(vm.progress.toList()) { vm.progress.associateBy { it.item.key } }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Duplicate keys crash a LazyRow, and playlists do contain repeated entries.
        items(items.distinctBy { it.key }, key = { it.key }) { item ->
            WideCard(
                item = item,
                kicker = kicker ?: if (item.kind == "live") "LIVE" else null,
                progress = progressByKey[item.key]
                    ?.let { p -> if (p.dur > 0) p.pos.toFloat() / p.dur.toFloat() else -1f } ?: -1f,
                onClick = { navigator.openItem(item, true) }
            )
        }
    }
}

/** Wide 16:9 artwork, a hero banner and generous rails. */
@Composable
private fun HomeCinema(vm: AppVM, onSeeAll: () -> Unit, onAddSource: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val h = homeData(vm)
    val hero = h.movies.firstOrNull() ?: h.shows.firstOrNull() ?: h.channels.firstOrNull()
    LazyColumn(Modifier.fillMaxSize().restoreChildFocus(), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (vm.sources.isEmpty()) item {
            EmptyState(
                stringResource(R.string.home_welcome),
                stringResource(R.string.home_add_source_description),
                stringResource(R.string.home_add_source),
                onAddSource,
                illustration = R.drawable.empty_sources
            )
        }
        if (hero != null) item {
            Box(Modifier.padding(16.dp)) {
                HeroBanner(
                    item = hero,
                    kicker = if (hero.kind == "live") "Live on Lumora" else "Featured tonight",
                    subtitle = listOf(hero.group, hero.plot).filter { it.isNotBlank() }.joinToString("  ·  "),
                    onPlay = { navigator.openItem(hero, true) },
                    onDetails = { navigator.openItem(hero, false) }
                )
            }
        }
        if (h.cw.isNotEmpty()) {
            item { SectionHeader("Pick up where you left off", "All", onSeeAll) }
            item { WideRail(vm, h.cw.map { it.item }) }
        }
        if (h.movies.isNotEmpty()) {
            item { SectionHeader("Latest movies", "All", onSeeAll) }
            item { WideRail(vm, h.movies) }
        }
        if (h.shows.isNotEmpty()) {
            item { SectionHeader("Series to binge", "All", onSeeAll) }
            item { WideRail(vm, h.shows) }
        }
        if (h.channels.isNotEmpty()) {
            item { SectionHeader("Live channels", "All", onSeeAll) }
            item { WideRail(vm, h.channels) }
        }
    }
}

/** Bright, list-first layout with soft glass cards. */
@Composable
private fun HomeGlass(vm: AppVM, onSeeAll: () -> Unit, onAddSource: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val h = homeData(vm)
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
    LazyColumn(
        Modifier.fillMaxSize().restoreChildFocus(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(LocalThemeSpec.current?.corner ?: 24.dp)) {
                Text(greeting, fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.home_what_watching), fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                Text(
                    "${vm.visibleItems("live").size} channels · ${vm.visibleItems("vod").size} movies · ${vm.visibleItems("series").size} series",
                    fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
        if (vm.sources.isEmpty()) item {
            EmptyState(
                stringResource(R.string.home_no_sources),
                stringResource(R.string.home_add_source_first),
                stringResource(R.string.home_add_source),
                onAddSource,
                illustration = R.drawable.empty_sources
            )
        }
        if (h.cw.isNotEmpty()) {
            item { SectionHeader("Continue watching") }
            items(h.cw.take(6)) { p ->
                MediaRow(
                    item = p.item,
                    subtitle = if (p.dur > 0) "${((p.pos * 100) / p.dur).coerceIn(0L, 100L)}% watched" else "In progress",
                    progress = if (p.dur > 0) p.pos.toFloat() / p.dur.toFloat() else -1f,
                    onClick = { navigator.openItem(p.item, true) }
                )
            }
        }
        if (h.channels.isNotEmpty()) {
            item { SectionHeader("Live now", "All", onSeeAll) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(h.channels.take(14), key = { it.key }) { ch ->
                        Column(Modifier.width(92.dp).clip(RoundedCornerShape(16.dp)).clickable { navigator.openItem(ch, false) }) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (ch.logo.startsWith("http")) AsyncImage(
                                    model = ch.logo, contentDescription = ch.name, contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(6.dp)
                                )
                            }
                            Text(ch.name, fontSize = MaterialTheme.typography.labelSmall.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                }
            }
        }
        if (h.movies.isNotEmpty()) {
            item { SectionHeader("Fresh movies", "All", onSeeAll) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(h.movies, key = { it.key }) { m ->
                        PosterCard(m, Modifier.width(112.dp), fav = vm.isFav(m), onClick = { navigator.openItem(m, false) }, onLong = { vm.actionItem = m })
                    }
                }
            }
        }
        if (h.shows.isNotEmpty()) {
            item { SectionHeader("Series", "All", onSeeAll) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(h.shows, key = { it.key }) { m ->
                        PosterCard(m, Modifier.width(112.dp), fav = vm.isFav(m), onClick = { navigator.openItem(m, false) }, onLong = { vm.actionItem = m })
                    }
                }
            }
        }
    }
}

/** Dark dashboard with big numbers and a live mosaic. */
@Composable
private fun HomeNeon(
    vm: AppVM,
    onSeeAll: () -> Unit,
    onFavorites: () -> Unit,
    onAddSource: () -> Unit,
    onOpenCatalog: (String) -> Unit
) {
    val navigator = LocalAppNavigator.current
    val h = homeData(vm)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    LazyColumn(Modifier.fillMaxSize().restoreChildFocus(), contentPadding = PaddingValues(bottom = 30.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(stringResource(R.string.home_tonight_on_lumore), color = primary, fontSize = MaterialTheme.typography.labelSmall.fontSize, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(stringResource(R.string.home_your_library), fontSize = MaterialTheme.typography.headlineMedium.fontSize, fontWeight = FontWeight.Black)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stringResource(R.string.home_channels), vm.visibleItems("live").size.toString(), Icons.Default.LiveTv, primary, Modifier.weight(1f)) { onOpenCatalog("live") }
                StatTile(stringResource(R.string.home_movies), vm.visibleItems("vod").size.toString(), Icons.Default.Movie, secondary, Modifier.weight(1f)) { onOpenCatalog("vod") }
                StatTile(stringResource(R.string.home_series), vm.visibleItems("series").size.toString(), Icons.Default.Subscriptions, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f)) { onOpenCatalog("series") }
            }
        }
        if (vm.sources.isEmpty()) item {
            EmptyState(
                stringResource(R.string.home_welcome),
                stringResource(R.string.home_add_first_source),
                stringResource(R.string.home_add_source),
                onAddSource,
                illustration = R.drawable.empty_sources
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NeonAction("Downloads", Icons.Default.Download) { navigator.openDownloads() }
                NeonAction("Favorites", Icons.Default.Star) { onFavorites() }
            }
        }
        if (h.channels.isNotEmpty()) {
            item { SectionHeader("Always on", "All", onSeeAll) }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    h.channels.take(9).chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { ch ->
                                Box(
                                    Modifier.weight(1f).aspectRatio(1.25f).clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, primary.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                        .clickable { navigator.openItem(ch, false) }
                                ) {
                                    if (ch.logo.startsWith("http")) AsyncImage(
                                        model = ch.logo, contentDescription = ch.name, contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(8.dp)
                                    ) else Text(ch.name.take(2), Modifier.align(Alignment.Center), fontWeight = FontWeight.Bold)
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (h.movies.isNotEmpty()) {
            item { SectionHeader("Blockbusters", "All", onSeeAll) }
            item { WideRail(vm, h.movies) }
        }
        if (h.shows.isNotEmpty()) {
            item { SectionHeader("Series", "All", onSeeAll) }
            item { WideRail(vm, h.shows) }
        }
    }
}

@Composable
private fun NeonAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = MaterialTheme.typography.bodySmall.fontSize, fontWeight = FontWeight.SemiBold)
    }
}
