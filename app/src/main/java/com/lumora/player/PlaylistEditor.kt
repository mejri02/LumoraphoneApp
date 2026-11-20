package com.lumora.player

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PlaylistEditorScreen(vm: AppVM, onClose: () -> Unit) {
    val kinds = listOf("live" to "Live TV", "vod" to "Movies", "series" to "Series")
    var kind by rememberSaveable { mutableStateOf("live") }
    var query by remember { mutableStateOf("") }
    var expandedGroup by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Item?>(null) }
    var renameText by remember { mutableStateOf("") }

    BackHandler(onBack = onClose)
    LaunchedEffect(vm.activeSrc) {
        kinds.forEach { vm.load(it.first) }
    }

    val all = vm.catalog[kind].orEmpty()
    val allGroups by produceState<List<Map.Entry<String, List<Item>>>>(emptyList(), all) {
        // Grouping a large IPTV catalog is CPU work; keep it off the Compose main thread.
        value = withContext(Dispatchers.Default) {
            all.groupBy { it.group }.entries.sortedBy { groupName(it.key).lowercase() }
        }
    }
    val grouped = allGroups
        .filter { (group, items) ->
            query.isBlank() ||
                groupName(group).contains(query.trim(), true) ||
                items.any { vm.displayItem(it).name.contains(query.trim(), true) }
        }
    val loading = vm.isLoading(kind)

    Column(Modifier.fillMaxSize().themeBackground().blockTouches().statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, stringResource(R.string.common_back)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.playlist_editor_title), fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold)
                Text(
                    vm.src()?.name?.ifBlank { vm.src()?.url.orEmpty() } ?: "No active source",
                    fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            kinds.forEach { (key, label) ->
                FilterChip(selected = kind == key, onClick = { kind = key; expandedGroup = null }, label = { Text(label) })
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text(stringResource(R.string.playlist_editor_search)) },
            shape = RoundedCornerShape(16.dp)
        )
        Text(stringResource(R.string.playlist_editor_hint),
            Modifier.padding(horizontal = 18.dp, vertical = 5.dp),
            fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        when {
            vm.src() == null -> EmptyState(stringResource(R.string.playlist_editor_no_source), "Add a playlist first")
            loading && all.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            all.isEmpty() -> EmptyState(stringResource(R.string.playlist_editor_no_entries), "Try refreshing this playlist", "Refresh", onAction = { vm.load(kind, force = true) })
            grouped.isEmpty() -> EmptyState(stringResource(R.string.playlist_editor_no_matches), "Try another search")
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(grouped, key = { "${kind}|${it.key}" }) { entry ->
                    val group = entry.key
                    val itemsInGroup = entry.value
                    val hidden = vm.isCategoryHidden(kind, group)
                    val expanded = expandedGroup == group
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    ) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                expandedGroup = if (expanded) null else group
                            }.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(groupName(group), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${itemsInGroup.size} item(s)", fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(stringResource(R.string.common_hide), color = MaterialTheme.colorScheme.primary, fontSize = MaterialTheme.typography.bodyMedium.fontSize)
                            Switch(
                                checked = hidden,
                                onCheckedChange = { shouldHide -> vm.setCategoryHidden(kind, group, shouldHide) }
                            )
                        }
                        if (expanded) {
                            if (kind == "live") {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                                    Text(stringResource(R.string.playlist_editor_decoder), fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val mode = vm.decoderMode(group)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("auto" to "Auto", "hardware" to "HW", "software" to "SW").forEach { (value, label) ->
                                            FilterChip(
                                                selected = mode == value,
                                                onClick = { vm.setDecoderMode(group, value) },
                                                enabled = vm.smartDecoderOn,
                                                label = { Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize) }
                                            )
                                        }
                                    }
                                }
                            }
                            val channelMatches = itemsInGroup.filter {
                                query.isBlank() || vm.displayItem(it).name.contains(query.trim(), true)
                            }
                            channelMatches.take(500).forEach { item ->
                                val shown = vm.displayItem(item)
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        shown.name, Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontSize = MaterialTheme.typography.bodyMedium.fontSize
                                    )
                                    IconButton(onClick = { renameTarget = item; renameText = shown.name }) {
                                        Icon(Icons.Default.Edit, "Rename ${shown.name}")
                                    }
                                }
                            }
                            if (channelMatches.size > 500) {
                                Text(
                                    "Showing the first 500 entries in this category.",
                                    Modifier.padding(start = 14.dp, bottom = 10.dp),
                                    fontSize = MaterialTheme.typography.labelSmall.fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.playlist_editor_rename)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(100) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.playlist_editor_display_name)) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setChannelName(item, renameText)
                    renameTarget = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}
