package com.example.ui

import java.util.Locale

/** Shared UI copy for dynamically selected language. Exact strings are user-facing, not AI translations. */
fun uiCopy(language: String, vi: String, en: String, zh: String, pt: String = en): String {
    val tag = when (language) {
        "English", "en" -> "en"
        "简体中文", "zh-CN", "zh" -> "zh"
        "Português (Brasil)", "Português", "pt-BR", "pt" -> "pt"
        "Tiếng Việt", "vi" -> "vi"
        else -> Locale.getDefault().language
    }
    return when (tag) {
        "en" -> en
        "zh" -> zh
        "pt" -> pt
        else -> vi
    }
}

