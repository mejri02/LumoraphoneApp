@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.lumora.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.border
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import timber.log.Timber

class MainActivity : ComponentActivity() {
    private val vm: AppVM by viewModels()

    /** Pause / close buttons inside the picture-in-picture window. */
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.getStringExtra("cmd")) {
                "toggle" -> vm.togglePlay()
                "close" -> vm.closeDetail()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Timber.e(e, "Uncaught exception on thread %s", t.name)
            try {
                java.io.File(filesDir, "crash.log").writeText(
                    java.util.Date().toString() + " [" + t.name + "]\n" + e.stackTraceToString()
                )
            } catch (_: Throwable) {
            }
            prevHandler?.uncaughtException(t, e)
        }
        Store.init(applicationContext)
        CatalogCache.init(applicationContext)
        TvLink.init()
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(PIP_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val accent = Color(vm.accentInt())
            val spec = themeAt(vm.themeIdx, accent)
            var splash by rememberSaveable { mutableStateOf(true) }
            // Status/navigation bar icons must follow the theme brightness, not the system setting.
            // During the dark splash every icon stays light.
            val view = LocalView.current
            SideEffect {
                val c = WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = if (splash) false else spec.isLight
                c.isAppearanceLightNavigationBars = if (splash) false else spec.isLight
            }
            CompositionLocalProvider(
                LocalThemeSpec provides spec,
                LocalWallpaperDimming provides vm.backgroundDimming / 100f
            ) {
                MaterialTheme(colorScheme = spec.scheme, shapes = spec.shapes, typography = LumoraTypography) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize()) {
                            Root(vm)
                            androidx.compose.animation.AnimatedVisibility(
                                visible = splash,
                                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(380))
                            ) {
                                SplashScreen { splash = false }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pipReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        TvLink.resume()
    }

    /** Android 13+ hides the "playing" notification unless allowed; ask once, the first time a video starts. */
    fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33 || Store.getBool("askedNotif", false)) return
        Store.putBool("askedNotif", true)
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4021)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters picture-in-picture on its own (see pipParams); older versions are handled here.
        if (vm.playing != null && Build.VERSION.SDK_INT in 26..30) enterPip()
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT < 26) return
        val p = pipParams() ?: return
        try {
            enterPictureInPictureMode(p)
        } catch (_: Exception) {
        }
    }

    fun refreshPip() {
        if (Build.VERSION.SDK_INT < 26) return
        val p = pipParams() ?: return
        try {
            setPictureInPictureParams(p)
        } catch (_: Exception) {
        }
    }

    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        val playing = vm.isPlaying
        val pauseIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val actions = listOf(
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, pauseIcon),
                if (playing) "Pause" else "Play", "Play or pause",
                PendingIntent.getBroadcast(
                    this, 1, Intent(PIP_ACTION).setPackage(packageName).putExtra("cmd", "toggle"),
                    PendingIntent.FLAG_IMMUTABLE
                )
            ),
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Close", "Close",
                PendingIntent.getBroadcast(
                    this, 2, Intent(PIP_ACTION).setPackage(packageName).putExtra("cmd", "close"),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
        )
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(actions)
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(vm.playing != null)
        return b.build()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.pip = isInPictureInPictureMode
    }

    companion object {
        const val PIP_ACTION = "com.lumora.player.PIP_CONTROL"
    }
}

@Composable
fun TopBar(vm: AppVM, onRemote: () -> Unit, onCast: () -> Unit, onDownloads: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().background(if (LocalThemeSpec.current?.painted == true) Color.Transparent else MaterialTheme.colorScheme.background).statusBarsPadding()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BrandMark(size = 34.dp)
        Spacer(Modifier.weight(1f))
        val tv = TvLink.activeTv()
        if (tv != null) IconButton(onClick = onRemote, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.SettingsRemote, stringResource(R.string.tv_remote)) }
        IconButton(onClick = onDownloads, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Download, stringResource(R.string.settings_downloads)) }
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
        IconButton(onClick = { vm.showSettings = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Settings, stringResource(R.string.settings_title)) }
    }
}

/** Horizontal tab strip used by the layouts that do not show a bottom navigation bar. */
@Composable
fun TopTabs(selected: Int, items: List<Triple<String, ImageVector, Int>>, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (label, icon, i) ->
            val on = selected == i
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(LocalThemeSpec.current?.corner?.times(0.7f) ?: 12.dp))
                    .background(
                        if (on) Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, accent2()))
                        else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .clickable { onSelect(i) }
                    .semantics { this.selected = on; role = Role.Tab }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    label, fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun Root(vm: AppVM) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var catalogKind by rememberSaveable { mutableStateOf("vod") }
    var castSheet by remember { mutableStateOf(false) }
    var remoteSheet by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<Source?>(null) }
    BackHandler(enabled = tab != 0) { tab = 0 }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        if (vm.message.isNotEmpty()) {
            val m = vm.message
            vm.message = ""
            snack.showSnackbar(m)
        }
    }
    @Suppress("UNUSED_VARIABLE") val ver = TvLink.version.intValue

    val layout = LocalThemeSpec.current?.layout ?: UiLayout.CLASSIC
    val adaptiveWindow = androidx.compose.material3.adaptive.currentWindowAdaptiveInfo()
    val context = LocalContext.current
    val isTelevision = remember(context) {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
    val useNavigationRail = isTelevision ||
        adaptiveWindow.windowSizeClass.isWidthAtLeastBreakpoint(
            androidx.window.core.layout.WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND
        )
    val navItems = listOf(
        Triple(stringResource(R.string.nav_home), Icons.Default.Home, 0),
        Triple(stringResource(R.string.nav_catalog), Icons.Default.VideoLibrary, 1),
        Triple(stringResource(R.string.nav_favorites), Icons.Default.Star, 2),
        Triple(stringResource(R.string.nav_search), Icons.Default.Search, 3)
    )
    val act = LocalContext.current as? MainActivity
    LaunchedEffect(vm.playing, vm.isPlaying) {
        act?.refreshPip()
        if (vm.playing != null) act?.askNotificationPermissionOnce()
    }
    val pipReq = vm.playing
    if (vm.pip && pipReq != null) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PlayerPane(vm, pipReq, full = true, pip = true, onToggleFull = {}, onBack = {}, modifier = Modifier.fillMaxSize())
        }
        return
    }

    CompositionLocalProvider(LocalIsTelevision provides isTelevision) {
    Box(Modifier.fillMaxSize()) {
        val themed = LocalThemeSpec.current?.painted == true
        Scaffold(
            modifier = Modifier.themeBackground(),
            containerColor = if (themed) Color.Transparent else MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    TopBar(vm, onRemote = { remoteSheet = true }, onCast = { castSheet = true }, onDownloads = { vm.showDownloads = true })
                    if (!useNavigationRail && (layout == UiLayout.CINEMA || layout == UiLayout.NEON)) {
                        TopTabs(tab, navItems) { tab = it }
                    }
                }
            },
            bottomBar = {
                if (!useNavigationRail && (layout == UiLayout.CLASSIC || layout == UiLayout.GLASS)) {
                    NavigationBar(containerColor = if (themed) MaterialTheme.colorScheme.surface.copy(alpha = 0.92f) else MaterialTheme.colorScheme.surface) {
                        navItems.forEach { (label, icon, i) ->
                            NavigationBarItem(
                                tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Row(Modifier.padding(pad).fillMaxSize()) {
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.focusGroup().restoreChildFocus(),
                        containerColor = if (themed) MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        else MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEach { (label, icon, index) ->
                            NavigationRailItem(
                                selected = tab == index,
                                onClick = { tab = index },
                                icon = { Icon(icon, label) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                }
                androidx.compose.animation.Crossfade(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    label = "main-tab-transition"
                ) { selectedTab ->
                    Box(Modifier.fillMaxSize()) {
                        when (selectedTab) {
                            0 -> HomeTab(
                                vm,
                                onSeeAll = { tab = 1 },
                                onFavorites = { tab = 2 },
                                onAddSource = { vm.showSettings = true },
                                onOpenCatalog = { kind -> catalogKind = kind; tab = 1 }
                            )
                            1 -> CatalogTab(vm, catalogKind)
                            2 -> FavoritesTab(vm)
                            3 -> SearchTab(vm)
                        }
                    }
                }
            }
        }

        vm.openGroup?.let { CategoryScreen(vm, it) }
        if (!vm.minimized) vm.detail?.let { DetailScreen(vm, it) }
        if (vm.showSettings) SettingsScreen(vm, onEdit = { form = it })
        if (vm.showPlaylistEditor && vm.playlistEditorOn) PlaylistEditorScreen(vm) { vm.showPlaylistEditor = false }
        if (form != null) SourceForm(vm, form!!) { form = null }
        if (castSheet) CastSheet(vm) { castSheet = false }
        if (remoteSheet) RemoteSheet { remoteSheet = false }
        vm.actionItem?.let { ItemActions(vm, it) }
        if (vm.showDownloads) DownloadsScreen(vm)
        val bottomPad = if (layout == UiLayout.CINEMA || layout == UiLayout.NEON) 14.dp else 80.dp
        if (vm.minimized && vm.playing != null) MiniPlayer(vm, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = bottomPad))
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottomPad))
    }
    }
}

@Composable
fun ItemActions(vm: AppVM, item: Item) {
    val close = { vm.actionItem = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionLine("Open details") { close(); vm.open(item) }
                if (item.kind != "series") ActionLine("Play now") { close(); vm.open(item, auto = true) }
                if (item.kind == "vod") ActionLine("Download for offline") { close(); vm.download(item) }
                ActionLine(if (vm.isFav(item)) "Remove from favorites" else "Add to favorites") {
                    vm.toggleFav(item)
                    close()
                }
                if (vm.progress.any { p -> p.item.key == item.key }) ActionLine("Remove from continue watching") {
                    vm.removeProgress(item)
                    close()
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_close)) } }
    )
}

@Composable
fun SettingsScreen(vm: AppVM, onEdit: (Source) -> Unit) {
    val context = LocalContext.current
    var pinDialog by remember { mutableStateOf(false) }
    var exportAsk by remember { mutableStateOf(false) }
    var sourcesOpen by rememberSaveable { mutableStateOf(false) }
    var themesOpen by rememberSaveable { mutableStateOf(false) }
    var listsOpen by rememberSaveable { mutableStateOf(false) }
    var browseOpen by rememberSaveable { mutableStateOf(false) }
    var playOpen by rememberSaveable { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ConfirmReq?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.backupTo(uri)
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.restoreFrom(uri)
    }
    BackHandler { vm.showSettings = false }
    Column(Modifier.fillMaxSize().themeBackground().blockTouches().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showSettings = false }) { Icon(Icons.Default.ArrowBack, stringResource(R.string.common_back)) }
            Text(stringResource(R.string.settings_title), fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold)
        }
        LazyColumn(
            Modifier.fillMaxSize().restoreChildFocus(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SettingHeader(stringResource(R.string.settings_library_sources)) }
            item {
                val active = vm.sources.firstOrNull { it.id == vm.activeSrc }
                CollapseHeader(stringResource(R.string.settings_sources), active?.let { it.name.ifBlank { it.url } } ?: "No source", sourcesOpen) { sourcesOpen = !sourcesOpen }
            }
            if (sourcesOpen) items(vm.sources.toList()) { s ->
                val on = s.id == vm.activeSrc
                LaunchedEffect(s.id, s.url, s.user, s.pass, s.type) {
                    if (on) vm.refreshAccountInfo(s)
                }
                // Must be the exact key the view-model stores account info under (it also hashes mac and
                // proxy, so rebuilding it here by hand never matched and the expiry was never shown).
                val expiryKey = remember(s) { vm.cacheKey(s) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else Color.Transparent)
                        .clickable { vm.selectSource(s.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name.ifBlank { s.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (on) stringResource(R.string.source_tv_active, s.type.uppercase()) else s.type.uppercase(),
                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                        if (on && s.type == "xtream") {
                            Text(
                                vm.accountExpiry[expiryKey] ?: "Subscription info not loaded",
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                color = if ((vm.accountExpiry[expiryKey] ?: "").startsWith("Expired")) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            vm.accountStatus[expiryKey]?.let { status ->
                                Text(stringResource(R.string.account_type_status, status), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            vm.accountConn[expiryKey]?.takeIf { it.isNotBlank() }?.let { line ->
                                Text(line, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (TvLink.paired() && !s.url.startsWith("file:")) IconButton(onClick = { vm.sendSourceToTv(s) }) { Icon(Icons.Default.Cast, stringResource(R.string.common_send_to_tv)) }
                    IconButton(onClick = { onEdit(s) }) { Icon(Icons.Default.Edit, stringResource(R.string.common_edit)) }
                }
            }
            if (sourcesOpen) item {
                Button(
                    onClick = { onEdit(Source("s" + System.currentTimeMillis().toString(36), "", "xtream", "")) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.settings_add_source)) }
            }
            item {
                CollapseHeader(
                    stringResource(R.string.settings_lists),
                    if (vm.refreshHours == 0) stringResource(R.string.settings_manual_refresh)
                    else stringResource(R.string.settings_refresh_every, vm.refreshHours),
                    listsOpen
                ) { listsOpen = !listsOpen }
            }
            if (listsOpen) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_refresh_automatically), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            listOf(
                                0 to context.getString(R.string.common_manual),
                                3 to context.getString(R.string.common_hours, 3),
                                6 to context.getString(R.string.common_hours, 6),
                                12 to context.getString(R.string.common_hours, 12),
                                24 to context.getString(R.string.common_hours, 24)
                            )
                        ) { (h, label) ->
                            FilterChip(vm.refreshHours == h, { vm.changeRefresh(h) }, { Text(label) })
                        }
                    }
                }
            }
            if (listsOpen) item { ActionRow(stringResource(R.string.settings_update_lists), "Download channels, movies and series again") { vm.refreshAll() } }
            if (listsOpen) item {
                ActionRow(stringResource(R.string.settings_clear_lists), "Frees space. Lists are downloaded again when needed") {
                    pending = ConfirmReq(context.getString(R.string.settings_clear_lists_confirm), "Channels, movies and series are downloaded again when you open them.", "Clear") { vm.clearCache() }
                }
            }
            item {
                CollapseHeader(stringResource(R.string.settings_browsing), if (vm.sort == "az") "Categories A-Z" else "Categories by most items", browseOpen) { browseOpen = !browseOpen }
            }
            if (browseOpen) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_sort_categories), Modifier.weight(1f))
                    FilterChip(vm.sort == "count", { vm.changeSort("count") }, { Text(stringResource(R.string.settings_sort_most_items)) })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(vm.sort == "az", { vm.changeSort("az") }, { Text(stringResource(R.string.settings_sort_az)) })
                }
            }
            if (browseOpen) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_poster_size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            listOf(
                                0 to context.getString(R.string.settings_compact),
                                1 to context.getString(R.string.settings_normal),
                                2 to context.getString(R.string.settings_large)
                            )
                        ) { (size, label) ->
                            FilterChip(vm.gridSize == size, { vm.changeGridSize(size) }, { Text(label) })
                        }
                    }
                }
            }
            item {
                CollapseHeader(
                    stringResource(R.string.settings_playback),
                    stringResource(if (vm.resumeOn) R.string.settings_resume_on else R.string.settings_resume_off) +
                        " · " + stringResource(if (vm.castOn) R.string.settings_tv_cast_on else R.string.settings_tv_cast_off),
                    playOpen
                ) { playOpen = !playOpen }
            }
            if (playOpen) item { SwitchRow(stringResource(R.string.settings_resume_playback), vm.resumeOn) { v -> vm.setResume(v) } }
            if (playOpen) item { SwitchRow(stringResource(R.string.settings_auto_next), vm.autoNext) { v -> vm.changeAutoNext(v) } }
            if (playOpen) item { SwitchRow(stringResource(R.string.settings_keep_screen_on), vm.keepOn) { v -> vm.changeKeepOn(v) } }
            if (playOpen) item { SwitchRow(stringResource(R.string.settings_play_on_tv), vm.castOn) { v -> vm.changeCastOn(v) } }
            if (playOpen) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_video_size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            listOf(
                                "fit" to context.getString(R.string.settings_fit),
                                "zoom" to context.getString(R.string.settings_zoom),
                                "fill" to context.getString(R.string.settings_stretch)
                            )
                        ) { (mode, label) ->
                            FilterChip(vm.aspectMode == mode, { vm.changeAspect(mode) }, { Text(label) })
                        }
                    }
                }
            }
            if (playOpen) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.settings_speed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) { v ->
                            FilterChip(vm.speed == v, { vm.changeSpeed(v) }, {
                                Text(if (v == v.toInt().toFloat()) "${v.toInt()}x" else "${v}x")
                            })
                        }
                    }
                }
            }
            item {
                CollapseHeader(stringResource(R.string.settings_advanced),
                    listOf(
                        stringResource(if (vm.smartDecoderOn) R.string.settings_decoder_on else R.string.settings_decoder_off),
                        stringResource(if (vm.playlistEditorOn) R.string.settings_editor_on else R.string.settings_editor_off)
                    ).joinToString(" · "),
                    advancedOpen
                ) { advancedOpen = !advancedOpen }
            }
            if (advancedOpen) item {
                SwitchRow(stringResource(R.string.settings_smart_decoder), vm.smartDecoderOn) { vm.setSmartDecoder(it) }
            }
            if (advancedOpen) item {
                Text(stringResource(R.string.settings_decoder_description),
                    Modifier.padding(start = 4.dp, end = 4.dp),
                    fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (advancedOpen) item {
                SwitchRow(stringResource(R.string.settings_playlist_customization), vm.playlistEditorOn) { vm.setPlaylistEditor(it) }
            }
            if (advancedOpen && vm.playlistEditorOn) item {
                OutlinedButton(onClick = { vm.showPlaylistEditor = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Edit, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_open_playlist_editor))
                }
            }
            if (advancedOpen && vm.playlistEditorOn) item {
                SwitchRow(stringResource(R.string.settings_merge_favorites), vm.mergeFavoritesOn) { vm.setMergeFavorites(it) }
            }
            item { SettingHeader(stringResource(R.string.settings_appearance)) }
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.settings_background_dimming), Modifier.weight(1f))
                        Text(
                            stringResource(R.string.settings_dimming_percent, vm.backgroundDimming),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = vm.backgroundDimming.toFloat(),
                        onValueChange = { vm.changeBackgroundDimming(it.toInt()) },
                        valueRange = 0f..80f,
                        steps = 7,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    )
                }
            }
            item {
                val cur = themeAt(vm.themeIdx, Color(vm.accentInt())).name
                CollapseHeader(stringResource(R.string.settings_themes), cur, themesOpen) { themesOpen = !themesOpen }
            }
            if (themesOpen) item {
                val accentColor = Color(vm.accentInt())
                val current = themeAt(vm.themeIdx, accentColor)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items((0 until THEME_COUNT).toList()) { i ->
                            ThemeThumb(themeAt(i, accentColor), vm.themeIdx == i) { vm.changeTheme(i) }
                        }
                    }
                    Text(current.name, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text(
                        (if (current.tagline.isNotBlank()) current.tagline + " · " else "") + current.layoutLabel,
                        fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(stringResource(R.string.settings_theme_layout_description),
                        fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (themesOpen) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_accent_color), Modifier.weight(1f))
                    vm.accents.forEachIndexed { i, c ->
                        Box(
                            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable { vm.changeAccent(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier.size(if (i == vm.accentIdx) 30.dp else 24.dp)
                                    .clip(CircleShape).background(Color(c))
                            )
                        }
                    }
                }
            }
            item { SettingHeader(stringResource(R.string.settings_security)) }
            item { SwitchRow(stringResource(R.string.settings_accept_self_signed), vm.insecureTls) { v -> vm.changeInsecureTls(v) } }
            item { Text(stringResource(R.string.settings_self_signed_description), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize) }
            item {
                ActionRow(
                    stringResource(if (vm.pin.isEmpty()) R.string.settings_set_pin else R.string.settings_change_pin),
                    stringResource(R.string.settings_pin_hint)
                ) { pinDialog = true }
            }
            item { SettingHeader(stringResource(R.string.settings_downloads)) }
            item { SwitchRow(stringResource(R.string.settings_wifi_only), vm.wifiOnly) { v -> vm.changeWifiOnly(v) } }
            item { Text(stringResource(R.string.settings_wifi_only_description), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize) }
            item {
                ActionRow(stringResource(R.string.settings_open_downloads),
                    if (vm.downloads.isEmpty()) stringResource(R.string.settings_downloads_empty)
                    else pluralStringResource(R.plurals.downloads_on_device, vm.downloads.size, vm.downloads.size)
                ) { vm.showSettings = false; vm.showDownloads = true }
            }
            item { SettingHeader(stringResource(R.string.settings_data_backup)) }
            item {
                ActionRow(stringResource(R.string.settings_clear_continue), "Removes saved progress") {
                    pending = ConfirmReq(context.getString(R.string.settings_clear_continue_confirm), "Saved positions for this account will be removed.", "Clear") { vm.clearProgress() }
                }
            }
            item {
                ActionRow(stringResource(R.string.settings_clear_favorites), "Removes all favorites") {
                    pending = ConfirmReq(context.getString(R.string.settings_clear_favorites_confirm), "All favorites of this account will be removed.", "Clear") { vm.clearFavs() }
                }
            }
            item { ActionRow(stringResource(R.string.home_clear_search), "Forgets your recent searches") { vm.clearRecentSearches() } }
            item { SettingHeader(stringResource(R.string.settings_backup)) }
            item { ActionRow(stringResource(R.string.settings_export_backup), "Save sources, favorites, progress and settings (password optional)") { exportAsk = true } }
            item {
                ActionRow(stringResource(R.string.settings_restore_backup), "Replace this phone's Lumora data with a backup file") {
                    pending = ConfirmReq(context.getString(R.string.settings_restore_backup_confirm), "Your current sources, favorites, progress and settings will be replaced by the backup file.", "Choose file") {
                        importPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    }
                }
            }
            item { SettingHeader(stringResource(R.string.settings_about)) }
            item {
                val ctx = LocalContext.current
                val version = remember {
                    try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() } catch (_: Exception) { "" }
                }
                Column(Modifier.fillMaxWidth().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BrandMark(size = 46.dp, subtitle = "IPTV PLAYER")
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.settings_version, version), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.brand_credit), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize)
                    Text(stringResource(R.string.settings_privacy_summary),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.bodySmall.fontSize,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp)
                    )
                }
            }
            item {
                val ctx = LocalContext.current
                val crash = remember { java.io.File(ctx.filesDir, "crash.log") }
                if (crash.exists() && crash.length() > 0L) ActionRow(stringResource(R.string.crash_share_last), stringResource(R.string.settings_share_crash_log_description)) {
                    try {
                        val crashUri = FileProvider.getUriForFile(
                            ctx,
                            "${ctx.packageName}.fileprovider",
                            crash
                        )
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.settings_share_crash_log_subject))
                            .putExtra(Intent.EXTRA_STREAM, crashUri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.settings_share_crash_log_chooser)))
                    } catch (_: Exception) {
                        vm.toast("Could not open the share sheet")
                    }
                }
            }
        }
    }
    if (pinDialog) PinDialog(vm) { pinDialog = false }
    if (exportAsk) BackupPasswordDialog(
        title = "Export backup",
        hint = "Set a password to encrypt the file (recommended: it contains your account passwords). Leave empty for a plain file.",
        label = "Save",
        onOk = { pw ->
            vm.backupPassword = pw
            exportAsk = false
            exportPicker.launch(if (pw.isEmpty()) "lumora-backup.json" else "lumora-backup-encrypted.txt")
        },
        onCancel = { exportAsk = false }
    )
    vm.pendingEncryptedBackup?.let {
        BackupPasswordDialog(
            title = "Encrypted backup",
            hint = "Enter the password you chose when you exported this backup.",
            label = "Restore",
            onOk = { pw -> vm.restoreEncrypted(pw) },
            onCancel = { vm.pendingEncryptedBackup = null }
        )
    }
    pending?.let { req -> ConfirmDialog(req.title, req.text, req.label, req.action) { pending = null } }
}

@Composable
fun BackupPasswordDialog(title: String, hint: String, label: String, onOk: (String) -> Unit, onCancel: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hint, fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text(stringResource(R.string.common_password)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        },
        confirmButton = { Button(onClick = { onOk(pw) }) { Text(label) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/** A destructive action waiting for the user's confirmation. */
class ConfirmReq(val title: String, val text: String, val label: String, val action: () -> Unit)

@Composable
fun ConfirmDialog(title: String, text: String, label: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(label, color = Color(0xFFFF6B6B)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

/** Small preview card for a theme: its picture, gradient or plain colours, with the name under it. */
@Composable
fun ThemeThumb(spec: ThemeSpec, selected: Boolean, onClick: () -> Unit) {
    val border = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val shape = RoundedCornerShape(12.dp)
    val bg = spec.scheme.background
    val fill = spec.gradient?.let { Brush.linearGradient(it) }
        ?: Brush.linearGradient(listOf(bg, spec.scheme.surface))
    Column(
        Modifier.width(84.dp).heightIn(min = 48.dp).clickable { onClick() }
            .tvFocusRing(RoundedCornerShape(12.dp))
            .semantics { this.selected = selected; role = Role.RadioButton; contentDescription = spec.name },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.62f).clip(shape).background(fill)
                .border(3.dp, border, shape)
        ) {
            if (spec.img != null) {
                androidx.compose.foundation.Image(
                    painterResource(spec.img), spec.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            }
            // A tiny mock card and accent dot show the colours and corner style of the theme.
            Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(spec.scheme.primary))
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().height(14.dp)
                        .clip(RoundedCornerShape(spec.corner * 0.35f))
                        .background(spec.scheme.surfaceVariant.copy(alpha = 0.9f))
                )
            }
        }
        Text(
            spec.name, fontSize = MaterialTheme.typography.labelSmall.fontSize, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(top = 4.dp)
        )
    }
}

/** Tappable section header that expands or collapses its content. */
@Composable
fun CollapseHeader(title: String, summary: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onToggle() }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            if (summary.isNotBlank()) Text(summary, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
}

@Composable
fun SettingHeader(t: String) {
    Text(t, Modifier.padding(top = 14.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.primary, fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.SemiBold)
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun ActionRow(title: String, sub: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() }.padding(14.dp)
    ) {
        Text(title)
        Text(sub, fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PinDialog(vm: AppVM, close: () -> Unit) {
    var p by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf("") }
    var wrongCur by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (vm.pin.isEmpty()) "Set adult PIN" else "Change adult PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Without this, anyone holding the phone could simply remove the PIN.
                if (vm.pin.isNotEmpty()) OutlinedTextField(
                    value = cur,
                    onValueChange = { v -> if (v.length <= 4 && v.all { c -> c.isDigit() }) { cur = v; wrongCur = false } },
                    label = { Text(stringResource(R.string.pin_current)) },
                    singleLine = true,
                    isError = wrongCur,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation()
                )
                if (wrongCur) Text(
                    vm.pinLockLeft().let { l -> if (l > 0) "Too many tries. Wait $l s" else "Wrong PIN" },
                    color = Color(0xFFFF6B6B), fontSize = MaterialTheme.typography.bodyMedium.fontSize
                )
                OutlinedTextField(
                    value = p,
                    onValueChange = { v -> if (v.length <= 4 && v.all { c -> c.isDigit() }) p = v },
                    label = { Text(stringResource(R.string.pin_new_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (vm.pin.isNotEmpty() && !vm.tryPin(cur)) {
                    wrongCur = true
                } else if (p.isEmpty() || p.length == 4) {
                    vm.changePin(p)
                    vm.toast(if (p.isEmpty()) "PIN removed" else "PIN saved")
                    close()
                }
            }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
fun PinUnlock(vm: AppVM, onOk: () -> Unit, close: () -> Unit) {
    var p by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.pin_category_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.pin_unlock_hint), fontSize = MaterialTheme.typography.bodyMedium.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = p,
                    onValueChange = { v -> p = v.take(4) },
                    singleLine = true,
                    isError = wrong,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation()
                )
                if (wrong) Text(
                    vm.pinLockLeft().let { l -> if (l > 0) "Too many tries. Wait $l s" else "Wrong PIN" },
                    color = Color(0xFFFF6B6B), fontSize = MaterialTheme.typography.bodyMedium.fontSize
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (vm.tryPin(p)) {
                    vm.unlocked = true
                    onOk()
                } else {
                    wrong = true
                    p = ""
                }
            }) { Text(stringResource(R.string.common_unlock)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) } }
    )
}

@Composable
fun SourceForm(vm: AppVM, start: Source, close: () -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var type by remember { mutableStateOf(start.type) }
    var url by remember { mutableStateOf(start.url) }
    var user by remember { mutableStateOf(start.user) }
    var pass by remember { mutableStateOf(start.pass) }
    var format by remember { mutableStateOf(start.format) }
    var mac by remember { mutableStateOf(start.mac) }
    var menu by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val exists = vm.sources.any { it.id == start.id }
    val formCtx = LocalContext.current
    val formScope = rememberCoroutineScope()
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) formScope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(formCtx.filesDir, "playlists").apply { mkdirs() }
                    val f = java.io.File(dir, start.id + ".m3u")
                    val input = formCtx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("cannot open the file")
                    input.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    val label = formCtx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val ix = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (ix >= 0 && c.moveToFirst()) c.getString(ix).orEmpty() else ""
                    }.orEmpty()
                    Pair(f.toURI().toString(), label)
                }
            }
            r.onSuccess { pair ->
                url = pair.first
                if (name.isBlank()) name = pair.second.substringBeforeLast('.')
                result = ""
            }.onFailure { err -> result = "Could not read the playlist file: " + (err.message ?: "unknown error") }
        }
    }

    fun build() = Source(start.id, name.trim().ifBlank { url.trim() }, type, url.trim(), user.trim(), pass.trim(), format, mac.trim(),
        // The relay is internal: never shown, and the built-in default is stored as blank.
        start.proxy.trim().takeUnless { it == Stalker.DEFAULT_PROXY }.orEmpty())

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (exists) "Edit source" else "Add source") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box {
                    OutlinedButton(onClick = { menu = true }, Modifier.fillMaxWidth()) {
                        Text(when (type) { "xtream" -> "Xtream Codes"; "stalker" -> "Stalker Portal"; else -> "M3U playlist URL" })
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.source_xtream)) }, onClick = { type = "xtream"; menu = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.source_m3u)) }, onClick = { type = "m3u"; menu = false })
                        DropdownMenuItem(text = { Text(stringResource(R.string.source_stalker)) }, onClick = {
                            type = "stalker"; menu = false
                            if (mac.isBlank()) mac = Stalker.randomMac()
                        })
                    }
                }
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.common_name)) }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text(if (type == "m3u") "Playlist URL or file" else if (type == "stalker") "Portal URL" else "Server URL") }, singleLine = true)
                if (type == "m3u") {
                    OutlinedButton(onClick = { filePicker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.FolderOpen, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.source_import_file))
                    }
                }
                if (type == "stalker") {
                    OutlinedTextField(mac, { mac = it }, label = { Text(stringResource(R.string.source_mac_address)) }, singleLine = true)
                }
                if (type == "xtream") {
                    OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.source_username)) }, singleLine = true)
                    OutlinedTextField(
                        pass, { pass = it }, label = { Text(stringResource(R.string.common_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(format == "auto", { format = "auto" }, { Text(stringResource(R.string.source_auto_format)) })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(format == "m3u8", { format = "m3u8" }, { Text(stringResource(R.string.source_hls_format)) })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(format == "ts", { format = "ts" }, { Text(stringResource(R.string.source_mpeg_ts_format)) })
                    }
                }
                if (testing) CircularProgressIndicator(Modifier.size(22.dp))
                if (result.isNotEmpty()) {
                    Text(
                        result,
                        color = if (result == "Connection OK") Color(0xFF4ADE80) else Color(0xFFFF6B6B),
                        fontSize = MaterialTheme.typography.bodyMedium.fontSize
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = !testing, onClick = {
                    testing = true
                    result = ""
                    vm.test(build()) { err ->
                        testing = false
                        result = err ?: "Connection OK"
                    }
                }) { Text(stringResource(R.string.common_test)) }
                Button(enabled = !testing, onClick = {
                    testing = true
                    result = ""
                    val cand = build()
                    vm.test(cand) { err ->
                        testing = false
                        if (err == null) {
                            vm.saveSource(cand)
                            close()
                        } else {
                            result = err
                        }
                    }
                }) { Text(if (type == "xtream") "Login" else "Save") }
            }
        },
        dismissButton = {
            Row {
                if (exists) TextButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.common_delete)) }
                TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) }
            }
        }
    )
    if (confirmDelete) ConfirmDialog(stringResource(R.string.source_delete_confirm),
        "Its saved lists, favorites and progress on this phone are removed too.",
        "Delete",
        { vm.deleteSource(start.id); close() },
        { confirmDelete = false }
    )
}

@Composable
fun ActionLine(t: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, Modifier.fillMaxWidth()) { Text(t, Modifier.fillMaxWidth()) }
}

/** Long-press menu on any poster. */

@Composable
fun CastSheet(vm: AppVM, close: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val ver = TvLink.version.intValue
    var code by remember { mutableStateOf("") }
    var nm by remember { mutableStateOf("") }
    val tvs = TvLink.list()
    val scope = rememberCoroutineScope()
    fun linkAndVerify(input: String, name: String): Boolean {
        val id = TvLink.add(input, name)
        if (id.isEmpty()) return false
        vm.toast("Linking… waiting for the TV to answer")
        scope.launch {
            vm.toast(
                when (TvLink.verify(id)) {
                    "ok" -> "TV connected ✓"
                    else -> "TV did not answer. Open the TV app on the link screen and check that the phone and TV are on the same Wi-Fi."
                }
            )
        }
        return true
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val txt = r.contents
        if (txt != null && !linkAndVerify(txt, nm)) vm.toast("Not a Lumora TV code")
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.tv_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchRow(stringResource(R.string.settings_play_on_tv), vm.castOn) { v -> vm.changeCastOn(v) }
                Text(
                    if (vm.castOn) "Movies and channels you open are sent to the TV."
                    else "Cast is off. Everything plays on this phone. You can still cast from the player.",
                    fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                tvs.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant).background(if (t.active) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else Color.Transparent)
                            .clickable { TvLink.select(t.id) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name)
                            Text(
                                (if (t.online) "Online" else "Offline") + " · " + t.label,
                                fontSize = MaterialTheme.typography.labelSmall.fontSize, color = if (t.online) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { TvLink.remove(t.id) }) { Icon(Icons.Default.Delete, stringResource(R.string.common_remove)) }
                    }
                }
                Button(onClick = {
                    scan.launch(
                        ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Scan the QR code shown on your TV")
                            .setBeepEnabled(false).setOrientationLocked(false)
                    )
                }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.QrCodeScanner, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tv_pair_qr))
                }
                Text(stringResource(R.string.tv_enter_code), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.tv_code)) }, singleLine = true, placeholder = { Text(stringResource(R.string.tv_code_placeholder)) })
                OutlinedTextField(nm, { nm = it }, label = { Text(stringResource(R.string.tv_name_optional)) }, singleLine = true)
                OutlinedButton(onClick = {
                    if (!linkAndVerify(code, nm)) vm.toast("Invalid TV code") else {
                        code = ""
                        nm = ""
                    }
                }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.tv_link_code)) }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_close)) } }
    )
}

@Composable
fun RemoteSheet(close: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val ver = TvLink.version.intValue
    val tv = TvLink.activeTv()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (tv == null) "Remote" else "Remote · " + tv.name) },
        text = {
            if (tv == null) {
                Text(stringResource(R.string.tv_link_first), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column {
                    Text(
                        if (tv.online) "Online" else "TV is offline",
                        fontSize = MaterialTheme.typography.bodySmall.fontSize, color = if (tv.online) Color(0xFF4ADE80) else Color(0xFFFBBF24)
                    )
                    Spacer(Modifier.height(8.dp))
                    Remote(tv)
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_close)) } }
    )
}

@Composable
fun Remote(tv: TvLink.TvView) {
    fun key(k: String) = TvLink.send("key", org.json.JSONObject().put("key", k))
    val st = tv.status
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        val title = st?.optString("title").orEmpty()
        if (title.isNotEmpty()) Text("▶ $title", fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row { RB("▲") { key("up") } }
        Row { RB("◀") { key("left") }; RB("OK") { key("ok") }; RB("▶") { key("right") } }
        Row { RB("▼") { key("down") } }
        Row { RB("Back") { key("back") }; RB("Info") { key("info") }; RB("⏯") { TvLink.send("toggle") }; RB("⏹") { TvLink.send("stop") } }
        Row { RB("⏪") { key("rw") }; RB("⏩") { key("ff") }; RB("CH+") { key("chup") }; RB("CH-") { key("chdown") } }
        Row { RB("1") { key("1") }; RB("2") { key("2") }; RB("3") { key("3") }; RB("4") { key("4") }; RB("5") { key("5") } }
        Row { RB("6") { key("6") }; RB("7") { key("7") }; RB("8") { key("8") }; RB("9") { key("9") }; RB("0") { key("0") } }
    }
}

@Composable
fun RB(t: String, f: () -> Unit) {
    Button(
        onClick = f, modifier = Modifier.padding(2.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26262B))
    ) { Text(t, fontSize = MaterialTheme.typography.bodyMedium.fontSize) }
}
