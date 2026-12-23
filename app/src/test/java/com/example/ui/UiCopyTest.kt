package com.example.ui

import androidx.compose.ui.graphics.Color
import com.example.datalocal.ThemeModePreference
import com.example.datalocal.UserAppSettings
import com.example.ui.theme.MyAiBackgroundIvory
import com.example.ui.theme.MyAiBorderWarm
import com.example.ui.theme.MyAiChampagneGold
import com.example.ui.theme.MyAiError
import com.example.ui.theme.MyAiGoldDeep
import com.example.ui.theme.MyAiGoldTint
import com.example.ui.theme.MyAiScrim
import com.example.ui.theme.MyAiSuccess
import com.example.ui.theme.MyAiSurfaceSubtle
import com.example.ui.theme.MyAiSurfaceWhite
import com.example.ui.theme.MyAiTextMuted
import com.example.ui.theme.MyAiTextPrimary
import com.example.ui.theme.MyAiTextSecondary
import com.example.ui.theme.MyAiWarning
import org.junit.Assert.assertEquals
import org.junit.Test

class UiCopyTest {
    @Test fun translatesAllThreeExplicitLanguages() {
        assertEquals("Nhắn My AI…", uiCopy("Tiếng Việt", "Nhắn My AI…", "Message My AI…", "向 My AI 发送消息…"))
        assertEquals("Message My AI…", uiCopy("English", "Nhắn My AI…", "Message My AI…", "向 My AI 发送消息…"))
        assertEquals("向 My AI 发送消息…", uiCopy("简体中文", "Nhắn My AI…", "Message My AI…", "向 My AI 发送消息…"))
        assertEquals("Settings", uiCopy("en", "Cài đặt", "Settings", "设置"))
        assertEquals("设置", uiCopy("zh-CN", "Cài đặt", "Settings", "设置"))
    }

    @Test fun verifiesNeutralWhiteGrayBlackDesignTokensAndDefaultLightTheme() {
        assertEquals(Color(0xFFFFFFFF), MyAiBackgroundIvory)
        assertEquals(Color(0xFFFFFFFF), MyAiSurfaceWhite)
        assertEquals(Color(0xFFF7F7F8), MyAiSurfaceSubtle)
        assertEquals(Color(0xFF202123), MyAiTextPrimary)
        assertEquals(Color(0xFF343541), MyAiTextSecondary)
        assertEquals(Color(0xFF8E8E93), MyAiTextMuted)
        assertEquals(Color(0xFF555555), MyAiChampagneGold)
        assertEquals(Color(0xFF343541), MyAiGoldDeep)
        assertEquals(Color(0xFFF0F0F0), MyAiGoldTint)
        assertEquals(Color(0xFFE5E5E5), MyAiBorderWarm)
        assertEquals(Color(0xFF237653), MyAiSuccess)
        assertEquals(Color(0xFF9B6819), MyAiWarning)
        assertEquals(Color(0xFFB64040), MyAiError)
        assertEquals(Color(0x59000000), MyAiScrim)
        assertEquals(ThemeModePreference.LIGHT, UserAppSettings().themeMode)
        assertEquals(
            setOf(ThemeModePreference.LIGHT, ThemeModePreference.DARK, ThemeModePreference.SYSTEM),
            ThemeModePreference.entries.toSet()
        )
    }
}

