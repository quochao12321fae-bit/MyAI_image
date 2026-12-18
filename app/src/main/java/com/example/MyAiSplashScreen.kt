package com.example

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MyAiChampagneGold
import com.example.ui.components.MyAiMonogramBadge

private val splashTextWhite = Color(0xFFF7F5F0)
private val splashTrackSilver = Color(0xFF5C5C5E)

/**
 * Fullscreen provided artwork with a real milestone-driven progress bar.
 * Percentage is (completed startup checks / total checks) x 100;
 * this is NOT model loading, an ETA, or a fake timer.
 */
@Composable
fun MyAiSplashScreen(state: MyAiStartupState, onRetry: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF101114), Color(0xFF17191D), Color(0xFF08090B))))
            .testTag("myai_splash_wallpaper")
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center).padding(bottom = 116.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            MyAiMonogramBadge(size = 76.dp, inverted = true)
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text("MY", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
                Spacer(modifier = Modifier.width(7.dp))
                Text("AI", color = MyAiChampagneGold, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            }
        }
        // All controls respect status/navigation bars; wallpaper remains edge-to-edge.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 26.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = Color(0xD9101011),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MyAiChampagneGold.copy(alpha = 0.68f)),
                modifier = Modifier.fillMaxWidth().widthIn(max = 390.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "MY AI  •  KHỞI ĐỘNG",
                        color = MyAiChampagneGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.8.sp
                    )
                    MetallicStartupProgressBar(
                        progress = state.fraction,
                        modifier = Modifier.fillMaxWidth().testTag("startup_real_progress")
                    )
                    Text(
                        text = "${(state.fraction * 100f).toInt()}%",
                        color = splashTextWhite,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("startup_percent")
                    )
                    Text(
                        text = state.error ?: state.message,
                        color = if (state.error != null) Color(0xFFFFC8B7) else Color(0xFFD8D6D3),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("startup_actual_status")
                    )
                    if (state.error != null) {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MyAiChampagneGold,
                                contentColor = Color(0xFF181818)
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Thử lại") }
                    }
                }
            }
        }
    }
}

/** Champagne gold metallic fill, black/silver track; no continuous fake movement. */
@Composable
fun MetallicStartupProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        label = "Verified startup checkpoints"
    )
    Canvas(
        modifier = modifier.height(12.dp).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
        }
    ) {
        val barHeight = size.height * 0.78f
        val y = (size.height - barHeight) / 2f
        val radius = barHeight / 2f
        val fill = size.width * animated
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF0C0C0D), splashTrackSilver, Color(0xFF1E1E20))
            ),
            topLeft = Offset(0f, y),
            size = Size(size.width, barHeight),
            cornerRadius = CornerRadius(radius)
        )
        if (fill > 0f) {
            clipRect(left = 0f, top = y, right = fill, bottom = y + barHeight) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFF77542C),
                            Color(0xFFB88B47),
                            Color(0xFFFFE2A0),
                            Color(0xFFFFF4CE)
                        ),
                        startX = 0f,
                        endX = fill.coerceAtLeast(1f)
                    ),
                    topLeft = Offset(0f, y),
                    size = Size(size.width, barHeight),
                    cornerRadius = CornerRadius(radius)
                )
            }
            // A tiny bright champagne leading edge, attached to true progress.
            val px = fill.coerceIn(radius, size.width - radius)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFFFFF7D8), Color(0xFFEDBD63), Color.Transparent),
                    center = Offset(px, size.height / 2f),
                    radius = barHeight * 1.05f
                ),
                radius = barHeight * 1.05f,
                center = Offset(px, size.height / 2f)
            )
        }
    }
}
