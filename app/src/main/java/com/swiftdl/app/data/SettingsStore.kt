package com.swiftdl.app.data

import android.content.Context
import com.swiftdl.app.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("swiftdl_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        defaultThreads = prefs.getInt("default_threads", 4).coerceIn(1, 8),
        maxConcurrentDownloads = prefs.getInt("max_concurrent", 2).coerceIn(1, 4),
        wifiOnly = prefs.getBoolean("wifi_only", false),
        darkTheme = prefs.getBoolean("dark_theme", true),
        autoRetry = prefs.getBoolean("auto_retry", true)
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        prefs.edit()
            .putInt("default_threads", updated.defaultThreads.coerceIn(1, 8))
            .putInt("max_concurrent", updated.maxConcurrentDownloads.coerceIn(1, 4))
            .putBoolean("wifi_only", updated.wifiOnly)
            .putBoolean("dark_theme", updated.darkTheme)
            .putBoolean("auto_retry", updated.autoRetry)
            .apply()
        _settings.value = updated
    }
}
