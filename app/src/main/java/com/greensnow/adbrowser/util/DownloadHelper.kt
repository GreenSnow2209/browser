package com.greensnow.adbrowser.util

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object DownloadHelper {
    private val EXT_FILENAME_REGEX = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\r\n"]+)""", RegexOption.IGNORE_CASE)
    private val FILENAME_REGEX = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)

    fun supportsSystemDownloadManager(uri: String?): Boolean {
        val lower = uri?.trim()?.lowercase().orEmpty()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    private val COMMON_MIME_EXTENSIONS = mapOf(
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/vnd.android.package-archive" to "apk",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
        "video/mp4" to "mp4",
        "audio/mpeg" to "mp3",
        "text/plain" to "txt",
        "text/html" to "html",
        "application/json" to "json"
    )

    private fun extensionForMime(mimeType: String?): String? {
        val cleanMime = mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: return null
        COMMON_MIME_EXTENSIONS[cleanMime]?.let { return it }
        return try {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)?.takeIf { it.isNotBlank() }
        } catch (_: RuntimeException) {
            null
        }
    }

    fun resolveFileName(
        uri: String,
        contentDisposition: String?,
        mimeType: String?
    ): String {
        if (!contentDisposition.isNullOrBlank()) {
            val extMatch = EXT_FILENAME_REGEX.find(contentDisposition)
            val extRaw = extMatch?.groupValues?.getOrNull(1)?.trim()?.trim('"')
            if (!extRaw.isNullOrBlank()) {
                val decoded = try {
                    URLDecoder.decode(extRaw, StandardCharsets.UTF_8.name())
                } catch (_: Exception) {
                    extRaw
                }
                return sanitizeFileName(decoded)
            }
            val match = FILENAME_REGEX.find(contentDisposition)
            val raw = match?.groupValues?.getOrNull(1)?.trim()?.trim('"')
            if (!raw.isNullOrBlank()) {
                return sanitizeFileName(raw)
            }
        }

        val pathSegment = try {
            val path = URI(uri).path.orEmpty()
            path.substringAfterLast('/').trim()
        } catch (_: Exception) {
            ""
        }

        if (pathSegment.isNotBlank() && pathSegment.contains('.')) {
            return sanitizeFileName(pathSegment)
        }

        val ext = extensionForMime(mimeType)
        val base = pathSegment.takeIf { it.isNotBlank() && it != "get" && it != "download" } ?: "download"
        return sanitizeFileName(if (ext != null) "$base.$ext" else base)
    }

    private fun sanitizeFileName(name: String): String {
        return name
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace("..", "_")
            .trimStart('.')
            .trim()
            .ifBlank { "download" }
    }

    fun enqueueOrSave(context: Context, response: WebResponse): String? {
        val uri = response.uri
        val headers = response.headers
        val contentDisposition = headers.entries.firstOrNull {
            it.key.equals("Content-Disposition", ignoreCase = true)
        }?.value
        val contentType = headers.entries.firstOrNull {
            it.key.equals("Content-Type", ignoreCase = true)
        }?.value
        val cleanMime = contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
        val fileName = resolveFileName(uri, contentDisposition, contentType)

        if (supportsSystemDownloadManager(uri)) {
            try {
                response.body?.close()
            } catch (_: Exception) {
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(uri)).apply {
                setTitle(fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                if (cleanMime != null) {
                    setMimeType(cleanMime)
                }
            }
            dm.enqueue(request)
            return fileName
        }

        val body = response.body ?: return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, cleanMime ?: "application/octet-stream")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(itemUri)?.use { out ->
                    body.use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                fileName
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val outFile = File(dir, fileName)
                outFile.outputStream().use { out ->
                    body.use { input -> input.copyTo(out) }
                }
                fileName
            }
        } catch (_: Exception) {
            null
        }
    }
}
