package com.example.mediagrab.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mediagrab.MainViewModel
import com.example.mediagrab.R
import com.example.mediagrab.Settings
import com.example.mediagrab.UiState
import com.yausername.youtubedl_android.YoutubeDL
import kotlin.math.roundToInt

private val QUALITIES = listOf(
    "best" to "Best", "1080" to "1080p", "720" to "720p", "480" to "480p",
    "360" to "360p", "mp3" to "MP3", "m4a" to "M4A",
)
private val LIMITS = listOf("" to "Unlimited", "500K" to "500 KB/s", "1M" to "1 MB/s", "2M" to "2 MB/s", "5M" to "5 MB/s")

@Composable
fun SettingsScreen(vm: MainViewModel, state: UiState, padding: PaddingValues) {
    val ctx = LocalContext.current
    val quality by Settings.defaultQuality.collectAsStateWithLifecycle()
    val theme by Settings.theme.collectAsStateWithLifecycle()
    val dynamic by Settings.dynamicColors.collectAsStateWithLifecycle()
    val embed by Settings.embedMetadata.collectAsStateWithLifecycle()
    val wifi by Settings.wifiOnly.collectAsStateWithLifecycle()
    val folder by Settings.folder.collectAsStateWithLifecycle()
    val concurrent by Settings.concurrent.collectAsStateWithLifecycle()
    val fast by Settings.fastMode.collectAsStateWithLifecycle()
    val compat by Settings.compatible.collectAsStateWithLifecycle()
    val limit by Settings.speedLimit.collectAsStateWithLifecycle()
    val autoUpdate by Settings.autoUpdateEngine.collectAsStateWithLifecycle()
    val clipBanner by Settings.clipboardBanner.collectAsStateWithLifecycle()
    val ready by vm.engineReady.collectAsStateWithLifecycle()

    val ytVersion = remember(ready, state.engineMessage) {
        runCatching { YoutubeDL.getInstance().versionName(ctx) }.getOrNull()
    }
    val appVersion = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }

    var folderText by remember(folder) { mutableStateOf(folder) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("Downloads") {
            Label("Default quality")
            Chips(QUALITIES, quality) { Settings.setDefaultQuality(it) }

            Label("Downloads at the same time: $concurrent")
            Slider(
                value = concurrent.toFloat(),
                onValueChange = { Settings.setConcurrent(it.roundToInt()) },
                valueRange = 1f..5f,
                steps = 3,
            )

            SwitchRow("Fast mode", "Download several parts at once. Much faster on most sites.", fast) {
                Settings.setFastMode(it)
            }
            Label("Speed limit")
            Chips(LIMITS, limit) { Settings.setSpeedLimit(it) }

            SwitchRow("Play everywhere", "Prefer MP4 / M4A so files open on every phone and TV.", compat) {
                Settings.setCompatible(it)
            }
            SwitchRow("Save title and artist", "Write the title and channel into the file.", embed) {
                Settings.setEmbedMetadata(it)
            }
            SwitchRow("Wi-Fi only", "Do not start downloads on mobile data.", wifi) { Settings.setWifiOnly(it) }

            Label("Save folder (inside Downloads)")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = folderText,
                    onValueChange = { folderText = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { Settings.setFolder(folderText) }),
                )
                TextButton(
                    onClick = { Settings.setFolder(folderText) },
                    enabled = folderText != folder,
                ) { Text("Save") }
            }
        }

        Section("Appearance") {
            Label("Theme")
            Chips(listOf("0" to "System", "1" to "Light", "2" to "Dark"), theme.toString()) {
                Settings.setTheme(it.toInt())
            }
            SwitchRow("Dynamic colours", "Use your wallpaper colours (Android 12 and up).", dynamic) {
                Settings.setDynamicColors(it)
            }
            SwitchRow("Clipboard banner", "Offer to download a link you just copied.", clipBanner) {
                Settings.setClipboardBanner(it)
            }
        }

        Section("Download engine") {
            Text(
                "MediaGrab uses yt-dlp on your phone. Sites change often, so keeping it fresh keeps downloads working.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "yt-dlp version: ${ytVersion ?: if (ready) "unknown" else "starting…"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            SwitchRow("Update automatically", "Checks at most once a day.", autoUpdate) {
                Settings.setAutoUpdateEngine(it)
            }
            Button(onClick = vm::updateEngine, enabled = ready && !state.updatingEngine, modifier = Modifier.fillMaxWidth()) {
                if (state.updatingEngine) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Updating…")
                } else Text("Update engine now")
            }
            state.engineMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        Section("About") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painterResource(R.drawable.logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
                Column(Modifier.padding(start = 14.dp)) {
                    Text("MediaGrab", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Version $appVersion", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "Everything runs on your phone, with no server. Download only content you own or have permission to save.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { Settings.setOnboarded(false) }) { Text("Replay intro") }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            FilterChip(selected = selected == id, onClick = { onSelect(id) }, label = { Text(label) })
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
