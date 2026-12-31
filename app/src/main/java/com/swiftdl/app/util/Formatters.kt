package com.swiftdl.app.util

import android.net.Uri
import android.webkit.MimeTypeMap
import java.util.Locale

object Formatters {

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "--"
        if (seconds < 60L) return "${seconds}s"
        val mins = seconds / 60L
        val secs = seconds % 60L
        if (mins < 60L) return "${mins}m ${secs}s"
        val hrs = mins / 60L
        val remMins = mins % 60L
        return "${hrs}h ${remMins}m"
    }

    fun extractFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        if (!contentDisposition.isNullOrBlank()) {
            val utf8Match = Regex("filename\\*=UTF-8''([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (utf8Match != null) {
                val decoded = Uri.decode(utf8Match.groupValues[1]).trim('"', ' ')
                if (decoded.isNotBlank()) return sanitizeFileName(decoded)
            }
            val stdMatch = Regex("filename=\"?([^\";\\r\\n]+)\"?", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (stdMatch != null) {
                val raw = stdMatch.groupValues[1].trim('"', ' ')
                if (raw.isNotBlank()) return sanitizeFileName(raw)
            }
        }

        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val lastSegment = uri?.lastPathSegment?.substringBefore('?')?.trim()
        if (!lastSegment.isNullOrBlank() && lastSegment.contains('.')) {
            return sanitizeFileName(lastSegment)
        }

        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.let { ".$it" } ?: ".bin"
        val base = if (!lastSegment.isNullOrBlank()) lastSegment else "download_${System.currentTimeMillis()}"
        return sanitizeFileName("$base$ext")
    }

    fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(180).ifBlank {
            "download_${System.currentTimeMillis()}.bin"
        }
    }

    private val GENERIC_BASE_NAMES = setOf(
        "movie", "video", "stream", "playback", "videoplayback", "index",
        "file", "download", "media", "watch", "play", "master", "clip", "source",
        "main", "get", "dl", "link", "view", "cdn", "player", "hd", "sd", "fhd",
        "360p", "480p", "720p", "1080p", "2160p"
    )

    fun isGenericFileName(fileName: String): Boolean {
        val base = fileName.substringBeforeLast('.').trim().lowercase()
        if (base.isBlank() || base.startsWith("download_")) return true
        if (base in GENERIC_BASE_NAMES) return true
        if (base.all { it.isDigit() } && base.length <= 8) return true
        return false
    }

    fun cleanPageTitle(title: String?): String? {
        if (title.isNullOrBlank()) return null
        val domainRegex = Regex("\\b[a-z0-9-]+\\.(com|net|org|xyz|info|club|bd|tv|me|io|cc|co|site|online|top|in|pk)\\b", RegexOption.IGNORE_CASE)
        val parts = title.trim()
            .split(Regex("\\s+[\\-|–—|]\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() && !domainRegex.containsMatchIn(it) }

        var cleaned = if (parts.isNotEmpty()) {
            parts.maxByOrNull { it.length } ?: parts.first()
        } else {
            title.trim()
        }
        cleaned = cleaned.replace(Regex("^(Watch|Download|Stream)\\s+", RegexOption.IGNORE_CASE), "").trim()
        return cleaned.takeIf { it.length >= 2 }?.let { sanitizeFileName(it) }
    }

    fun resolvePreferredFileName(rawFileName: String, pageTitle: String?): String {
        if (!isGenericFileName(rawFileName)) return sanitizeFileName(rawFileName)
        val titleBase = cleanPageTitle(pageTitle) ?: return sanitizeFileName(rawFileName)
        val ext = rawFileName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 6 } ?: "mp4"
        return sanitizeFileName("$titleBase.$ext")
    }
}
