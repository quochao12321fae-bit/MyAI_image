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


/** Thin, consistent line icons for My AI's compact mobile controls. */
enum class MyAiLineIconType {
    MENU, CLOSE, EDIT, GALLERY, MODEL, SEARCH, HISTORY, SETTINGS, CHAT,
    PLUS, TUNE, SEND, STOP, DOWNLOAD, SHARE, COPY, REFRESH, UPSCALE,
    INFO, GLOBE, THUMBS_UP, THUMBS_DOWN, MAGIC
}

@Composable
fun MyAiLineIcon(
    type: MyAiLineIconType,
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = MaterialTheme.colorScheme.onSurface,
    strokeWidth: Dp = 1.55.dp
) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 24f
        val sw = strokeWidth.toPx()
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(tint, point(x1, y1), point(x2, y2), sw, cap = StrokeCap.Round)
        }
        fun circle(x: Float, y: Float, r: Float, filled: Boolean = false) {
            drawCircle(color = tint, radius = r * unit, center = point(x, y), style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(sw))
        }
        fun roundedRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float = 2f) {
            drawRoundRect(color = tint, topLeft = point(left, top), size = androidx.compose.ui.geometry.Size((right-left)*unit,(bottom-top)*unit), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius*unit), style = Stroke(sw))
        }
        fun poly(points: List<Pair<Float, Float>>) {
            if (points.isEmpty()) return
            val path = Path().apply { moveTo(points.first().first*unit,points.first().second*unit); points.drop(1).forEach { (x,y)->lineTo(x*unit,y*unit) } }
            drawPath(path,tint,style=Stroke(sw,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
        when(type) {
            MyAiLineIconType.MENU -> { line(5f,7f,19f,7f); line(5f,12f,19f,12f); line(5f,17f,19f,17f) }
            MyAiLineIconType.CLOSE -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            MyAiLineIconType.EDIT -> { poly(listOf(5f to 17f,4f to 20f,7f to 19f,18.5f to 7.5f,16.5f to 5.5f,5f to 17f)); line(15.5f,6.5f,17.5f,8.5f) }
            MyAiLineIconType.GALLERY -> { roundedRect(3.5f,4.5f,20.5f,19.5f,2.5f); circle(9f,9f,1.4f); poly(listOf(5.5f to 17f,10f to 12.5f,13f to 15.2f,16f to 12f,19f to 16f)) }
            MyAiLineIconType.MODEL -> { roundedRect(6.5f,6.5f,17.5f,17.5f,2.5f); circle(12f,12f,2.1f); listOf(8f,12f,16f).forEach { x->line(x,3.5f,x,6f);line(x,18f,x,20.5f) }; line(3.5f,8f,6f,8f);line(18f,8f,20.5f,8f);line(3.5f,16f,6f,16f);line(18f,16f,20.5f,16f) }
            MyAiLineIconType.SEARCH -> { circle(10.5f,10.5f,6.3f);line(15.2f,15.2f,20.5f,20.5f) }
            MyAiLineIconType.HISTORY -> { drawArc(tint,38f,292f,false,point(3f,3f),androidx.compose.ui.geometry.Size(18f*unit,18f*unit),style=Stroke(sw,cap=StrokeCap.Round));poly(listOf(4.2f to 6.2f,4.2f to 2.8f,7.6f to 3.5f));line(12f,7f,12f,12f);line(12f,12f,15.5f,14.5f) }
            MyAiLineIconType.SETTINGS -> { circle(12f,12f,3.1f); val rays=listOf((12f to 3f) to (12f to 5f),(12f to 19f) to (12f to 21f),(3f to 12f) to (5f to 12f),(19f to 12f) to (21f to 12f),(5.6f to 5.6f) to (7f to 7f),(17f to 17f) to (18.4f to 18.4f),(5.6f to 18.4f) to (7f to 17f),(17f to 7f) to (18.4f to 5.6f));rays.forEach { line(it.first.first,it.first.second,it.second.first,it.second.second) } }
            MyAiLineIconType.CHAT -> { roundedRect(3.5f,4.5f,20.5f,17f,3f);poly(listOf(8f to 17f,7f to 20f,12f to 17f));line(7.5f,9f,16.5f,9f);line(7.5f,12.5f,14.5f,12.5f) }
            MyAiLineIconType.PLUS -> { line(12f,5f,12f,19f);line(5f,12f,19f,12f) }
            MyAiLineIconType.TUNE -> { line(5f,4f,5f,20f);line(12f,4f,12f,20f);line(19f,4f,19f,20f);circle(5f,9f,2.2f,true);circle(12f,15f,2.2f,true);circle(19f,8f,2.2f,true) }
            MyAiLineIconType.SEND -> { poly(listOf(3.5f to 4.8f,21f to 12f,3.5f to 19.2f,7f to 12f,3.5f to 4.8f));line(7f,12f,21f,12f) }
            MyAiLineIconType.STOP -> { roundedRect(5f,5f,19f,19f,3.2f);drawRoundRect(tint,point(9f,9f),androidx.compose.ui.geometry.Size(6f*unit,6f*unit),androidx.compose.ui.geometry.CornerRadius(1f*unit)) }
            MyAiLineIconType.DOWNLOAD -> { line(12f,3.5f,12f,15.5f);poly(listOf(7.5f to 11.5f,12f to 16f,16.5f to 11.5f));line(5f,20f,19f,20f) }
            MyAiLineIconType.SHARE -> { line(8f,12f,16f,6.5f);line(8f,12f,16f,17.5f);circle(6.5f,12f,2.2f);circle(18f,5.5f,2.2f);circle(18f,18.5f,2.2f) }
            MyAiLineIconType.COPY -> { roundedRect(8f,5f,19f,18f,2f);poly(listOf(6.5f to 9f,5f to 10.5f,5f to 20f,15f to 20f,16.5f to 18.5f)) }
            MyAiLineIconType.REFRESH -> { drawArc(tint,45f,285f,false,point(3.5f,3.5f),androidx.compose.ui.geometry.Size(17f*unit,17f*unit),style=Stroke(sw,cap=StrokeCap.Round));poly(listOf(16.5f to 4.5f,20f to 4f,19.5f to 7.5f)) }
            MyAiLineIconType.UPSCALE -> { poly(listOf(4f to 15f,4f to 20f,9f to 20f));line(4f,20f,13.5f,10.5f);poly(listOf(11f to 5f,20f to 5f,20f to 14f));line(20f,5f,10.5f,14.5f) }
            MyAiLineIconType.INFO -> { circle(12f,12f,8.5f);line(12f,10.5f,12f,16.5f);circle(12f,7.2f,0.7f,true) }
            MyAiLineIconType.GLOBE -> { circle(12f,12f,8.5f);drawArc(tint,0f,360f,false,point(7f,3.5f),androidx.compose.ui.geometry.Size(10f*unit,17f*unit),style=Stroke(sw));line(3.8f,9f,20.2f,9f);line(3.8f,15f,20.2f,15f) }
            MyAiLineIconType.THUMBS_UP -> { poly(listOf(8f to 10f,11f to 5f,12f to 3.5f,14f to 5f,13f to 9f,19f to 9f,20f to 10f,18f to 19f,10f to 19f,8f to 17f,8f to 10f));line(4f,10f,6f,10f);line(4f,10f,4f,19f);line(4f,19f,6f,19f) }
            MyAiLineIconType.THUMBS_DOWN -> { poly(listOf(8f to 14f,11f to 19f,12f to 20.5f,14f to 19f,13f to 15f,19f to 15f,20f to 14f,18f to 5f,10f to 5f,8f to 7f,8f to 14f));line(4f,5f,6f,5f);line(4f,5f,4f,14f);line(4f,14f,6f,14f) }
            MyAiLineIconType.MAGIC -> { line(5f,19f,18f,6f);line(14.5f,5f,19f,9.5f);line(5f,5f,5f,8f);line(3.5f,6.5f,6.5f,6.5f);line(19f,15f,19f,19f);line(17f,17f,21f,17f) }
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
                    MyAiLineIcon(MyAiLineIconType.MENU, modifier = Modifier.size(20.dp))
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
