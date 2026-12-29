package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test

class ChatFilesTest {
    private fun file(name: String, mime: String) = FileEntry("file", name, 10, mime)

    @Test fun previewUsesBothMimeAndExtension() {
        assertEquals(PreviewKind.Text, previewKind(file("index.TSX", "application/octet-stream")))
        assertEquals(PreviewKind.Text, previewKind(file("document", "text/plain;charset=utf-8")))
        assertEquals(PreviewKind.Text, previewKind(file("config", "application/json")))
        assertEquals(PreviewKind.Image, previewKind(file("photo.JPEG", "application/octet-stream")))
        assertEquals(PreviewKind.Image, previewKind(file("photo", "image/webp")))
        listOf("pdf" to "application/pdf", "zip" to "application/zip", "mp4" to "video/mp4", "mp3" to "audio/mpeg")
            .forEach { (extension, mime) -> assertEquals(PreviewKind.External, previewKind(file("file.$extension", mime))) }
    }

    @Test fun timestampsUseStrictFiveMinuteGap() {
        assertTrue(showChatTime(10_000, null))
        assertFalse(showChatTime(0, null))
        assertFalse(showChatTime(310_000, 10_000))
        assertTrue(showChatTime(310_001, 10_000))
        assertFalse(showChatTime(10_000, 10_000))
    }

    @Test fun remoteDatesAcceptBothTimestampFormatsAndInvalidInput() {
        val millis = serverTimestamp("2026-12-28T11:00:00.000Z")
        assertTrue(millis > 0)
        assertEquals(millis, serverTimestamp("2026-12-28T11:00:00Z"))
        assertEquals(millis, serverTimestamp("2026-12-28T12:00:00+01"))
        assertEquals(0L, serverTimestamp("not-a-date"))
    }

    @Test fun deviceNamesKeepModelAndHideDiscoveryId() {
        assertEquals("Pixel 9", deviceLabel("Filebox-Pixel 9-12345678-1234-1234-1234-123456789abc"))
        assertEquals("局域网设备", deviceLabel("Filebox-12345678-1234-1234-1234-123456789abc"))
        assertEquals("desktop", deviceLabel("Filebox-Web-desktop-12345678-1234-1234-1234-123456789abc"))
    }
}
