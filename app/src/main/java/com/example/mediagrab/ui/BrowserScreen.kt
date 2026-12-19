package com.example.mediagrab.ui

import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mediagrab.BrowserController

/** Address bar with navigation buttons. Slides away when the page is scrolled down. */
@Composable
fun BrowserBar(browser: BrowserController) {
    val url by browser.currentUrl.collectAsStateWithLifecycle()
    val progress by browser.loadProgress.collectAsStateWithLifecycle()
    val atStart by browser.atStart.collectAsStateWithLifecycle()
    val canForward by browser.canGoForwardState.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current

    var text by remember { mutableStateOf(url) }
    var editing by remember { mutableStateOf(false) }
    // Follow the page address unless the user is typing.
    LaunchedEffect(url, atStart) { if (!editing) text = if (atStart) "" else url }

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (!browser.back()) browser.goStart() }, enabled = !atStart) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                }
                if (canForward && !atStart) {
                    IconButton(onClick = { browser.webView.goForward() }) {
                        Icon(Icons.Default.ArrowForward, contentDescription = "Forward")
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; editing = true },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Search or type a web address") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        editing = false
                        focus.clearFocus()
                        if (text.isNotBlank()) browser.load(text)
                    }),
                    trailingIcon = {
                        if (text.isNotEmpty()) {
                            IconButton(onClick = { text = ""; editing = true }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                )
                IconButton(onClick = browser::reload, enabled = !atStart) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload")
                }
                IconButton(onClick = browser::goStart, enabled = !atStart) {
                    Icon(Icons.Default.Home, contentDescription = "Start page")
                }
            }
            if (!atStart && progress in 1..99) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** Start page with site shortcuts, or the live web page. */
@Composable
fun BrowserScreen(browser: BrowserController, padding: PaddingValues) {
    val atStart by browser.atStart.collectAsStateWithLifecycle()

    if (atStart) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Browse", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Open a site, find your video, then tap Download.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                // A grid inside a lazy list needs a fixed height, so lay the tiles out in rows instead.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    POPULAR_SITES.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { site -> SiteTile(site) { browser.load(site.url) } }
                        }
                    }
                }
            }
        }
    } else {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            factory = {
                // The same WebView is reused when switching tabs, so detach it from any old parent first.
                (browser.webView.parent as? ViewGroup)?.removeView(browser.webView)
                browser.webView
            },
        )
    }
}
