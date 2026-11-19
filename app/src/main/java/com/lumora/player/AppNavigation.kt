@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.lumora.player

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavDestination
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class CatalogRoute(val kind: String = "vod")

@Serializable
data object FavoritesRoute

@Serializable
data object SearchRoute

@Serializable
data class CategoryRoute(val kind: String, val name: String)

@Serializable
data class DetailRoute(val itemKey: String, val offline: Boolean = false)

@Serializable
data object PlayerRoute

@Serializable
data class SettingsRoute(val section: String? = null)

enum class SettingsSection {
    APPEARANCE,
    PLAYBACK,
    LIBRARY_SOURCES,
    SECURITY,
    DOWNLOADS,
    DATA_BACKUP,
    ABOUT
}

@Serializable
data object DownloadsRoute

@Serializable
data object PlaylistEditorRoute

@Serializable
data class SourceEditorRoute(val sourceId: String)

data class AppNavigator(
    val selectTab: (Int) -> Unit,
    val openCatalog: (String) -> Unit,
    val openItem: (Item, Boolean) -> Unit,
    val openOffline: (Download) -> Unit,
    val openCategory: (GroupRef) -> Unit,
    val openSettings: (String?) -> Unit,
    val openDownloads: () -> Unit,
    val openPlaylistEditor: () -> Unit
)

val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> {
    error("AppNavigator must be provided by Root")
}

@Composable
fun TopBar(
    vm: AppVM,
    onRemote: () -> Unit,
    onCast: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .background(if (LocalThemeSpec.current?.painted == true) Color.Transparent else MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BrandMark(size = 34.dp)
        Spacer(Modifier.weight(1f))
        val tv = TvLink.activeTv()
        if (tv != null) IconButton(onClick = onRemote, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.SettingsRemote, stringResource(R.string.tv_remote))
        }
        IconButton(onClick = onDownloads, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Download, stringResource(R.string.settings_downloads))
        }
        IconButton(onClick = onCast, modifier = Modifier.size(48.dp)) {
            Box {
                Icon(
                    Icons.Default.Cast, "Cast",
                    tint = when {
                        !vm.castOn -> MaterialTheme.colorScheme.onSurfaceVariant
                        tv != null -> primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                if (tv != null) Box(
                    Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape)
                        .background(if (tv.online) Color(0xFF4ADE80) else Color(0xFFFBBF24))
                )
            }
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Settings, stringResource(R.string.settings_title))
        }
    }
}

@Composable
fun TopTabs(selected: Int, items: List<Triple<String, ImageVector, Int>>, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (label, icon, index) ->
            val on = selected == index
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(LocalThemeSpec.current?.corner?.times(0.7f) ?: 12.dp))
                    .background(
                        if (on) Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, accent2()))
                        else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .clickable { onSelect(index) }
                    .semantics { this.selected = on; role = Role.Tab }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    icon, null,
                    tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    label,
                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun Root(vm: AppVM) {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var catalogKind by rememberSaveable { mutableStateOf("vod") }
    var castSheet by remember { mutableStateOf(false) }
    var remoteSheet by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? MainActivity

    val isHome = destination.isRoute<HomeRoute>()
    val isCatalog = destination.isRoute<CatalogRoute>()
    val isFavorites = destination.isRoute<FavoritesRoute>()
    val isSearch = destination.isRoute<SearchRoute>()
    val isBaseScreen = isHome || isCatalog || isFavorites || isSearch
    val fullscreenPlayer = destination.isRoute<PlayerRoute>() || (vm.full && vm.playing != null)
    val layout = LocalThemeSpec.current?.layout ?: UiLayout.CLASSIC
    val adaptiveWindow = androidx.compose.material3.adaptive.currentWindowAdaptiveInfo()
    val isTelevision = remember(context) {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    val useNavigationRail = isTelevision ||
        adaptiveWindow.windowSizeClass.isWidthAtLeastBreakpoint(
            androidx.window.core.layout.WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND
        )

    val baseTabOptions: androidx.navigation.NavOptionsBuilder.() -> Unit = {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun selectBaseTab(index: Int) {
        selectedTab = index
        when (index) {
            1 -> navController.navigate(CatalogRoute(catalogKind), baseTabOptions)
            2 -> navController.navigate(FavoritesRoute, baseTabOptions)
            3 -> navController.navigate(SearchRoute, baseTabOptions)
            else -> navController.navigate(HomeRoute, baseTabOptions)
        }
    }

    fun openRoute(route: Any) {
        // Keep the concrete route type at the Navigation call site: navigating a value
        // widened to Any asks Navigation for an Any serializer and fails at runtime.
        when (route) {
            is CatalogRoute -> navController.navigate(route) { launchSingleTop = true }
            is CategoryRoute -> navController.navigate(route) { launchSingleTop = true }
            is DetailRoute -> navController.navigate(route) { launchSingleTop = true }
            is SettingsRoute -> navController.navigate(route) { launchSingleTop = true }
            is SourceEditorRoute -> navController.navigate(route) { launchSingleTop = true }
            HomeRoute -> navController.navigate(HomeRoute) { launchSingleTop = true }
            FavoritesRoute -> navController.navigate(FavoritesRoute) { launchSingleTop = true }
            SearchRoute -> navController.navigate(SearchRoute) { launchSingleTop = true }
            PlayerRoute -> {
                vm.full = true
                if (activity?.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                // A playing detail screen presents fullscreen in place. Only use the legacy
                // standalone route when there is no detail destination to keep stable.
                if (!destination.isRoute<DetailRoute>() && !destination.isRoute<PlayerRoute>()) {
                    navController.navigate(PlayerRoute) { launchSingleTop = true }
                }
            }
            DownloadsRoute -> navController.navigate(DownloadsRoute) { launchSingleTop = true }
            PlaylistEditorRoute -> navController.navigate(PlaylistEditorRoute) { launchSingleTop = true }
            else -> error("Unsupported navigation route: ${route.javaClass.name}")
        }
    }

    val navigator = AppNavigator(
        selectTab = ::selectBaseTab,
        openCatalog = { kind ->
            catalogKind = kind
            selectBaseTab(1)
        },
        openItem = { item, auto ->
            vm.open(item, auto)
            vm.detail?.let { openRoute(DetailRoute(it.key)) }
        },
        openOffline = { download ->
            val fileExists = java.io.File(download.path).isFile
            vm.playOffline(download)
            val expectedUrl = android.net.Uri.fromFile(java.io.File(download.path)).toString()
            if (fileExists && vm.detail?.key == download.item.key && vm.playing?.url == expectedUrl) {
                openRoute(DetailRoute(download.item.key, offline = true))
            }
        },
        openCategory = { ref ->
            vm.openCategory(ref)
            openRoute(CategoryRoute(ref.kind, ref.name))
        },
        openSettings = { section -> openRoute(SettingsRoute(section)) },
        openDownloads = {
            if (destination.isRoute<SettingsRoute>()) navController.popBackStack()
            openRoute(DownloadsRoute)
        },
        openPlaylistEditor = { openRoute(PlaylistEditorRoute) }
    )

    LaunchedEffect(entry) {
        when {
            isHome -> selectedTab = 0
            isCatalog -> {
                selectedTab = 1
                entry?.toRoute<CatalogRoute>()?.kind?.let { catalogKind = it }
            }
            isFavorites -> selectedTab = 2
            isSearch -> selectedTab = 3
        }
    }

    LaunchedEffect(vm.detail?.key, vm.minimized, entry) {
        val onDetail = destination.isRoute<DetailRoute>()
        val onPlayer = destination.isRoute<PlayerRoute>()
        if ((vm.detail == null || vm.minimized) && (onDetail || onPlayer)) {
            navController.popBackStack()
        }
    }

    LaunchedEffect(vm.message) {
        if (vm.message.isNotEmpty()) {
            val message = vm.message
            vm.message = ""
            snack.showSnackbar(message)
        }
    }
    @Suppress("UNUSED_VARIABLE") val version = TvLink.version.intValue

    LaunchedEffect(vm.playing, vm.isPlaying) {
        activity?.refreshPip()
        if (vm.playing != null) activity?.askNotificationPermissionOnce()
    }
    val pipRequest = vm.playing
    if (vm.pip && pipRequest != null) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PlayerPane(vm, pipRequest, full = true, pip = true, onToggleFull = {}, onBack = {}, modifier = Modifier.fillMaxSize())
        }
        return
    }

    BackHandler(enabled = isBaseScreen && selectedTab != 0) { selectBaseTab(0) }
    val navItems = listOf(
        Triple(stringResource(R.string.nav_home), Icons.Default.Home, 0),
        Triple(stringResource(R.string.nav_catalog), Icons.Default.VideoLibrary, 1),
        Triple(stringResource(R.string.nav_favorites), Icons.Default.Star, 2),
        Triple(stringResource(R.string.nav_search), Icons.Default.Search, 3)
    )
    val themed = LocalThemeSpec.current?.painted == true

    CompositionLocalProvider(
        LocalIsTelevision provides isTelevision,
        LocalAppNavigator provides navigator
    ) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                modifier = if (fullscreenPlayer) {
                    Modifier.fillMaxSize().background(Color.Black)
                } else {
                    Modifier.themeBackground()
                },
                containerColor = when {
                    fullscreenPlayer -> Color.Black
                    themed -> Color.Transparent
                    else -> MaterialTheme.colorScheme.background
                },
                contentWindowInsets = if (fullscreenPlayer) {
                    WindowInsets(0, 0, 0, 0)
                } else {
                    ScaffoldDefaults.contentWindowInsets
                },
                topBar = {
                    if (isBaseScreen) Column {
                        TopBar(
                            vm,
                            onRemote = { remoteSheet = true },
                            onCast = { castSheet = true },
                            onDownloads = navigator.openDownloads,
                            onSettings = { navigator.openSettings(null) }
                        )
                        if (!useNavigationRail && (layout == UiLayout.CINEMA || layout == UiLayout.NEON)) {
                            TopTabs(selectedTab, navItems, navigator.selectTab)
                        }
                    }
                },
                bottomBar = {
                    if (isBaseScreen && !useNavigationRail && (layout == UiLayout.CLASSIC || layout == UiLayout.GLASS)) {
                        NavigationBar(
                            containerColor = if (themed) MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            else MaterialTheme.colorScheme.surface
                        ) {
                            navItems.forEach { (label, icon, index) ->
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { navigator.selectTab(index) },
                                    icon = { Icon(icon, null) },
                                    label = { Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize) },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                    )
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Row(Modifier.padding(padding).fillMaxSize()) {
                    if (isBaseScreen && useNavigationRail) {
                        NavigationRail(
                            modifier = Modifier.focusGroup().restoreChildFocus(),
                            containerColor = if (themed) MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            else MaterialTheme.colorScheme.surface
                        ) {
                            navItems.forEach { (label, icon, index) ->
                                NavigationRailItem(
                                    selected = selectedTab == index,
                                    onClick = { navigator.selectTab(index) },
                                    icon = { Icon(icon, label) },
                                    label = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                    }
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        composable<HomeRoute> {
                            HomeTab(
                                vm,
                                onSeeAll = { navigator.selectTab(1) },
                                onFavorites = { navigator.selectTab(2) },
                                onAddSource = { navigator.openSettings(null) },
                                onOpenCatalog = navigator.openCatalog
                            )
                        }
                        composable<CatalogRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<CatalogRoute>()
                            CatalogTab(vm, route.kind, onSelectKind = navigator.openCatalog)
                        }
                        composable<FavoritesRoute> { FavoritesTab(vm) }
                        composable<SearchRoute> { SearchTab(vm) }
                        composable<CategoryRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<CategoryRoute>()
                            val ref = GroupRef(route.kind, route.name)
                            LaunchedEffect(ref) {
                                if (vm.openGroup != ref) vm.openCategory(ref)
                            }
                            if (vm.locked(ref.name)) {
                                PinUnlock(
                                    vm,
                                    onOk = {},
                                    close = {
                                        vm.openGroup = null
                                        navController.popBackStack()
                                    }
                                )
                            } else {
                                CategoryScreen(
                                    vm,
                                    ref,
                                    onBack = {
                                        vm.openGroup = null
                                        navController.popBackStack()
                                    }
                                )
                            }
                        }
                        composable<DetailRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<DetailRoute>()
                            val currentDetail = vm.detail
                            // Zapping changes the current VM item, not the navigation destination.
                            // Keep the detail destination stable so the player surface is never
                            // disposed and recreated for every channel.
                            val item = currentDetail?.takeIf {
                                it.key == route.itemKey || it.key == vm.playing?.item?.key
                            }
                            if (item != null) {
                                DetailScreen(
                                    vm,
                                    item,
                                    onOpenPlayer = {
                                        // Fullscreen is a presentation state of the detail
                                        // destination. Do not push a second navigation
                                        // destination, which would dispose the current
                                        // PlayerView and reattach the ExoPlayer surface.
                                        vm.full = true
                                        if (activity?.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                                            activity?.requestedOrientation =
                                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                    }
                                )
                            } else {
                                LaunchedEffect(route.itemKey) {
                                    if (route.offline) {
                                        val download = vm.downloads.firstOrNull { it.item.key == route.itemKey }
                                        if (download != null && java.io.File(download.path).isFile) {
                                            vm.playOffline(download)
                                        } else {
                                            navController.popBackStack()
                                        }
                                        return@LaunchedEffect
                                    }
                                    val resolved = sequenceOf(
                                        vm.visibleItems("live"),
                                        vm.visibleItems("vod"),
                                        vm.visibleItems("series"),
                                        vm.favoriteItems(),
                                        vm.downloads.map { it.item },
                                        vm.progress.map { it.item }
                                    ).flatten().firstOrNull { it.key == route.itemKey }
                                    if (resolved != null) vm.open(resolved)
                                    else {
                                        val kind = route.itemKey.split('|').getOrNull(1)
                                            ?.takeIf { it == "live" || it == "vod" || it == "series" }
                                        if (kind != null) {
                                            vm.load(kind)
                                            while (vm.isLoading(kind)) kotlinx.coroutines.delay(250)
                                        }
                                        val loaded = sequenceOf(
                                            vm.visibleItems("live"),
                                            vm.visibleItems("vod"),
                                            vm.visibleItems("series")
                                        ).flatten().firstOrNull { it.key == route.itemKey }
                                        if (loaded != null) vm.open(loaded) else navController.popBackStack()
                                    }
                                }
                            }
                        }
                        composable<PlayerRoute> {
                            val request = vm.playing
                            val activity = LocalContext.current as? Activity

                            fun exitPlayer() {
                                vm.full = false
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                navController.popBackStack()
                            }

                            LaunchedEffect(Unit) {
                                vm.full = true
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            }
                            DisposableEffect(Unit) {
                                val window = activity?.window
                                val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
                                if (window != null) {
                                    WindowCompat.setDecorFitsSystemWindows(window, false)
                                }
                                controller?.systemBarsBehavior =
                                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                controller?.hide(WindowInsetsCompat.Type.systemBars())
                                if (window != null && android.os.Build.VERSION.SDK_INT >= 28) {
                                    window.attributes = window.attributes.apply {
                                        layoutInDisplayCutoutMode =
                                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                                    }
                                }
                                onDispose {
                                    controller?.show(WindowInsetsCompat.Type.systemBars())
                                    if (!vm.full) {
                                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    }
                                }
                            }
                            BackHandler(enabled = request != null) { exitPlayer() }

                            if (request == null) {
                                LaunchedEffect(Unit) { navController.popBackStack() }
                            } else {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Color.Black)
                                ) {
                                    PlayerPane(
                                        vm = vm,
                                        req = request,
                                        full = true,
                                        pip = false,
                                        onToggleFull = ::exitPlayer,
                                        onBack = ::exitPlayer,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                        composable<SettingsRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<SettingsRoute>()
                            SettingsScreen(
                                vm,
                                section = route.section,
                                onEdit = { source -> openRoute(SourceEditorRoute(source.id)) },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable<DownloadsRoute> {
                            DownloadsScreen(vm, onBack = { navController.popBackStack() })
                        }
                        composable<PlaylistEditorRoute> {
                            PlaylistEditorScreen(vm) {
                                vm.showPlaylistEditor = false
                                navController.popBackStack()
                            }
                        }
                        composable<SourceEditorRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<SourceEditorRoute>()
                            val source = vm.sources.firstOrNull { it.id == route.sourceId }
                                ?: Source(route.sourceId, "", "xtream", "")
                            Box(Modifier.fillMaxSize().themeBackground()) {
                                SourceForm(vm, source) { navController.popBackStack() }
                            }
                        }
                    }
                }
            }

            vm.actionItem?.let { ItemActions(vm, it) }
            if (castSheet) CastSheet(vm) { castSheet = false }
            if (remoteSheet) RemoteSheet { remoteSheet = false }
            val bottomPad = if (layout == UiLayout.CINEMA || layout == UiLayout.NEON) 14.dp else 80.dp
            if (vm.minimized && vm.playing != null) {
                MiniPlayer(
                    vm,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(start = 8.dp, end = 8.dp, bottom = bottomPad),
                    onExpand = {
                        vm.expand()
                        vm.detail?.let {
                            openRoute(
                                DetailRoute(
                                    it.key,
                                    offline = vm.playing?.url?.startsWith("file:") == true
                                )
                            )
                        }
                    }
                )
            }
            SnackbarHost(
                snack,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottomPad)
            )
        }
    }
}

private inline fun <reified T : Any> NavDestination?.isRoute(): Boolean =
    this?.hasRoute<T>() == true
