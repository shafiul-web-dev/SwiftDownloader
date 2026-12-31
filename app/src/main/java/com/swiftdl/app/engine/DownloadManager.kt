package com.swiftdl.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.swiftdl.app.data.DownloadDatabase
import com.swiftdl.app.data.SettingsStore
import com.swiftdl.app.model.DownloadSegment
import com.swiftdl.app.model.DownloadStatus
import com.swiftdl.app.model.DownloadTask
import com.swiftdl.app.service.DownloadService
import com.swiftdl.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class DownloadManager(
    private val context: Context,
    private val database: DownloadDatabase,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    private val _tasks = MutableStateFlow(database.getAllTasks())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val tempDir: File by lazy {
        File(context.getExternalFilesDir(null), "temp").apply { mkdirs() }
    }

    fun enqueueDownload(
        url: String,
        customFileName: String? = null,
        threads: Int = settingsStore.settings.value.defaultThreads,
        referer: String? = null,
        userAgent: String? = null,
        cookie: String? = null
    ): Long {
        val cleanUrl = url.trim()
        val initialName = customFileName?.takeIf { it.isNotBlank() }?.let { Formatters.sanitizeFileName(it) }
            ?: Formatters.extractFileName(cleanUrl, null, null)

        val insertedId = database.insertTask(
            DownloadTask(
                url = cleanUrl,
                finalUrl = cleanUrl,
                fileName = initialName,
                threads = threads.coerceIn(1, 8),
                status = DownloadStatus.QUEUED,
                referer = referer,
                userAgent = userAgent,
                cookie = cookie
            )
        )
        val tempPath = File(tempDir, "task_${insertedId}.part").absolutePath
        database.getTask(insertedId)?.let { created ->
            database.updateTask(created.copy(tempFilePath = tempPath))
        }
        reloadTasks()
        DownloadService.start(context)
        scheduleNext()
        return insertedId
    }

    fun pauseTask(taskId: Long) {
        activeJobs.remove(taskId)?.cancel()
        database.getTask(taskId)?.let { task ->
            if (task.status != DownloadStatus.COMPLETED) {
                database.updateTask(task.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L))
                reloadTasks()
            }
        }
        scheduleNext()
    }

    fun resumeTask(taskId: Long) {
        val task = database.getTask(taskId) ?: return
        if (task.status == DownloadStatus.COMPLETED) return
        database.updateTask(
            task.copy(
                status = DownloadStatus.QUEUED,
                errorMessage = null,
                speedBytesPerSec = 0L
            )
        )
        reloadTasks()
        DownloadService.start(context)
        scheduleNext()
    }

    fun deleteTask(taskId: Long, deleteOutputFile: Boolean = false) {
        activeJobs.remove(taskId)?.cancel()
        val task = database.getTask(taskId)
        if (task != null) {
            if (task.tempFilePath.isNotBlank()) {
                runCatching { File(task.tempFilePath).delete() }
            }
            if (deleteOutputFile && !task.outputUri.isNullOrBlank()) {
                runCatching {
                    if (task.outputUri.startsWith("content://")) {
                        context.contentResolver.delete(android.net.Uri.parse(task.outputUri), null, null)
                    } else {
                        File(task.outputUri).delete()
                    }
                }
            }
        }
        database.deleteTask(taskId)
        reloadTasks()
        scheduleNext()
    }

    fun pauseAll() {
        activeJobs.keys.toList().forEach { pauseTask(it) }
    }

    fun resumeAll() {
        _tasks.value
            .filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            .forEach { resumeTask(it.id) }
    }

    fun hasActiveOrQueuedDownloads(): Boolean {
        return _tasks.value.any {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.CONNECTING ||
                it.status == DownloadStatus.QUEUED
        }
    }

    @Synchronized
    private fun scheduleNext() {
        val settings = settingsStore.settings.value
        val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 4)
        val runningCount = activeJobs.size
        if (runningCount >= maxConcurrent) return

        val queued = database.getAllTasks()
            .filter { it.status == DownloadStatus.QUEUED }
            .sortedBy { it.createdAt }

        val slots = maxConcurrent - runningCount
        queued.take(slots).forEach { task ->
            if (!activeJobs.containsKey(task.id)) {
                val job = scope.launch {
                    try {
                        executeDownload(task.id)
                    } finally {
                        activeJobs.remove(task.id)
                        scheduleNext()
                    }
                }
                activeJobs[task.id] = job
            }
        }
    }

    private suspend fun executeDownload(taskId: Long) {
        var task = database.getTask(taskId) ?: return
        if (settingsStore.settings.value.wifiOnly && !isWifiConnected()) {
            database.updateTask(
                task.copy(
                    status = DownloadStatus.PAUSED,
                    errorMessage = "Waiting for Wi-Fi (Wi-Fi Only enabled)",
                    speedBytesPerSec = 0L
                )
            )
            reloadTasks()
            return
        }

        updateTaskState(task.copy(status = DownloadStatus.CONNECTING, errorMessage = null))

        try {
            val probe = probeUrl(task)
            val resolvedName = if (
                (Formatters.isGenericFileName(task.fileName) || !task.fileName.contains('.')) &&
                !Formatters.isGenericFileName(probe.fileName)
            ) {
                probe.fileName
            } else {
                task.fileName
            }

            task = task.copy(
                finalUrl = probe.finalUrl,
                fileName = resolvedName,
                mimeType = probe.mimeType,
                totalBytes = probe.totalBytes,
                supportsRange = probe.supportsRange,
                status = DownloadStatus.DOWNLOADING
            )
            database.updateTask(task)
            reloadTasks()

            val tempFile = File(task.tempFilePath.ifBlank { File(tempDir, "task_${task.id}.part").absolutePath })
            tempFile.parentFile?.mkdirs()

            if (probe.supportsRange && probe.totalBytes > 512L * 1024L && task.threads > 1) {
                downloadSegmented(task, tempFile)
            } else {
                downloadSingleStream(task, tempFile)
            }

            val latest = database.getTask(taskId) ?: return
            val outputUri = exportToDownloads(tempFile, latest.fileName, latest.mimeType)
            runCatching { tempFile.delete() }

            database.updateTask(
                latest.copy(
                    status = DownloadStatus.COMPLETED,
                    downloadedBytes = if (latest.totalBytes > 0L) latest.totalBytes else tempFile.length().coerceAtLeast(latest.downloadedBytes),
                    speedBytesPerSec = 0L,
                    outputUri = outputUri,
                    errorMessage = null
                )
            )
            reloadTasks()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val latest = database.getTask(taskId) ?: return
            if (latest.status != DownloadStatus.PAUSED) {
                database.updateTask(
                    latest.copy(
                        status = DownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        errorMessage = e.message ?: "Download failed"
                    )
                )
                reloadTasks()
            }
        }
    }

    private data class ProbeResult(
        val finalUrl: String,
        val totalBytes: Long,
        val supportsRange: Boolean,
        val fileName: String,
        val mimeType: String
    )

    private fun probeUrl(task: DownloadTask): ProbeResult {
        val headReq = buildRequest(task.url, task).head().build()
        runCatching {
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    val mime = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: "application/octet-stream"
                    val name = Formatters.extractFileName(
                        resp.request.url.toString(),
                        resp.header("Content-Disposition"),
                        mime
                    )
                    if (length > 0L) {
                        return ProbeResult(resp.request.url.toString(), length, acceptRanges, name, mime)
                    }
                }
            }
        }

        // Fallback: GET with Range: bytes=0-0
        val rangeReq = buildRequest(task.url, task)
            .get()
            .header("Range", "bytes=0-0")
            .build()
        client.newCall(rangeReq).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("Server returned HTTP ${resp.code}")
            }
            val is206 = resp.code == 206
            val contentRange = resp.header("Content-Range")
            val totalFromRange = contentRange?.substringAfter('/')?.toLongOrNull()
            val length = totalFromRange ?: resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = is206 || resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
            val mime = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: "application/octet-stream"
            val name = Formatters.extractFileName(
                resp.request.url.toString(),
                resp.header("Content-Disposition"),
                mime
            )
            return ProbeResult(resp.request.url.toString(), length, acceptRanges, name, mime)
        }
    }

    private suspend fun downloadSegmented(task: DownloadTask, tempFile: File) = coroutineScope {
        val totalBytes = task.totalBytes
        RandomAccessFile(tempFile, "rw").use { raf ->
            if (raf.length() != totalBytes) {
                raf.setLength(totalBytes)
            }
        }

        var segments = database.getSegments(task.id)
        if (segments.isEmpty()) {
            val count = task.threads.coerceIn(1, 8)
            val chunkSize = totalBytes / count
            val created = (0 until count).map { idx ->
                val start = idx * chunkSize
                val end = if (idx == count - 1) totalBytes - 1L else ((idx + 1) * chunkSize) - 1L
                DownloadSegment(
                    taskId = task.id,
                    segmentIndex = idx,
                    startByte = start,
                    endByte = end,
                    downloadedBytes = 0L,
                    completed = false
                )
            }
            segments = database.replaceSegments(task.id, created)
        }

        val totalDownloaded = AtomicLong(segments.sumOf { it.downloadedBytes })
        val speedTicker = launch {
            var prevBytes = totalDownloaded.get()
            var prevTime = System.currentTimeMillis()
            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val currentBytes = totalDownloaded.get()
                val elapsedMs = (now - prevTime).coerceAtLeast(1L)
                val speed = ((currentBytes - prevBytes) * 1000L) / elapsedMs
                prevBytes = currentBytes
                prevTime = now

                val currentTask = database.getTask(task.id) ?: break
                val updated = currentTask.copy(
                    downloadedBytes = currentBytes.coerceAtMost(totalBytes),
                    speedBytesPerSec = speed.coerceAtLeast(0L),
                    status = DownloadStatus.DOWNLOADING
                )
                database.updateTask(updated)
                updateInMemoryTask(updated)
            }
        }

        try {
            val jobs = segments.filter { !it.completed }.map { segment ->
                async(Dispatchers.IO) {
                    downloadSingleSegment(task, segment, tempFile, totalDownloaded)
                }
            }
            jobs.awaitAll()
        } finally {
            speedTicker.cancel()
        }
    }

    private suspend fun downloadSingleSegment(
        task: DownloadTask,
        initialSegment: DownloadSegment,
        tempFile: File,
        totalDownloaded: AtomicLong
    ) {
        var seg = initialSegment
        val maxRetries = if (settingsStore.settings.value.autoRetry) 3 else 0
        var attempt = 0

        while (true) {
            try {
                val currentPos = seg.startByte + seg.downloadedBytes
                if (currentPos > seg.endByte) {
                    database.updateSegmentProgress(seg.id, seg.downloadedBytes, true)
                    return
                }

                val request = buildRequest(task.finalUrl, task)
                    .get()
                    .header("Range", "bytes=$currentPos-${seg.endByte}")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw IOException("Segment ${seg.segmentIndex} HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty response body")
                    val buffer = ByteArray(64 * 1024)
                    var segBytes = seg.downloadedBytes
                    var lastDbSave = System.currentTimeMillis()

                    RandomAccessFile(tempFile, "rw").use { raf ->
                        raf.seek(currentPos)
                        body.byteStream().use { input ->
                            while (coroutineContextActive()) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                raf.write(buffer, 0, read)
                                segBytes += read
                                totalDownloaded.addAndGet(read.toLong())

                                val now = System.currentTimeMillis()
                                if (now - lastDbSave >= 1000L) {
                                    seg = seg.copy(downloadedBytes = segBytes)
                                    database.updateSegmentProgress(seg.id, segBytes, false)
                                    lastDbSave = now
                                }
                            }
                        }
                    }

                    val expectedSize = (seg.endByte - seg.startByte) + 1L
                    val done = segBytes >= expectedSize
                    seg = seg.copy(downloadedBytes = segBytes, completed = done)
                    database.updateSegmentProgress(seg.id, segBytes, done)
                    if (!done) {
                        throw IOException("Segment ${seg.segmentIndex} ended early")
                    }
                }
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                attempt++
                if (attempt > maxRetries) throw e
                delay(attempt * 1500L)
            }
        }
    }

    private suspend fun downloadSingleStream(task: DownloadTask, tempFile: File) {
        val request = buildRequest(task.finalUrl, task).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Server returned HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty response body")
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            var prevBytes = 0L
            var prevTime = System.currentTimeMillis()

            tempFile.outputStream().use { output ->
                body.byteStream().use { input ->
                    while (coroutineContextActive()) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - prevTime >= 500L) {
                            val speed = ((downloaded - prevBytes) * 1000L) / (now - prevTime).coerceAtLeast(1L)
                            prevBytes = downloaded
                            prevTime = now
                            val current = database.getTask(task.id) ?: continue
                            val updated = current.copy(
                                downloadedBytes = downloaded,
                                speedBytesPerSec = speed,
                                status = DownloadStatus.DOWNLOADING
                            )
                            database.updateTask(updated)
                            updateInMemoryTask(updated)
                        }
                    }
                }
            }
            val current = database.getTask(task.id) ?: return
            database.updateTask(current.copy(downloadedBytes = downloaded, totalBytes = downloaded))
        }
    }

    private fun buildRequest(url: String, task: DownloadTask): Request.Builder {
        val builder = Request.Builder().url(url)
        val ua = task.userAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        builder.header("User-Agent", ua)
        if (!task.referer.isNullOrBlank()) {
            builder.header("Referer", task.referer)
        }
        if (!task.cookie.isNullOrBlank()) {
            builder.header("Cookie", task.cookie)
        }
        return builder
    }

    private fun exportToDownloads(tempFile: File, fileName: String, mimeType: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SwiftDL")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to create MediaStore entry")

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IOException("Failed to open output stream")

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri.toString()
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SwiftDL"
            ).apply { mkdirs() }
            var dest = File(downloadsDir, fileName)
            var counter = 1
            val base = fileName.substringBeforeLast('.', fileName)
            val ext = fileName.substringAfterLast('.', "")
            while (dest.exists()) {
                val numbered = if (ext.isNotEmpty()) "${base}_$counter.$ext" else "${base}_$counter"
                dest = File(downloadsDir, numbered)
                counter++
            }
            FileInputStream(tempFile).use { input ->
                dest.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            return dest.absolutePath
        }
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private suspend fun coroutineContextActive(): Boolean =
        kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive == true

    private fun updateTaskState(task: DownloadTask) {
        database.updateTask(task)
        updateInMemoryTask(task)
    }

    private fun updateInMemoryTask(updated: DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.id == updated.id) updated else it }
    }

    fun reloadTasks() {
        _tasks.value = database.getAllTasks()
    }
}
