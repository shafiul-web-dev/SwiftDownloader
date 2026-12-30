# SwiftDL

Lightweight, fast, multi-threaded Android Download Manager (IDM/FDM style) built with **Kotlin + Jetpack Compose**.

## Features
- **Background Foreground Service + Live Notification** (speed, percentage, ETA, Pause All)
- **Multi-Connection Segmented Downloads** (1–8 parallel threads using HTTP `Range`)
- **Pause, Resume & Auto-Retry** with SQLite persistence
- **Built-in Movie Browser + Video Sniffer** (detects `.mp4`, `.mkv`, `.webm`, etc. and passes cookies/referer/user-agent)
- **Share from Chrome** (`ACTION_SEND` / `ACTION_VIEW`)
- **Settings**: Default threads, max concurrent downloads, Wi-Fi only mode, Auto-retry, Dark/Light theme

## Build APK without Android Studio (GitHub Actions)
1. Upload this folder (`e:\Downloader`) to a new GitHub repository.
2. Open the **Actions** tab in your GitHub repository.
3. Wait ~2–3 minutes for **Build SwiftDL APK** to finish, then download **SwiftDL-debug-apk**.
