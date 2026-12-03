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
fun CastSheet(vm: AppVM, close: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val ver = TvLink.version.intValue
    var code by remember { mutableStateOf("") }
    var nm by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val tvs = TvLink.list()
    val scope = rememberCoroutineScope()
    fun linkAndVerify(input: String, name: String, secret: String = ""): Boolean {
        val id = TvLink.add(input, name, secret)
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
        if (txt != null && !linkAndVerify(txt, nm, "")) vm.toast("Not a Lumora TV code")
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
                OutlinedTextField(
                    secret, { secret = it },
                    label = { Text(stringResource(R.string.tv_secret)) }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.tv_secret_placeholder)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                )
                OutlinedButton(onClick = {
                    if (!linkAndVerify(code, nm, secret)) vm.toast("Invalid TV code") else {
                        code = ""
                        nm = ""
                        secret = ""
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
