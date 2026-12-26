package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.theme.myAiInputContainerColor
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.uiCopy
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.ui.theme.myAiSidebarColor
import com.example.viewmodel.MainDestination

/**
 * Neutral Minimal Left Drawer (White – Gray – Black).
 * Implements Section F of 01_FORM_THIET_KE_UI_UX_CHI_TIET_VI.md:
 * - Width min(320dp, 84% screen width)
 * - Header with MyAiMonogramBadge + "My AI" + 48dp Close button
 * - Primary CTA uses a restrained neutral selected surface and theme-aware border
 * - Unified outline navigation rows ("Thư viện", "Mô hình AI") with active gold indicator
 * - Search box (#F4F2ED subtle fill, 12dp radius, 1dp border, clear button)
 * - Scrollable "Gần đây" list with active conversation highlight
 * - Pinned bottom footer ("Lịch sử và bộ nhớ", "Cài đặt") that never gets clipped
 */
@Composable
fun MyAiMinimalDrawer(
    conversations: List<ConversationEntity>,
    activeConversationId: Long?,
    currentDestination: MainDestination,
    language: String,
    onClose: () -> Unit,
    onNewChat: () -> Unit,
    onGallery: () -> Unit,
    onExplore: () -> Unit,
    onUpscale: () -> Unit = onExplore,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onOpenConversation: (ConversationEntity) -> Unit,
    onTogglePinConversation: (ConversationEntity) -> Unit = {},
    onDeleteConversations: (Set<Long>) -> Unit = {}
) {
    MyAiMinimalDrawer(
        conversations = conversations,
        activeConversationId = activeConversationId,
        activeDestination = currentDestination,
        language = language,
        onClose = onClose,
        onNewChat = onNewChat,
        onSelectConversation = onOpenConversation,
        onTogglePinConversation = onTogglePinConversation,
        onDeleteConversations = onDeleteConversations,
        onNavigate = { destination ->
            when (destination) {
                MainDestination.GALLERY -> onGallery()
                MainDestination.MODELS -> onExplore()
                MainDestination.UPSCALERS -> onUpscale()
                MainDestination.HISTORY -> onHistory()
                MainDestination.SETTINGS -> onSettings()
                else -> Unit
            }
        }
    )
}

@Composable
fun MyAiMinimalDrawer(
    conversations: List<ConversationEntity>,
    activeConversationId: Long?,
    activeDestination: MainDestination,
    language: String,
    onClose: () -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (ConversationEntity) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onTogglePinConversation: (ConversationEntity) -> Unit = {},
    onDeleteConversations: (Set<Long>) -> Unit = {}
) {
    var search by rememberSaveable { mutableStateOf("") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedConversationIds by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val l: (String, String, String) -> String = { vi, en, zh -> uiCopy(language, vi, en, zh) }
    val recent = conversations.filter {
        search.isBlank() ||
            it.title.contains(search, ignoreCase = true) ||
            it.projectName.contains(search, ignoreCase = true)
    }.take(24)

    val selectedVisibleIds = selectedConversationIds.intersect(recent.map { it.id }.toSet())
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Xóa ${selectedVisibleIds.size} cuộc trò chuyện?") },
            text = {
                Text(
                    "Chỉ nội dung hội thoại và tin nhắn sẽ bị xóa. Ảnh đã tạo vẫn được giữ nguyên trong Thư viện; muốn xóa ảnh, hãy xóa riêng trong Thư viện."
                )
            },
            confirmButton = {
                Button(
                    enabled = selectedVisibleIds.isNotEmpty(),
                    onClick = {
                        onDeleteConversations(selectedVisibleIds)
                        selectedConversationIds = emptySet()
                        selectionMode = false
                        confirmDelete = false
                        onClose()
                    }
                ) { Text("Xóa hội thoại") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Hủy") }
            }
        )
    }

    ModalDrawerSheet(
        modifier = Modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth(0.84f),
        drawerContainerColor = myAiSidebarColor(),
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        drawerTonalElevation = 0.dp,
        drawerShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // 1. Brand Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MyAiBrandWordmark(modifier = Modifier.size(width = 76.dp, height = 30.dp), fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = l("Đóng menu", "Close menu", "关闭菜单"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(21.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            // 2. Primary Action: Trò chuyện mới (neutral selected surface and theme border)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = myAiSelectedContainerColor(),
                border = BorderStroke(1.dp, myAiAccentColor()),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        onNewChat()
                        onClose()
                    }
                    .testTag("drawer_new_chat")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = myAiAccentContentColor(), modifier = Modifier.size(21.dp))
                    Text(
                        text = l("Trò chuyện mới", "New chat", "新对话"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // 3. Primary Navigation Group (Thư viện, Mô hình AI)
            DrawerItem(
                icon = Icons.Outlined.PhotoLibrary,
                text = l("Thư viện", "Gallery", "图库"),
                selected = activeDestination == MainDestination.GALLERY,
                tag = "drawer_gallery"
            ) {
                onNavigate(MainDestination.GALLERY)
                onClose()
            }
            Spacer(Modifier.height(4.dp))
            DrawerItem(
                icon = Icons.Outlined.Memory,
                text = l("Mô hình AI", "AI models", "AI 模型"),
                selected = activeDestination == MainDestination.MODELS,
                tag = "drawer_models"
            ) {
                onNavigate(MainDestination.MODELS)
                onClose()
            }
            Spacer(Modifier.height(4.dp))
            DrawerItem(
                icon = Icons.Default.AutoFixHigh,
                text = l("Upscale ảnh", "Image Upscale", "图像放大"),
                selected = activeDestination == MainDestination.UPSCALERS,
                tag = "drawer_upscalers"
            ) {
                onNavigate(MainDestination.UPSCALERS)
                onClose()
            }

            Spacer(Modifier.height(12.dp))

            // 4. Search Input
            DrawerSearchField(
                value = search,
                onValueChange = { search = it },
                placeholder = l("Tìm cuộc trò chuyện", "Search chats", "搜索对话"),
                clearLabel = l("Xóa tìm kiếm", "Clear search", "清除搜索")
            )

            Spacer(Modifier.height(14.dp))

            // 5. Recent Conversations Header & Scrollable List
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectionMode) {
                        "${selectedConversationIds.intersect(recent.map { it.id }.toSet()).size} đã chọn"
                    } else {
                        l("Gần đây", "Recent", "最近")
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        selectionMode = !selectionMode
                        selectedConversationIds = emptySet()
                    },
                    modifier = Modifier.testTag("drawer_toggle_chat_selection")
                ) {
                    Text(
                        if (selectionMode) l("Hủy", "Cancel", "取消")
                        else l("Chọn", "Select", "选择"),
                        color = myAiAccentContentColor(),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (selectionMode) {
                val visibleIds = recent.map { it.id }.toSet()
                val selectedVisible = selectedConversationIds.intersect(visibleIds)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            selectedConversationIds = if (selectedVisible.size == visibleIds.size) {
                                selectedConversationIds - visibleIds
                            } else {
                                selectedConversationIds + visibleIds
                            }
                        },
                        enabled = recent.isNotEmpty(),
                        modifier = Modifier.testTag("drawer_select_all_chats")
                    ) {
                        Text(
                            if (selectedVisible.size == visibleIds.size && visibleIds.isNotEmpty()) {
                                l("Bỏ chọn tất cả", "Deselect all", "取消全选")
                            } else {
                                l("Chọn tất cả", "Select all", "全选")
                            },
                            color = myAiAccentContentColor()
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = selectedVisible.isNotEmpty(),
                        modifier = Modifier.testTag("drawer_delete_selected_chats")
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, tint = MyAiErrorRed)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            l("Xóa (${selectedVisible.size})", "Delete (${selectedVisible.size})", "删除 (${selectedVisible.size})"),
                            color = MyAiErrorRed
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f, fill = true)
                    .fillMaxWidth()
                    .testTag("drawer_recent_chats"),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (recent.isEmpty()) {
                    item {
                        Text(
                            text = if (search.isNotBlank()) {
                                l("Không tìm thấy cuộc trò chuyện phù hợp", "No matching conversations", "未找到匹配的对话")
                            } else {
                                l("Chưa có cuộc trò chuyện gần đây", "No recent conversations", "暂无最近对话")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                        )
                    }
                } else {
                    items(recent, key = { it.id }) { conv ->
                        val active = conv.id == activeConversationId && activeDestination == MainDestination.CHAT
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) myAiSelectedContainerColor() else Color.Transparent,
                            border = if (active) BorderStroke(1.dp, myAiAccentColor()) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (selectionMode) {
                                        selectedConversationIds = if (conv.id in selectedConversationIds) {
                                            selectedConversationIds - conv.id
                                        } else {
                                            selectedConversationIds + conv.id
                                        }
                                    } else {
                                        onSelectConversation(conv)
                                        onClose()
                                    }
                                }
                                .testTag("drawer_chat_${conv.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (selectionMode) {
                                    Icon(
                                        imageVector = if (conv.id in selectedConversationIds) {
                                            Icons.Default.CheckBox
                                        } else {
                                            Icons.Default.CheckBoxOutlineBlank
                                        },
                                        contentDescription = if (conv.id in selectedConversationIds) "Đã chọn" else "Chọn hội thoại",
                                        tint = if (conv.id in selectedConversationIds) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(if (active) 7.dp else 5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (active) myAiAccentColor()
                                                else MaterialTheme.colorScheme.outline
                                            )
                                    )
                                }
                                Text(
                                    text = conv.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!selectionMode) IconButton(
                                    onClick = { onTogglePinConversation(conv) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.PushPin,
                                        contentDescription = if (conv.isPinned) "Bỏ ghim" else "Ghim cuộc trò chuyện",
                                        tint = if (conv.isPinned) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Pinned Footer (Lịch sử và bộ nhớ, Cài đặt)
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            DrawerItem(
                icon = Icons.Outlined.History,
                text = l("Lịch sử và bộ nhớ", "History and memory", "历史与记忆"),
                selected = activeDestination == MainDestination.HISTORY,
                tag = "drawer_history"
            ) {
                onNavigate(MainDestination.HISTORY)
                onClose()
            }
            Spacer(Modifier.height(4.dp))
            DrawerItem(
                icon = Icons.Outlined.Settings,
                text = l("Cài đặt", "Settings", "设置"),
                selected = activeDestination == MainDestination.SETTINGS,
                tag = "drawer_settings"
            ) {
                onNavigate(MainDestination.SETTINGS)
                onClose()
            }
        }
    }
}

@Composable
private fun DrawerItem(
    icon: ImageVector,
    text: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) myAiSelectedContainerColor() else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, myAiAccentColor()) else null,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(myAiAccentColor())
                )
            }
            Icon(imageVector = icon, contentDescription = null, tint = if (selected) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DrawerSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    clearLabel: String
) {
    val hasQuery = value.isNotBlank()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = myAiInputContainerColor(),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasQuery) myAiAccentColor() else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .testTag("drawer_conversation_search"),
            decorationBox = { inner ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp), tint = if (hasQuery) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(modifier = Modifier.weight(1f)) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                    if (hasQuery) {
                        IconButton(
                            onClick = { onValueChange("") },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = clearLabel, modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        )
    }
}
