package com.example.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationCommandInterpreterTest {
    @Test fun understandsVietnameseInOneForm() {
        val actual = GenerationCommandInterpreter.parse("Tạo poster rừng 1024x768, 4 bước, CFG 1.0")
        assertEquals(1024, actual.width)
        assertEquals(768, actual.height)
        assertEquals(4, actual.steps)
        assertEquals(1.0f, actual.cfg!!, 0.001f)
    }
    @Test fun readsEnglishAndChinese() {
        assertEquals(25, GenerationCommandInterpreter.parse("Generate image steps: 25").steps)
        assertEquals(8, GenerationCommandInterpreter.parse("请设置步数8").steps)
    }
    @Test fun doesNotConfuseCountsOrCodesWithSteps() {
        assertNull(GenerationCommandInterpreter.parse("3 người và mã 53AWW").steps)
        assertNull(GenerationCommandInterpreter.parse("1:1, 16:9").width)
    }
    @Test fun fourKNeedsExplicitBackendValidation() {
        assertTrue(GenerationCommandInterpreter.parse("xuất ảnh 4K").requested4K)
        assertFalse(GenerationCommandInterpreter.parse("tạo ảnh mèo").hasParameters)
    }
}
