package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.components.MyAiEmptyStateCard
import com.example.ui.components.MyAiTopBar
import com.example.ui.theme.myAiAccentColor()
import com.example.ui.theme.myAiAccentColor
import com.example.ui.uiCopy

/** Explicitly honest feature pages: the application has no scheduler or plugin installer yet. */
@Composable
fun MyAiFeatureStatusScreen(
    language: String,
    scheduled: Boolean,
    onOpenDrawer: () -> Unit,
    onGoBack: () -> Unit,
    onGoSettings: () -> Unit
) {
    BackHandler(onBack = onGoBack)
    val title = if (scheduled) uiCopy(language, "Đã lên lịch", "Scheduled", "已安排") else "Plugin"
    val icon = if (scheduled) Icons.Outlined.Schedule else Icons.Outlined.Extension
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MyAiTopBar(
            title = title,
            onOpenDrawer = onOpenDrawer
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            MyAiEmptyStateCard(
                title = if (scheduled) {
                    uiCopy(language, "Chưa tích hợp lịch tác vụ", "Scheduling is not available yet", "暂未集成任务安排")
                } else {
                    uiCopy(language, "Chưa hỗ trợ cài đặt plugin", "Plugin installation is not available yet", "暂不支持安装插件")
                },
                subtitle = if (scheduled) {
                    uiCopy(
                        language,
                        "My AI chưa có bộ lập lịch. Những tác vụ chưa được lưu hoặc chạy tự động.",
                        "My AI does not have a scheduler. No task has been scheduled automatically.",
                        "My AI 尚无任务调度功能，尚未自动安排任务。"
                    )
                } else {
                    uiCopy(
                        language,
                        "Các kết nối có sẵn được quản lý trong Cài đặt. Ứng dụng chưa có trình cài plugin.",
                        "Available connections can be managed in Settings. This app has no plugin installer.",
                        "可用连接可在设置中管理，应用尚无插件安装器。"
                    )
                },
                icon = icon,
                actions = if (!scheduled) {
                    {
                        OutlinedButton(
                            onClick = onGoSettings,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, myAiAccentColor())
                        ) {
                            Text(uiCopy(language, "Mở cài đặt", "Open Settings", "打开设置"))
                        }
                    }
                } else null
            )
        }
    }
}
