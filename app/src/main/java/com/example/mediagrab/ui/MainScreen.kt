package com.example.mediagrab.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mediagrab.BrowserController
import com.example.mediagrab.DownloadCenter
import com.example.mediagrab.MainViewModel
import com.example.mediagrab.R
import com.example.mediagrab.Settings
import com.example.mediagrab.Status
import kotlinx.coroutines.delay

@Composable
fun MainScreen(vm: MainViewModel) {
    val onboarded by Settings.onboarded.collectAsStateWithLifecycle()
    if (!onboarded) OnboardingScreen { Settings.setOnboarded(true) } else MainContent(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainContent(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val items by DownloadCenter.items.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val browser = remember { BrowserController(ctx.applicationContext) }
    val chromeVisible by browser.chromeVisible.collectAsStateWithLifecycle()
    val atStart by browser.atStart.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current

    val activeCount = items.count { it.status == Status.QUEUED || it.status == Status.RUNNING }

    // Header collapses with the scroll behaviour; the footer follows a custom connection below.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    var barsVisible by remember { mutableStateOf(true) }
    val hideConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -8f) barsVisible = false else if (available.y > 8f) barsVisible = true
                return Offset.Zero
            }
        }
    }

    // On the browser tab the bars follow the web page's own scrolling.
    val showBars = if (tab == 1) (chromeVisible || atStart) else barsVisible

    LaunchedEffect(tab) {
        barsVisible = true
        scrollBehavior.state.heightOffset = 0f
        browser.setChrome(true)
    }

    BackHandler(enabled = tab != 0) {
        if (tab == 1 && browser.back()) return@BackHandler
        vm.tab.value = 0
    }

    // Offer a link from the clipboard each time the app comes to the front.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    LaunchedEffect(resumeTick) {
        delay(450)                                   // the clipboard is only readable once focused
        clipboard.getText()?.text?.let { vm.onClipboardText(it) }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .nestedScroll(hideConnection),
        topBar = {
            if (tab == 1) {
                Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surface) {
                    Column {
                        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        AnimatedVisibility(
                            visible = showBars,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) { BrowserBar(browser) }
                    }
                }
            } else {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (tab == 0) {
                                Image(
                                    painterResource(R.drawable.logo),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                when (tab) { 0 -> "MediaGrab"; 2 -> "Downloads"; else -> "Settings" },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        bottomBar = {
            Column {
                AnimatedVisibility(
                    visible = showBars,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == 0,
                            onClick = { vm.tab.value = 0 },
                            icon = { Icon(Icons.Default.Home, contentDescription = null) },
                            label = { Text("Home") },
                        )
                        NavigationBarItem(
                            selected = tab == 1,
                            onClick = { vm.tab.value = 1 },
                            icon = { Icon(painterResource(R.drawable.ic_globe), contentDescription = null) },
                            label = { Text("Browser") },
                        )
                        NavigationBarItem(
                            selected = tab == 2,
                            onClick = { vm.tab.value = 2 },
                            icon = {
                                BadgedBox(badge = { if (activeCount > 0) Badge { Text("$activeCount") } }) {
                                    Icon(painterResource(R.drawable.ic_download), contentDescription = null)
                                }
                            },
                            label = { Text("Downloads") },
                        )
                        NavigationBarItem(
                            selected = tab == 3,
                            onClick = { vm.tab.value = 3 },
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text("Settings") },
                        )
                    }
                }
                // Keep the gesture area clear of content while the bar is tucked away.
                if (!showBars) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        },
        floatingActionButton = {
            if (tab == 1) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!showBars) {
                        SmallFloatingActionButton(onClick = { browser.setChrome(true) }) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Show bars")
                        }
                    }
                    if (!atStart) {
                        ExtendedFloatingActionButton(
                            onClick = { vm.fetch(browser.currentUrl.value) },
                            icon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
                            text = { Text("Download") },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (tab) {
            0 -> HomeScreen(vm, state, padding) { url ->
                vm.tab.value = 1
                browser.load(url)
            }
            1 -> BrowserScreen(browser, padding)
            2 -> DownloadsScreen(padding)
            else -> SettingsScreen(vm, state, padding)
        }
    }

    // Sheets and dialogs
    state.info?.let { DownloadSheet(vm, it, state) }
    state.playlist?.let { PlaylistSheet(vm, it, state) }

    if (state.loadingInfo) {
        AlertDialog(
            onDismissRequest = vm::dismissInfo,
            title = { Text("Checking link") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(16.dp))
                    Text("Finding the available qualities…")
                }
            },
            confirmButton = { TextButton(onClick = vm::dismissInfo) { Text("Cancel") } },
        )
    }
}
