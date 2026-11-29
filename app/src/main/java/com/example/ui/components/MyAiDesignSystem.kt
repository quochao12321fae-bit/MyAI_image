package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.example.ui.theme.MyAiBorderWarm
import com.example.ui.theme.MyAiChampagneGold
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.theme.MyAiErrorTint
import com.example.ui.theme.MyAiGoldDeep
import com.example.ui.theme.MyAiGoldTint
import com.example.ui.theme.MyAiSuccessGreen
import com.example.ui.theme.MyAiSuccessTint
import com.example.ui.theme.MyAiSurfaceSubtle
import com.example.ui.theme.MyAiSurfaceWhite
import com.example.ui.theme.MyAiTextMuted
import com.example.ui.theme.MyAiTextPrimary
import com.example.ui.theme.MyAiTextSecondary
import com.example.ui.theme.MyAiWarningAmber
import com.example.ui.theme.MyAiWarningTint

/**
 * Brand wordmark with NO bitmap background.
 * The MY letters are white in dark mode, charcoal in light mode.
 * AI remains champagne-gold. Uses the application's chosen theme, not just
 * the phone's system dark-mode toggle.
 */
@Composable
fun MyAiBrandWordmark(
    modifier: Modifier = Modifier,
    description: String = "My AI",
    fontSize: TextUnit = 18.sp
) {
    val myColor = if (MaterialTheme.colorScheme.background.luminance() < 0.45f) {
        Color.White
    } else {
        MyAiTextPrimary
    }
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = "MY",
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            color = myColor,
            maxLines = 1
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = "AI",
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = MyAiChampagneGold,
            maxLines = 1
        )
    }
}

/**
 * Geometric 'M' Monogram badge in the White – Champagne Gold – Black design language.
 * Renders crisp vector paths at any Dp size (16dp to 96dp) without bitmap blur.
 */
@Composable
fun MyAiMonogramBadge(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    inverted: Boolean = false
) {
    val bgColor = if (inverted) MyAiTextPrimary else MaterialTheme.colorScheme.surface
    val borderColor = MyAiChampagneGold
    val primaryStroke = if (inverted) MyAiSurfaceWhite else MaterialTheme.colorScheme.onSurface
    val goldAccent = MyAiChampagneGold
    val cornerRadius = (size.value * 0.28f).dp

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.85f))
    ) {
        Canvas(modifier = Modifier.padding(size * 0.20f)) {
            val w = this.size.width
            val h = this.size.height
            val strokeW = (w * 0.135f).coerceAtLeast(2.2f)

            // Geometric M primary structure
            val mPath = Path().apply {
                moveTo(w * 0.12f, h * 0.84f)
                lineTo(w * 0.12f, h * 0.20f)
                lineTo(w * 0.50f, h * 0.62f)
                lineTo(w * 0.88f, h * 0.20f)
                lineTo(w * 0.88f, h * 0.84f)
            }
            drawPath(
                path = mPath,
                color = primaryStroke,
                style = Stroke(
                    width = strokeW,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // Champagne Gold diamond/apex accent above the center valley of M
            val diamondCenter = Offset(w * 0.50f, h * 0.22f)
            val r = (w * 0.11f).coerceAtLeast(2.0f)
            val diamondPath = Path().apply {
                moveTo(diamondCenter.x, diamondCenter.y - r)
                lineTo(diamondCenter.x + r * 0.85f, diamondCenter.y)
                lineTo(diamondCenter.x, diamondCenter.y + r)
                lineTo(diamondCenter.x - r * 0.85f, diamondCenter.y)
                close()
            }
            drawPath(path = diamondPath, color = goldAccent)
        }
    }
}

/**
 * Unified top bar across all My AI screens (58dp height, 1dp warm border, 48dp touch targets).
 */
@Composable
fun MyAiTopBar(
    title: String,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier,
    menuButtonTestTag: String? = null,
    showMonogram: Boolean = false,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier
                        .size(48.dp)
                        .let { if (menuButtonTestTag != null) it.testTag(menuButtonTestTag) else it }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = "Menu",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (showMonogram) {
                    MyAiBrandWordmark(modifier = Modifier.size(width = 72.dp, height = 28.dp), fontSize = 17.sp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.width(4.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = actions
                )
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/**
 * Segmented control for Direct vs AI Analysis mode in Chat and Settings.
 * Active segment uses Pure White (#FFFFFF) surface, Champagne Gold (#C6A365) 1dp border,
 * and a subtle Champagne Gold dot.
 */
@Composable
fun MyAiSegmentedMode(
    directSelected: Boolean,
    directLabel: String,
    analyzeLabel: String,
    enabled: Boolean,
    onSelectDirect: () -> Unit,
    onSelectAnalyze: () -> Unit,
    directTestTag: String,
    analyzeTestTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedPillOption(
                selected = directSelected,
                label = directLabel,
                enabled = enabled,
                onClick = onSelectDirect,
                testTag = directTestTag
            )
            SegmentedPillOption(
                selected = !directSelected,
                label = analyzeLabel,
                enabled = enabled,
                onClick = onSelectAnalyze,
                testTag = analyzeTestTag
            )
        }
    }
}

@Composable
private fun SegmentedPillOption(
    selected: Boolean,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bg = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent
    val border = if (selected) BorderStroke(1.dp, MyAiChampagneGold) else null
    val textColor = when {
        !enabled -> MyAiTextMuted
        selected -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = border,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MyAiChampagneGold)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor
            )
        }
    }
}

enum class MyAiBadgeTone {
    GOLD_ACTIVE,
    SUCCESS,
    WARNING,
    ERROR,
    NEUTRAL
}

@Composable
fun MyAiStatusBadge(
    text: String,
    tone: MyAiBadgeTone = MyAiBadgeTone.NEUTRAL,
    modifier: Modifier = Modifier
) {
    val (bg, border, fg) = when (tone) {
        MyAiBadgeTone.GOLD_ACTIVE -> Triple(MyAiGoldTint, MyAiChampagneGold, MyAiGoldDeep)
        MyAiBadgeTone.SUCCESS -> Triple(MyAiSuccessTint, MyAiSuccessGreen.copy(alpha = 0.45f), MyAiSuccessGreen)
        MyAiBadgeTone.WARNING -> Triple(MyAiWarningTint, MyAiWarningAmber.copy(alpha = 0.45f), MyAiWarningAmber)
        MyAiBadgeTone.ERROR -> Triple(MyAiErrorTint, MyAiErrorRed.copy(alpha = 0.45f), MyAiErrorRed)
        MyAiBadgeTone.NEUTRAL -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outline,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (tone == MyAiBadgeTone.GOLD_ACTIVE || tone == MyAiBadgeTone.SUCCESS) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (tone == MyAiBadgeTone.GOLD_ACTIVE) MyAiChampagneGold else MyAiSuccessGreen)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
fun MyAiSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

@Composable
fun myAiFilterChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceVariant,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MyAiGoldTint,
    selectedLabelColor = MyAiTextPrimary,
    selectedLeadingIconColor = MyAiGoldDeep
)

@Composable
fun myAiFilterChipBorder(selected: Boolean, enabled: Boolean = true) = FilterChipDefaults.filterChipBorder(
    enabled = enabled,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outline,
    selectedBorderColor = MyAiChampagneGold,
    borderWidth = 1.dp,
    selectedBorderWidth = 1.dp
)

@Composable
fun myAiSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MyAiSurfaceWhite,
    checkedTrackColor = MyAiTextPrimary,
    checkedBorderColor = MyAiChampagneGold,
    uncheckedThumbColor = MyAiTextSecondary,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline
)

@Composable
fun myAiPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    disabledContentColor = MyAiTextMuted
)

@Composable
fun MyAiEmptyStateCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actions: @Composable (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) {
                Surface(
                    shape = CircleShape,
                    color = MyAiGoldTint,
                    border = BorderStroke(1.dp, MyAiChampagneGold),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MyAiGoldDeep,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                MyAiMonogramBadge(size = 44.dp)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actions != null) {
                Spacer(Modifier.height(4.dp))
                actions()
            }
        }
    }
}
