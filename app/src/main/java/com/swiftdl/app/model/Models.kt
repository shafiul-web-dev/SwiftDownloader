package com.swiftdl.app.model

enum class DownloadStatus {
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class DownloadTask(
    val id: Long = 0L,
    val url: String,
    val finalUrl: String = url,
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val tempFilePath: String = "",
    val outputUri: String? = null,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val speedBytesPerSec: Long = 0L,
    val threads: Int = 4,
    val supportsRange: Boolean = false,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val etaSeconds: Long
        get() = if (totalBytes > 0L && speedBytesPerSec > 0L && totalBytes > downloadedBytes) {
            (totalBytes - downloadedBytes) / speedBytesPerSec
        } else -1L
}

data class DownloadSegment(
    val id: Long = 0L,
    val taskId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val completed: Boolean = false
)

data class DetectedMedia(
    val url: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long = -1L,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null
)

data class AppSettings(
    val defaultThreads: Int = 4,
    val maxConcurrentDownloads: Int = 2,
    val wifiOnly: Boolean = false,
    val darkTheme: Boolean = true,
    val autoRetry: Boolean = true
)
