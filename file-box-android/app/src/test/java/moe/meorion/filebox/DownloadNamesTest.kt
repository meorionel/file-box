package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test

class DownloadNamesTest {
    @Test fun preservesReadableNamesAndReplacesPathCharacters() {
        assertEquals("中文 😀.txt", downloadFileName("中文 😀.txt"))
        assertEquals(".._outside_evil_.txt", downloadFileName("../outside\\evil\u0000.txt"))
        assertEquals("file", downloadFileName(".."))
        assertEquals("file", downloadFileName("  "))
    }

    @Test fun boundsUtf8LengthWithoutBreakingEmojiOrExtension() {
        val name = downloadFileName("中文😀".repeat(100) + ".png")
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= 220)
        assertTrue(name.endsWith(".png"))
        assertEquals(name, name.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8))
        assertEquals("报告 (2).pdf", numberedDownloadName("报告.pdf", 2))
        assertEquals("README (1)", numberedDownloadName("README", 1))
    }
}
