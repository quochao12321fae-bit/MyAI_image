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

    @Test fun verifiesPremiumUiV2DesignTokensAndDefaultLightTheme() {
        assertEquals(Color(0xFFFAF9F6), MyAiBackgroundIvory)
        assertEquals(Color(0xFFFFFFFF), MyAiSurfaceWhite)
        assertEquals(Color(0xFFF4F2ED), MyAiSurfaceSubtle)
        assertEquals(Color(0xFF191919), MyAiTextPrimary)
        assertEquals(Color(0xFF66645F), MyAiTextSecondary)
        assertEquals(Color(0xFF89867F), MyAiTextMuted)
        assertEquals(Color(0xFFC6A365), MyAiChampagneGold)
        assertEquals(Color(0xFF715325), MyAiGoldDeep)
        assertEquals(Color(0xFFF5EEDF), MyAiGoldTint)
        assertEquals(Color(0xFFE8E5DE), MyAiBorderWarm)
        assertEquals(Color(0xFF237653), MyAiSuccess)
        assertEquals(Color(0xFF9B6819), MyAiWarning)
        assertEquals(Color(0xFFB64040), MyAiError)
        assertEquals(Color(0x591A1918), MyAiScrim)
        assertEquals(ThemeModePreference.LIGHT, UserAppSettings().themeMode)
    }
}

