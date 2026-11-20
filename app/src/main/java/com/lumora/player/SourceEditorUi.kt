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
fun SourceForm(vm: AppVM, start: Source, close: () -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var type by remember { mutableStateOf(start.type) }
    var url by remember { mutableStateOf(start.url) }
    var user by remember { mutableStateOf(start.user) }
    var pass by remember { mutableStateOf(start.pass) }
    var showPassword by remember { mutableStateOf(false) }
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
                    val f = java.io.File(dir, playlistFileName(start.id))
                    val temp = java.io.File(dir, ".${f.name}.tmp")
                    try {
                        val input = formCtx.contentResolver.openInputStream(uri)
                            ?: throw java.io.IOException("cannot open the file")
                        input.use { inp ->
                            java.io.FileOutputStream(temp).use { out ->
                                val buffer = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val read = inp.read(buffer)
                                    if (read < 0) break
                                    total += read
                                    if (total > 128L * 1024L * 1024L) {
                                        throw java.io.IOException("Playlist file is larger than 128 MB")
                                    }
                                    out.write(buffer, 0, read)
                                }
                                out.fd.sync()
                            }
                        }
                        if (!temp.renameTo(f)) throw java.io.IOException("Could not save the imported playlist")
                    } finally {
                        temp.delete()
                    }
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
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                result = "Could not read the playlist file: " + (err.message ?: "unknown error")
            }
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
                        pass,
                        { pass = it },
                        label = { Text(stringResource(R.string.common_password)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (showPassword) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        }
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
