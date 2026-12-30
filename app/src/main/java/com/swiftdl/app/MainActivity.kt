package com.swiftdl.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.swiftdl.app.ui.BrowserScreen
import com.swiftdl.app.ui.DownloadsScreen
import com.swiftdl.app.ui.SettingsScreen
import com.swiftdl.app.ui.theme.SwiftDlTheme

class MainActivity : ComponentActivity() {

    private val incomingUrl = mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissionsIfNeeded()
        handleIncomingIntent(intent)

        val app = application as SwiftDlApp
        val manager = app.downloadManager
        val settingsStore = app.settingsStore

        setContent {
            val settings by settingsStore.settings.collectAsState()
            val tasks by manager.tasks.collectAsState()
            var selectedTab by rememberSaveable { mutableIntStateOf(0) }
            val prefilled by incomingUrl

            if (!prefilled.isNullOrBlank()) {
                selectedTab = 0
            }

            SwiftDlTheme(darkTheme = settings.darkTheme) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = when (selectedTab) {
                                        0 -> "SwiftDL"
                                        1 -> "Movie Browser"
                                        else -> "Settings"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Rounded.Download, contentDescription = "Downloads") },
                                label = { Text("Downloads") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Rounded.Language, contentDescription = "Browser") },
                                label = { Text("Browser") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                                label = { Text("Settings") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedTab) {
                            0 -> DownloadsScreen(
                                tasks = tasks,
                                defaultThreads = settings.defaultThreads,
                                prefilledUrl = prefilled,
                                onConsumePrefilledUrl = { incomingUrl.value = null },
                                onAddDownload = { url, name, threads ->
                                    manager.enqueueDownload(url = url, customFileName = name, threads = threads)
                                    Toast.makeText(this@MainActivity, "Download started", Toast.LENGTH_SHORT).show()
                                },
                                onPause = { manager.pauseTask(it) },
                                onResume = { manager.resumeTask(it) },
                                onDelete = { id, deleteFile -> manager.deleteTask(id, deleteFile) },
                                onPauseAll = { manager.pauseAll() },
                                onResumeAll = { manager.resumeAll() }
                            )
                            1 -> BrowserScreen(
                                onDownloadDetected = { media ->
                                    manager.enqueueDownload(
                                        url = media.url,
                                        customFileName = media.fileName,
                                        threads = settings.defaultThreads,
                                        referer = media.referer,
                                        userAgent = media.userAgent,
                                        cookie = media.cookie
                                    )
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Downloading ${media.fileName}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    selectedTab = 0
                                }
                            )
                            2 -> SettingsScreen(
                                settings = settings,
                                onUpdate = { settingsStore.update(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val url = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }?.trim()

        if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
            incomingUrl.value = url
        }
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
}
