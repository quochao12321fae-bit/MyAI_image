package com.example.ui

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/** Resolve locale-specific resources without overriding the phone's global language. */
@Composable
fun myaiString(@StringRes resourceId: Int, selectedLanguage: String): String {
    val context = LocalContext.current
    // Subscribe to Android configuration changes for the "Follow system" setting.
    val configuration = LocalConfiguration.current
    val tag = when (selectedLanguage) {
        "Tiếng Việt", "vi" -> "vi"
        "简体中文", "zh-CN", "zh" -> "zh-CN"
        "Português (Brasil)", "Português", "pt-BR", "pt" -> "pt-BR"
        "English", "en" -> "en"
        else -> null
    }
    return if (tag == null) context.resources.getString(resourceId) else {
        val selectedConfiguration = Configuration(configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        context.createConfigurationContext(selectedConfiguration).resources.getString(resourceId)
    }
}

