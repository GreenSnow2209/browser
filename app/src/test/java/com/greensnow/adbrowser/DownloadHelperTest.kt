package com.greensnow.adbrowser

import com.greensnow.adbrowser.util.DownloadHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHelperTest {

    @Test
    fun `resolveFileName prefers Content-Disposition filename over url path`() {
        val name = DownloadHelper.resolveFileName(
            uri = "https://cdn.example.com/download?id=99",
            contentDisposition = "attachment; filename=\"bao-cao-2026.pdf\"",
            mimeType = "application/pdf"
        )
        assertEquals("bao-cao-2026.pdf", name)
    }

    @Test
    fun `resolveFileName decodes UTF-8 filename star and strips unsafe sequences`() {
        val name = DownloadHelper.resolveFileName(
            uri = "https://cdn.example.com/download",
            contentDisposition = "attachment; filename=\"fallback.pdf\"; filename*=UTF-8''b%C3%A1o%20c%C3%A1o.pdf",
            mimeType = "application/pdf"
        )
        assertEquals("báo cáo.pdf", name)

        val sanitized = DownloadHelper.resolveFileName(
            uri = "https://cdn.example.com/download",
            contentDisposition = "attachment; filename=\"..secret.txt\"",
            mimeType = "text/plain"
        )
        assertEquals("_secret.txt", sanitized)
    }

    @Test
    fun `resolveFileName falls back to sanitized url segment or mime extension`() {
        assertEquals(
            "archive.zip",
            DownloadHelper.resolveFileName(
                uri = "https://example.com/files/archive.zip?token=abc",
                contentDisposition = null,
                mimeType = "application/zip"
            )
        )
        assertEquals(
            "download.pdf",
            DownloadHelper.resolveFileName(
                uri = "https://example.com/get",
                contentDisposition = null,
                mimeType = "application/pdf"
            )
        )
    }

    @Test
    fun `supportsSystemDownloadManager only allows http and https`() {
        assertTrue(DownloadHelper.supportsSystemDownloadManager("https://example.com/file.apk"))
        assertTrue(DownloadHelper.supportsSystemDownloadManager("http://192.168.1.1/file.zip"))
        assertFalse(DownloadHelper.supportsSystemDownloadManager("blob:https://example.com/1234"))
        assertFalse(DownloadHelper.supportsSystemDownloadManager("data:text/plain,hello"))
    }
}
