package com.swiftdl.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiftdl.app.model.AppSettings

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Download Engine",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text(
                        text = "Default Connections per File: ${settings.defaultThreads}x",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Higher values split movies into more parallel streams for faster speed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = settings.defaultThreads.toFloat(),
                        onValueChange = { value ->
                            onUpdate { it.copy(defaultThreads = value.toInt()) }
                        },
                        valueRange = 1f..8f,
                        steps = 6
                    )
                }

                Column {
                    Text(
                        text = "Max Concurrent Downloads: ${settings.maxConcurrentDownloads}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { value ->
                            onUpdate { it.copy(maxConcurrentDownloads = value.toInt()) }
                        },
                        valueRange = 1f..4f,
                        steps = 2
                    )
                }

                SettingSwitchRow(
                    title = "Wi-Fi Only",
                    subtitle = "Pause or hold downloads when on mobile data",
                    checked = settings.wifiOnly,
                    onCheckedChange = { checked -> onUpdate { it.copy(wifiOnly = checked) } }
                )

                SettingSwitchRow(
                    title = "Auto-Retry on Error",
                    subtitle = "Automatically retry dropped connections",
                    checked = settings.autoRetry,
                    onCheckedChange = { checked -> onUpdate { it.copy(autoRetry = checked) } }
                )
            }
        }

        Text(
            text = "Appearance & Storage",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingSwitchRow(
                    title = "Dark Theme",
                    subtitle = "Sleek dark interface for comfortable night browsing",
                    checked = settings.darkTheme,
                    onCheckedChange = { checked -> onUpdate { it.copy(darkTheme = checked) } }
                )

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Save Location",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Internal Storage / Downloads / SwiftDL",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
