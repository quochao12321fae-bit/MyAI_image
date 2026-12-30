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
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.theme.MyAiErrorTint
import com.example.ui.theme.MyAiSuccessGreen
import com.example.ui.theme.MyAiSuccessTint
import com.example.ui.theme.MyAiSurfaceSubtle
import com.example.ui.theme.MyAiSurfaceWhite
import com.example.ui.theme.MyAiWarningAmber
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.ui.theme.MyAiWarningTint

/**
 * Brand wordmark with NO bitmap background.
 * The MY letters are white in dark mode, charcoal in light mode.
 * The chat header can tint the glyphs and their halo during generation.
 */
@Composable
fun MyAiBrandWordmark(
    modifier: Modifier = Modifier,
    description: String = "My AI",
    fontSize: TextUnit = 18.sp,
    color: Color? = null,
    illuminated: Boolean = false,
    onMyTap: (() -> Unit)? = null
) {
    val myColor = color ?: MaterialTheme.colorScheme.primary
    val base = androidx.compose.material3.LocalTextStyle.current
    val lettering = if (illuminated) base.copy(
        shadow = androidx.compose.ui.graphics.Shadow(
            color = Color.Black.copy(alpha = 0.48f),
            blurRadius = with(androidx.compose.ui.platform.LocalDensity.current) { 3.dp.toPx() }
        )
    ) else base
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
            style = lettering,
            maxLines = 1,
            modifier = if (onMyTap != null) Modifier.clickable { onMyTap() } else Modifier
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = "AI",
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = myColor,
            style = lettering,
            maxLines = 1
        )
    }
}

/**
 * Geometric 'M' Monogram badge in the White – Gray – Black design language.
 * Renders crisp vector paths at any Dp size (16dp to 96dp) without bitmap blur.
 */
@Composable
fun MyAiMonogramBadge(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    inverted: Boolean = false
) {
    val bgColor = if (inverted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface
    val borderColor = myAiAccentColor()
    val primaryStroke = if (inverted) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
    val neutralAccent = myAiAccentColor()
    val cornerRadius = (size.value * 0.28f).dp

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.68f))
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

            // Neutral diamond/apex detail above the center valley of M
            val diamondCenter = Offset(w * 0.50f, h * 0.22f)
            val r = (w * 0.11f).coerceAtLeast(2.0f)
            val diamondPath = Path().apply {
                moveTo(diamondCenter.x, diamondCenter.y - r)
                lineTo(diamondCenter.x + r * 0.85f, diamondCenter.y)
                lineTo(diamondCenter.x, diamondCenter.y + r)
                lineTo(diamondCenter.x - r * 0.85f, diamondCenter.y)
                close()
            }
            drawPath(path = diamondPath, color = neutralAccent)
        }
    }
}


@Composable
fun MyAiLineIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Icon(imageVector = icon, contentDescription = null, modifier = modifier, tint = tint)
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
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier
                        .size(48.dp)
                        .let { if (menuButtonTestTag != null) it.testTag(menuButtonTestTag) else it }
                ) {
                    MyAiLineIcon(MyAiIcons.Menu, modifier = Modifier.size(20.dp))
                }
                if (showMonogram) {
                    MyAiBrandWordmark(modifier = Modifier.size(width = 72.dp, height = 28.dp), fontSize = 17.sp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = actions
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = if (showMonogram) 124.dp else 60.dp, end = 12.dp, bottom = 7.dp)
                )
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/**
 * Segmented control for Direct vs AI Analysis mode in Chat and Settings.
 * Active segment uses the theme's neutral selected surface and primary border.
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
    val border = if (selected) BorderStroke(1.dp, myAiAccentColor()) else null
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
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
                        .background(myAiAccentColor())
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
        MyAiBadgeTone.GOLD_ACTIVE -> Triple(myAiSelectedContainerColor(), myAiAccentColor(), myAiAccentContentColor())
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
                        .background(if (tone == MyAiBadgeTone.GOLD_ACTIVE) myAiAccentColor() else MyAiSuccessGreen)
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
    selectedContainerColor = myAiSelectedContainerColor(),
    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
    selectedLeadingIconColor = myAiAccentContentColor()
)

@Composable
fun myAiFilterChipBorder(selected: Boolean, enabled: Boolean = true) = FilterChipDefaults.filterChipBorder(
    enabled = enabled,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outline,
    selectedBorderColor = myAiAccentColor(),
    borderWidth = 1.dp,
    selectedBorderWidth = 1.dp
)

@Composable
fun myAiSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.surface,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline
)

@Composable
fun myAiPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                    color = myAiSelectedContainerColor(),
                    border = BorderStroke(1.dp, myAiAccentColor()),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = myAiAccentContentColor(),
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
