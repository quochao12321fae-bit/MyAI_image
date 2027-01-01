package com.example.viewmodel

import org.junit.Assert.*
import org.junit.Test

class WordmarkTapsTest {
    @Test fun onlyFiveTapsInTwoSecondsOpen() {
        val taps = WordmarkTaps()
        repeat(4) { assertFalse(taps.tap(it * 300L)) }
        assertTrue(taps.tap(1200L))
        assertFalse(taps.tap(1300L))
        repeat(4) { assertFalse(taps.tap(3500L + it * 100L)) }
        taps.reset()
        assertFalse(taps.tap(3900L))
    }
}
