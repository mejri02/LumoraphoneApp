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

@Composable
fun SettingsScreen(
    vm: AppVM,
    section: String? = null,
    onEdit: (Source) -> Unit,
    onBack: () -> Unit = { vm.showSettings = false }
) {
    val navigator = LocalAppNavigator.current
    val context = LocalContext.current
    var pinDialog by remember { mutableStateOf(false) }
    var exportAsk by remember { mutableStateOf(false) }
    var sourcesOpen by rememberSaveable { mutableStateOf(section == SettingsSection.LIBRARY_SOURCES.name) }
    var themesOpen by rememberSaveable { mutableStateOf(section == SettingsSection.APPEARANCE.name) }
    var listsOpen by rememberSaveable { mutableStateOf(section == SettingsSection.LIBRARY_SOURCES.name) }
    var browseOpen by rememberSaveable { mutableStateOf(false) }
    var playOpen by rememberSaveable { mutableStateOf(section == SettingsSection.PLAYBACK.name) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ConfirmReq?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.backupTo(uri)
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.restoreFrom(uri)
    }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().themeBackground().blockTouches().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, stringResource(R.string.common_back)) }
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
                OutlinedButton(onClick = navigator.openPlaylistEditor, modifier = Modifier.fillMaxWidth()) {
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
                ) { navigator.openDownloads() }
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
