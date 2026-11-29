package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.datalocal.ConversationEntity
import com.example.ui.uiCopy
import com.example.viewmodel.MainDestination

/** Human-readable navigation; real search, real conversation selection, settings fixed at bottom. */
@Composable
fun MyAiPremiumDrawer(
    conversations: List<ConversationEntity>,
    activeConversationId: Long?,
    currentDestination: MainDestination,
    language: String,
    onClose: () -> Unit,
    onNewChat: () -> Unit,
    onHistory: () -> Unit,
    onGallery: () -> Unit,
    onSettings: () -> Unit,
    onOpenConversation: (ConversationEntity) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(conversations, query) {
        val key = query.trim()
        if (key.isEmpty()) conversations else conversations.filter {
            it.title.contains(key, ignoreCase = true) || it.projectName.contains(key, ignoreCase = true)
        }
    }
    ModalDrawerSheet(
        modifier = Modifier.width(310.dp),
        drawerContainerColor = scheme.surface,
        drawerContentColor = scheme.onSurface
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(78.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(scheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("AI", color = scheme.onPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(12.dp))
                Text("My AI", style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close,
                        contentDescription = uiCopy(language,"Đóng menu","Close menu","关闭菜单"),
                        tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceVariant)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null,
                    tint = scheme.onSurfaceVariant, modifier = Modifier.size(21.dp))
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color=scheme.onSurface, fontSize=15.sp),
                    cursorBrush = SolidColor(scheme.onSurface),
                    modifier = Modifier.weight(1f).testTag("drawer_conversation_search"),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text(
                                uiCopy(language,"Tìm cuộc trò chuyện","Search chats","搜索对话"),
                                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                                maxLines = 1)
                            inner()
                        }
                    }
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick={query=""}, modifier=Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription=uiCopy(language,"Xóa tìm kiếm","Clear search","清除搜索"),
                            modifier=Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            MyAiDrawerRow(Icons.Default.AddComment,
                uiCopy(language,"Trò chuyện mới","New chat","新建对话"),
                "drawer_new_chat", false, onNewChat)
            MyAiDrawerRow(Icons.Default.PhotoLibrary,
                uiCopy(language,"Thư viện","Library","图库"),
                "drawer_gallery",currentDestination == MainDestination.GALLERY,onGallery)
            MyAiDrawerRow(Icons.Default.History,
                uiCopy(language,"Lịch sử","History","历史记录"),
                "drawer_history",currentDestination == MainDestination.HISTORY,onHistory)
            Spacer(Modifier.height(21.dp))
            HorizontalDivider(color=scheme.outlineVariant.copy(alpha=.52f))
            Spacer(Modifier.height(16.dp))
            Text(uiCopy(language,"Gần đây","Recent","最近对话"),
                style=MaterialTheme.typography.labelLarge.copy(fontSize=14.sp),
                color=scheme.onSurfaceVariant,modifier=Modifier.padding(start=12.dp,bottom=8.dp))
            LazyColumn(
                modifier=Modifier.fillMaxWidth().weight(1f).testTag("drawer_recent_chats"),
                verticalArrangement=Arrangement.spacedBy(4.dp)
            ) {
                if (visible.isEmpty()) {
                    item(key="empty") {
                        Text(if (query.isBlank()) uiCopy(language,"Chưa có cuộc trò chuyện","No conversations yet","暂无对话")
                             else uiCopy(language,"Không tìm thấy cuộc trò chuyện","No matching chats","没有找到相关对话"),
                             style=MaterialTheme.typography.bodyMedium,color=scheme.onSurfaceVariant,
                             modifier=Modifier.padding(12.dp))
                    }
                }
                items(visible,key={it.id}) { conversation ->
                    val selected = currentDestination == MainDestination.CHAT && conversation.id == activeConversationId
                    val title = when(conversation.title.trim()) {
                        "Hội thoại mới","New conversation" -> uiCopy(language,"Hội thoại mới","New conversation","新对话")
                        "","Phiên sáng tạo mới" -> uiCopy(language,"Cuộc trò chuyện mới","New conversation","新对话")
                        else -> conversation.title
                    }
                    Row(
                        modifier=Modifier.fillMaxWidth().height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) scheme.surfaceVariant else Color.Transparent)
                            .clickable { onOpenConversation(conversation) }
                            .padding(horizontal=12.dp)
                            .testTag("drawer_chat_${conversation.id}"),
                        verticalAlignment=Alignment.CenterVertically
                    ) {
                        Text(title,style=MaterialTheme.typography.bodyMedium,
                            fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(color=scheme.outlineVariant.copy(alpha=.52f))
            Spacer(Modifier.height(8.dp))
            MyAiDrawerRow(Icons.Default.Settings,
                uiCopy(language,"Cài đặt","Settings","设置"),
                "drawer_settings",currentDestination == MainDestination.SETTINGS,onSettings)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MyAiDrawerRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier=Modifier.fillMaxWidth().height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.surfaceVariant else Color.Transparent)
            .clickable(onClick=onClick)
            .padding(horizontal=12.dp).testTag(testTag),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon,contentDescription=null,tint=scheme.onSurface,modifier=Modifier.size(22.dp))
        Text(label,style=MaterialTheme.typography.bodyLarge.copy(fontSize=16.sp),
            fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Normal,
            color=scheme.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
