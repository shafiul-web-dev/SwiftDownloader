package com.swiftdl.app

import android.app.Application
import com.swiftdl.app.data.DownloadDatabase
import com.swiftdl.app.data.SettingsStore
import com.swiftdl.app.engine.DownloadManager

class SwiftDlApp : Application() {
    lateinit var database: DownloadDatabase
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var downloadManager: DownloadManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = DownloadDatabase(this)
        database.resetInterruptedTasks()
        settingsStore = SettingsStore(this)
        downloadManager = DownloadManager(this, database, settingsStore)
    }
}
