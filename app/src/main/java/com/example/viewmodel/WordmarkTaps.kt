package com.example.viewmodel

internal class WordmarkTaps {
    private var first = 0L
    private var count = 0

    fun reset() { count = 0 }

    fun tap(now: Long): Boolean {
        if (count == 0 || now - first !in 0L..2_000L) {
            first = now
            count = 0
        }
        if (++count < 5) return false
        reset()
        return true
    }
}
