package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.datalocal.ConversationEntity
import com.example.datalocal.MemoryFactEntity
import com.example.datalocal.MemoryScope
import com.example.datalocal.ResearchRecordEntity
import com.example.datalocal.WorkspaceContextRuleEntity
import com.example.ui.components.MyAiEmptyStateCard
import com.example.ui.components.MyAiTopBar
import com.example.ui.components.myAiFilterChipBorder
import com.example.ui.components.myAiFilterChipColors
import com.example.ui.components.myAiPrimaryButtonColors
import com.example.ui.components.myAiSwitchColors
import com.example.ui.myaiString
import com.example.ui.theme.myAiAccentColor()
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.theme.myAiAccentContentColor()
import com.example.ui.theme.myAiSelectedContainerColor()
import com.example.ui.uiCopy
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryAndMemoryScreen(
    viewModel: MyAiViewModel,
    conversations: List<ConversationEntity>,
    workspaceRules: List<WorkspaceContextRuleEntity>,
    researchRecords: List<ResearchRecordEntity>,
    activeConversationId: Long?,
    onOpenDrawer: () -> Unit
) {
    var historySelectionMode by remember { mutableStateOf(false) }
    var selectedConversationIds by remember { mutableStateOf(setOf<Long>()) }
    var confirmHistoryDelete by remember { mutableStateOf(false) }
    var editingConversation by remember { mutableStateOf<ConversationEntity?>(null) }
    var conversationRenameDraft by remember { mutableStateOf("") }
    val preferences by viewModel.appSettings.collectAsStateWithLifecycle()
    val lang = preferences.appLanguage

    BackHandler {
        if (historySelectionMode) {
            historySelectionMode = false
            selectedConversationIds = emptySet()
        } else {
            viewModel.navigateTo(MainDestination.CHAT)
        }
    }

    if (confirmHistoryDelete) {
        val actualIds = selectedConversationIds.intersect(conversations.map { it.id }.toSet())
        AlertDialog(
            onDismissRequest = { confirmHistoryDelete = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(myaiString(R.string.history_delete_title, lang), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${myaiString(R.string.history_delete_body, lang)} (${actualIds.size})")
                    Text(
                        "Ảnh đã tạo sẽ vẫn được giữ trong Thư viện. Chỉ xóa ảnh khi bạn chủ động xóa tại Thư viện.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = actualIds.isNotEmpty(),
                    colors = myAiPrimaryButtonColors(),
                    onClick = {
                        viewModel.deleteConversations(actualIds)
                        selectedConversationIds = emptySet()
                        historySelectionMode = false
                        confirmHistoryDelete = false
                    }
                ) {
                    Text(myaiString(R.string.action_delete, lang))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmHistoryDelete = false }) {
                    Text(myaiString(R.string.action_cancel, lang))
                }
            }
        )
    }

    if (editingConversation != null) {
        val conversation = editingConversation!!
        AlertDialog(
            onDismissRequest = { editingConversation = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(myaiString(R.string.history_rename_title, lang), fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = conversationRenameDraft,
                    onValueChange = { conversationRenameDraft = it.take(100) },
                    label = { Text(myaiString(R.string.history_rename, lang)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    enabled = conversationRenameDraft.isNotBlank(),
                    colors = myAiPrimaryButtonColors(),
                    onClick = {
                        viewModel.renameConversation(conversation.id, conversationRenameDraft)
                        editingConversation = null
                    }
                ) {
                    Text(myaiString(R.string.history_rename, lang))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingConversation = null }) {
                    Text(myaiString(R.string.action_cancel, lang))
                }
            }
        )
    }

    val memoryFacts by viewModel.filteredMemoryFacts.collectAsStateWithLifecycle()
    val generationExperiences by viewModel.generationExperiences.collectAsStateWithLifecycle()
    val conversationSummaries by viewModel.conversationSummaries.collectAsStateWithLifecycle()
    val memorySearchQuery by viewModel.memorySearchQuery.collectAsStateWithLifecycle()
    val chatSearchHits by viewModel.chatMessageSearchResults.collectAsStateWithLifecycle()
    val llmDiagnostics by viewModel.llmDiagnostics.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var newRuleTitle by remember { mutableStateOf("") }
    var newRulePrompt by remember { mutableStateOf("") }
    var newRuleNegative by remember { mutableStateOf("") }
    var newProjectName by remember { mutableStateOf("Dự án Chân dung") }

    var newFactText by remember { mutableStateOf("") }
    var newFactCategory by remember { mutableStateOf("Sở thích") }
    var newFactScope by remember { mutableStateOf(MemoryScope.PERSONAL) }
    var newFactImportance by remember { mutableIntStateOf(3) }
    var editingFact by remember { mutableStateOf<MemoryFactEntity?>(null) }

    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MyAiTopBar(
            title = uiCopy(lang, "Lịch sử và bộ nhớ", "History & memory", "历史与记忆"),
            onOpenDrawer = onOpenDrawer,
            actions = {
                OutlinedButton(
                    onClick = { viewModel.exportWorkspaceBackup() },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, myAiAccentColor()),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text(
                        text = uiCopy(lang, "Sao lưu", "Backup", "备份"),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = myAiAccentContentColor()
                    )
                }
            }
        )

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        Triple(0, "Hội thoại (${conversations.size})", "history_tab_conversations"),
                        Triple(1, "Bộ nhớ AI (${memoryFacts.size})", "history_tab_ai_memory"),
                        Triple(2, "Phong cách (${workspaceRules.size})", "history_tab_rules"),
                        Triple(3, "Nhật ký Research (${researchRecords.size})", "history_tab_research"),
                        Triple(4, "Kinh nghiệm (${generationExperiences.size})", "history_tab_experiences")
                    )
                    tabs.forEach { (idx, labelText, tag) ->
                        val isSelected = selectedTab == idx
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedTab = idx },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = isSelected),
                            label = {
                                Text(
                                    text = labelText,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag(tag)
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
            }
        }

        when (selectedTab) {
            0 -> {
                val summaryMap = remember(conversationSummaries) {
                    conversationSummaries.associateBy { it.conversationId }
                }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (historySelectionMode) {
                                    "${selectedConversationIds.size} ${myaiString(R.string.history_count, lang)}"
                                } else {
                                    "${conversations.size} ${myaiString(R.string.history_count, lang)}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = {
                                historySelectionMode = !historySelectionMode
                                selectedConversationIds = emptySet()
                            }) {
                                Text(
                                    text = if (historySelectionMode) {
                                        myaiString(R.string.action_cancel, lang)
                                    } else {
                                        myaiString(R.string.history_select, lang)
                                    },
                                    color = myAiAccentContentColor(),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (historySelectionMode) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    selectedConversationIds = if (conversations.all { it.id in selectedConversationIds }) {
                                        emptySet()
                                    } else {
                                        conversations.map { it.id }.toSet()
                                    }
                                }) {
                                    Text(
                                        if (conversations.all { it.id in selectedConversationIds }) {
                                            myaiString(R.string.gallery_deselect_all, lang)
                                        } else {
                                            myaiString(R.string.gallery_select_all, lang)
                                        },
                                        color = myAiAccentContentColor()
                                    )
                                }
                                TextButton(
                                    enabled = selectedConversationIds.isNotEmpty(),
                                    onClick = { confirmHistoryDelete = true }
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MyAiErrorRed)
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_delete, lang), color = MyAiErrorRed)
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Tạo Không gian Dự án / Hội thoại mới",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    TextButton(onClick = { viewModel.summarizeActiveConversation() }) {
                                        Text("Tóm tắt phiên hiện tại", color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newProjectName,
                                        onValueChange = { newProjectName = it },
                                        label = { Text("Tên dự án") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            focusedBorderColor = myAiAccentColor(),
                                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            viewModel.startNewConversation(newProjectName.ifBlank { "Workspace Chung" })
                                        },
                                        colors = myAiPrimaryButtonColors(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Tạo")
                                    }
                                }
                            }
                        }
                    }

                    items(conversations, key = { it.id }) { conv ->
                        val isCurrent = conv.id == activeConversationId
                        val summary = summaryMap[conv.id]
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surface
                            ),
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (historySelectionMode) {
                                        selectedConversationIds = if (conv.id in selectedConversationIds) {
                                            selectedConversationIds - conv.id
                                        } else {
                                            selectedConversationIds + conv.id
                                        }
                                    } else {
                                        viewModel.openConversation(conv)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (historySelectionMode) {
                                    Icon(
                                        imageVector = if (conv.id in selectedConversationIds) {
                                            Icons.Default.CheckBox
                                        } else {
                                            Icons.Default.CheckBoxOutlineBlank
                                        },
                                        contentDescription = if (conv.id in selectedConversationIds) "Selected" else "Not selected",
                                        tint = if (conv.id in selectedConversationIds) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isCurrent) Icons.Default.FolderSpecial else Icons.Outlined.History,
                                            contentDescription = null,
                                            tint = if (isCurrent) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = conv.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Dự án: ${conv.projectName} • Model gần nhất: ${conv.lastActiveModelId}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (summary != null && summary.summaryText.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Tóm tắt: ${summary.summaryText}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "Cập nhật: ${dateFormatter.format(Date(conv.updatedAt))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!historySelectionMode) {
                                    IconButton(
                                        onClick = { viewModel.toggleConversationPin(conv) },
                                        modifier = Modifier.testTag("history_pin_${conv.id}")
                                    ) {
                                        Icon(
                                            Icons.Outlined.PushPin,
                                            contentDescription = if (conv.isPinned) "Bỏ ghim" else "Ghim cuộc trò chuyện",
                                            tint = if (conv.isPinned) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = {
                                        conversationRenameDraft = conv.title
                                        editingConversation = conv
                                    }) {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = myaiString(R.string.history_rename, lang),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = {
                                        selectedConversationIds = setOf(conv.id)
                                        confirmHistoryDelete = true
                                    }) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = myaiString(R.string.action_delete, lang),
                                            tint = MyAiErrorRed
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Kiến trúc Local LLM & Bộ nhớ RAG",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Trạng thái Local LLM: ${llmDiagnostics.status.labelVi}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = myAiAccentContentColor()
                                )
                                Text(
                                    text = llmDiagnostics.statusDetailVi,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                OutlinedTextField(
                                    value = memorySearchQuery,
                                    onValueChange = { viewModel.setMemorySearchQuery(it) },
                                    label = { Text("Tìm kiếm toàn văn (Bộ nhớ & Lịch sử Chat)") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        focusedBorderColor = myAiAccentColor(),
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("memory_search_input")
                                )
                                if (memorySearchQuery.isNotBlank() && chatSearchHits.isNotEmpty()) {
                                    Text(
                                        text = "Tìm thấy ${chatSearchHits.size} tin nhắn khớp từ khóa trong lịch sử:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    chatSearchHits.take(4).forEach { msg ->
                                        Text(
                                            text = "• ${msg.promptText.take(100)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Thêm Sự kiện Bộ nhớ AI (Memory Fact)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                OutlinedTextField(
                                    value = newFactText,
                                    onValueChange = { newFactText = it },
                                    label = { Text("Nội dung cần nhớ (VD: Ưu tiên tông màu đen trắng tối giản)") },
                                    maxLines = 3,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        focusedBorderColor = myAiAccentColor(),
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("new_memory_fact_input")
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MemoryScope.entries.forEach { scopeOption ->
                                        val selected = newFactScope == scopeOption
                                        FilterChip(
                                            selected = selected,
                                            onClick = { newFactScope = scopeOption },
                                            colors = myAiFilterChipColors(),
                                            border = myAiFilterChipBorder(selected = selected),
                                            label = { Text(scopeOption.labelVi) }
                                        )
                                    }
                                    listOf(1, 3, 5).forEach { score ->
                                        val selected = newFactImportance == score
                                        FilterChip(
                                            selected = selected,
                                            onClick = { newFactImportance = score },
                                            colors = myAiFilterChipColors(),
                                            border = myAiFilterChipBorder(selected = selected),
                                            label = { Text("Độ ưu tiên $score/5") }
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        viewModel.addMemoryFact(
                                            factText = newFactText,
                                            category = newFactCategory,
                                            scope = newFactScope,
                                            projectName = newProjectName.ifBlank { "Workspace Chung" },
                                            importanceScore = newFactImportance
                                        )
                                        newFactText = ""
                                    },
                                    colors = myAiPrimaryButtonColors(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .testTag("save_memory_fact_button")
                                ) {
                                    Text("Lưu vào Bộ nhớ RAG")
                                }
                            }
                        }
                    }

                    items(memoryFacts, key = { it.id }) { fact ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (fact.isForgotten) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "[${fact.scope}] ${fact.category} • Ưu tiên ${fact.importanceScore}/5",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = myAiAccentContentColor(),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (fact.isForgotten) {
                                        Text(
                                            text = "ĐÃ ĐÁNH DẤU QUÊN",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                Text(
                                    text = fact.factText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Nguồn: ${fact.sourceReferenceLabel} • Dự án: ${fact.projectName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(onClick = { editingFact = fact }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Sửa ghi nhớ")
                                    }
                                    IconButton(
                                        onClick = { viewModel.toggleMemoryFactForgotten(fact) },
                                        modifier = Modifier.testTag("forget_memory_fact_${fact.id}")
                                    ) {
                                        Icon(Icons.Outlined.VisibilityOff, contentDescription = "Đánh dấu quên / Khôi phục")
                                    }
                                    IconButton(
                                        onClick = { viewModel.deleteMemoryFact(fact.id) },
                                        modifier = Modifier.testTag("delete_memory_fact_${fact.id}")
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Xóa ghi nhớ", tint = MyAiErrorRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Thêm Phong cách / Quy tắc Ngữ cảnh Dùng chung",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Các quy tắc đang bật sẽ tự động đồng hành khi bạn chuyển đổi giữa FLUX.2 Klein 4B, CyberRealistic XL v10.0 và Local Dream SD 1.5.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = newRuleTitle,
                                    onValueChange = { newRuleTitle = it },
                                    label = { Text("Tên phong cách / quy tắc (VD: Ánh sáng Phim Noir)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = newRulePrompt,
                                    onValueChange = { newRulePrompt = it },
                                    label = { Text("Từ khóa bổ sung vào Prompt") },
                                    maxLines = 2,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = newRuleNegative,
                                    onValueChange = { newRuleNegative = it },
                                    label = { Text("Negative Prompt bổ sung (nếu model hỗ trợ)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        viewModel.addWorkspaceRule(
                                            title = newRuleTitle,
                                            promptAddition = newRulePrompt,
                                            negativeAddition = newRuleNegative,
                                            category = "Phong cách"
                                        )
                                        newRuleTitle = ""
                                        newRulePrompt = ""
                                        newRuleNegative = ""
                                    },
                                    colors = myAiPrimaryButtonColors(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("Lưu vào Shared Memory")
                                }
                            }
                        }
                    }

                    items(workspaceRules, key = { it.id }) { rule ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${rule.title} (${rule.category})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "+ Prompt: ${rule.promptAddition}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (rule.negativeAddition.isNotBlank()) {
                                        Text(
                                            text = "- Negative: ${rule.negativeAddition}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(
                                        checked = rule.isActiveInWorkspace,
                                        onCheckedChange = { viewModel.toggleWorkspaceRule(rule) },
                                        colors = myAiSwitchColors()
                                    )
                                    IconButton(onClick = { viewModel.deleteWorkspaceRule(rule.id) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Xóa quy tắc", tint = MyAiErrorRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (researchRecords.isEmpty()) {
                        item {
                            MyAiEmptyStateCard(
                                title = "Nhật ký Research trực tuyến",
                                subtitle = "Chưa có lịch sử tra cứu Research trực tuyến. Bạn có thể bật nút Internet ở màn hình Chat để xác minh thông tin kiến trúc, máy ảnh, trang phục hoặc bối cảnh lịch sử."
                            )
                        }
                    } else {
                        items(researchRecords, key = { it.id }) { rec ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "Chủ đề: ${rec.query}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Prompt tổng hợp: ${rec.synthesizedPrompt}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Nguồn trích dẫn:\n${rec.citationsText}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.updatePrompt(rec.synthesizedPrompt)
                                            viewModel.navigateTo(MainDestination.CHAT)
                                        },
                                        border = BorderStroke(1.dp, myAiAccentColor()),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text("Sử dụng lại Prompt này")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            4 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = "Bộ nhớ Kinh nghiệm Tạo ảnh Cục bộ (Room v3)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Lưu lại cấu hình model, thông số, trạng thái kiểm tra (PASS/FAIL/UNKNOWN) và đánh giá thực tế trên thiết bị.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = preferences.enableExperienceMemory,
                                        onCheckedChange = { viewModel.setEnableExperienceMemory(it) },
                                        colors = myAiSwitchColors(),
                                        modifier = Modifier.testTag("history_experience_memory_switch")
                                    )
                                }
                                if (generationExperiences.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { viewModel.clearAllExperienceRecords() },
                                            modifier = Modifier.testTag("clear_all_experiences_button")
                                        ) {
                                            Text("Xóa toàn bộ kinh nghiệm", color = MyAiErrorRed)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (generationExperiences.isEmpty()) {
                        item {
                            MyAiEmptyStateCard(
                                title = "Chưa có bản ghi kinh nghiệm tạo ảnh",
                                subtitle = "Khi bạn tạo ảnh và đánh giá (Đúng / Chưa đúng), kinh nghiệm sẽ được lưu tại đây để tái sử dụng thông số tối ưu."
                            )
                        }
                    } else {
                        items(generationExperiences, key = { it.id }) { exp ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${exp.modelDisplayName} (${exp.backendUsed}) • Kiểm tra: ${exp.evaluatorStatus}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = myAiAccentContentColor()
                                        )
                                        val ratingText = when {
                                            exp.userRating > 0 -> "Đánh giá: Đúng (+1)"
                                            exp.userRating < 0 -> "Đánh giá: Chưa đúng (-1)"
                                            else -> "Chưa đánh giá"
                                        }
                                        Text(
                                            text = ratingText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = exp.finalApprovedPrompt,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${exp.width}×${exp.height} • ${exp.steps} steps • CFG ${exp.guidanceScale} • Thử lại: ${exp.retryCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.updatePrompt(exp.finalApprovedPrompt)
                                                viewModel.navigateTo(MainDestination.CHAT)
                                            },
                                            border = BorderStroke(1.dp, myAiAccentColor()),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("Áp dụng lại")
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        IconButton(
                                            onClick = { viewModel.deleteExperienceRecord(exp.id) },
                                            modifier = Modifier.testTag("delete_experience_${exp.id}")
                                        ) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Xóa bản ghi", tint = MyAiErrorRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val activeEdit = editingFact
    if (activeEdit != null) {
        var editText by remember(activeEdit.id) { mutableStateOf(activeEdit.factText) }
        var editCategory by remember(activeEdit.id) { mutableStateOf(activeEdit.category) }
        val editImportance by remember(activeEdit.id) { mutableIntStateOf(activeEdit.importanceScore) }
        AlertDialog(
            onDismissRequest = { editingFact = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Chỉnh sửa Sự kiện Bộ nhớ", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("Nội dung") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editCategory,
                        onValueChange = { editCategory = it },
                        label = { Text("Danh mục") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = myAiPrimaryButtonColors(),
                    onClick = {
                        viewModel.editMemoryFact(
                            factId = activeEdit.id,
                            updatedText = editText,
                            updatedCategory = editCategory,
                            updatedScope = runCatching { MemoryScope.valueOf(activeEdit.scope) }.getOrDefault(MemoryScope.PERSONAL),
                            updatedProjectName = activeEdit.projectName,
                            updatedImportance = editImportance
                        )
                        editingFact = null
                    }
                ) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFact = null }) {
                    Text("Hủy")
                }
            }
        )
    }
}
