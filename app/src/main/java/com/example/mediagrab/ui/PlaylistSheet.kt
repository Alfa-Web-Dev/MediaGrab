package com.example.mediagrab.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.mediagrab.MainViewModel
import com.example.mediagrab.PLAYLIST_PRESETS
import com.example.mediagrab.PlaylistInfo
import com.example.mediagrab.UiState

/** Pick which videos of a playlist to download, and one quality for all of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistSheet(vm: MainViewModel, playlist: PlaylistInfo, state: UiState) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedCount = state.selectedEntries.size
    val total = playlist.entries.size

    ModalBottomSheet(onDismissRequest = vm::dismissInfo, sheetState = sheetState) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                playlist.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull("$total videos", playlist.uploader).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Quality", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PLAYLIST_PRESETS.forEach { p ->
                    FilterChip(
                        selected = state.selectedPreset?.id == p.id,
                        onClick = { vm.onPresetSelected(p) },
                        label = { Text(p.label) },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = selectedCount == total,
                    onCheckedChange = { vm.selectAllPlaylist(it) },
                )
                Text("Select all  ·  $selectedCount selected")
            }

            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                itemsIndexed(playlist.entries) { i, e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { vm.togglePlaylistEntry(i) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = i in state.selectedEntries,
                            onCheckedChange = { vm.togglePlaylistEntry(i) },
                        )
                        AsyncImage(
                            model = e.thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp, 42.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            if (e.durationSec > 0) {
                                Text(
                                    formatDuration(e.durationSec),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    vm.addToQueue()
                    vm.tab.value = 2
                },
                enabled = selectedCount > 0 && state.selectedPreset != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (selectedCount == 1) "Download 1 video" else "Download $selectedCount videos") }
        }
    }
}
