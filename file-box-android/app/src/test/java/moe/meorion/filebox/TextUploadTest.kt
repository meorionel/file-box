package moe.meorion.filebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TextUploadTest {
    @Test fun trimsNamesAndAddsDefaultExtension() {
        assertEquals("笔记.txt", textUploadName(" 笔记 "))
        assertEquals("笔记.md", textUploadName("笔记.md"))
    }

    @Test fun rejectsPathsControlsAndInvalidNames() {
        for (name in listOf("", " ", ".", "..", "../file", "a\\b", "a\nb", "a\u0000b", "a".repeat(513), "a".repeat(509))) {
            assertThrows(IllegalArgumentException::class.java) { textUploadName(name) }
        }
    }
}
