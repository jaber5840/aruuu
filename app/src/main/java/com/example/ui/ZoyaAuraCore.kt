package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.example.live.ZoyaState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ObsidianAuroraBackdrop(
    state: ZoyaState,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> SkyGlowPrimary
            ZoyaState.LISTENING -> AuroraViolet
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(700),
        label = "backdropAccent"
    )
    val secondaryColor by animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> AuroraViolet
            ZoyaState.LISTENING -> SkyGlowLight
            ZoyaState.THINKING -> RoseSilk
            ZoyaState.SPEAKING -> AuroraTeal
        },
        animationSpec = tween(700),
        label = "backdropSecondary"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "auroraDrift")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "driftPhase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(ObsidianDeep, ObsidianSurface, ObsidianDeep)
            )
        )

        // Faint curved constellation threads like the reference background
        drawCircle(
            color = PearlWhite.copy(alpha = 0.03f),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.5f, size.height * 0.25f),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = PearlWhite.copy(alpha = 0.025f),
            radius = size.width * 0.9f,
            center = Offset(size.width * 0.5f, size.height * 0.25f),
            style = Stroke(width = 1.dp.toPx())
        )

        val topGlowCenter = Offset(
            x = size.width * (0.5f + 0.12f * cos(drift)),
            y = size.height * (0.20f + 0.04f * sin(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.18f),
                    accentColor.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = topGlowCenter,
                radius = size.maxDimension * 0.55f
            ),
            center = topGlowCenter,
            radius = size.maxDimension * 0.55f
        )

        val bottomGlowCenter = Offset(
            x = size.width * (0.5f + 0.10f * sin(drift)),
            y = size.height * (0.85f + 0.04f * cos(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryColor.copy(alpha = 0.14f),
                    secondaryColor.copy(alpha = 0.03f),
                    Color.Transparent
                ),
                center = bottomGlowCenter,
                radius = size.maxDimension * 0.45f
            ),
            center = bottomGlowCenter,
            radius = size.maxDimension * 0.45f
        )
    }
}

@Composable
fun ZoyaAuraCore(
    state: ZoyaState,
    modifier: Modifier = Modifier
) {
    val primaryTone by animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> SkyGlowPrimary
            ZoyaState.LISTENING -> SkyGlowLight
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(500),
        label = "corePrimary"
    )
    val secondaryTone by animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> AuroraViolet
            ZoyaState.LISTENING -> AuroraViolet
            ZoyaState.THINKING -> RoseSilk
            ZoyaState.SPEAKING -> AuroraTeal
        },
        animationSpec = tween(500),
        label = "coreSecondary"
    )

    val scaleAnim = remember { Animatable(1f) }
    val rippleAnim = remember { Animatable(0f) }

    LaunchedEffect(state) {
        val targetScale = when (state) {
            ZoyaState.IDLE -> 0.96f
            ZoyaState.LISTENING -> 1.06f
            ZoyaState.THINKING -> 1.02f
            ZoyaState.SPEAKING -> 1.12f
        }
        scaleAnim.animateTo(
            targetValue = targetScale,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = 220f)
        )
    }

    LaunchedEffect(state) {
        rippleAnim.snapTo(0f)
        val duration = when (state) {
            ZoyaState.IDLE -> 3200
            ZoyaState.LISTENING -> 1500
            ZoyaState.THINKING -> 1200
            ZoyaState.SPEAKING -> 850
        }
        rippleAnim.animateTo(
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(duration, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            )
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "silkMotion")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(5000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val arcRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(13000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "arcRotation"
    )

    Box(
        modifier = modifier.size(168.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseRadius = (size.minDimension * 0.27f) * scaleAnim.value

            val rippleRadius = baseRadius * (1.25f + rippleAnim.value * 0.85f)
            val rippleAlpha = (1f - rippleAnim.value) * 0.40f
            drawCircle(
                color = primaryTone.copy(alpha = rippleAlpha),
                radius = rippleRadius,
                style = Stroke(width = 1.5.dp.toPx())
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryTone.copy(alpha = 0.34f),
                        secondaryTone.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseRadius * 2.15f
                ),
                radius = baseRadius * 2.15f
            )

            val ribbonCount = 3
            for (layer in 0 until ribbonCount) {
                val path = Path()
                val steps = 72
                val layerScale = 1.24f + layer * 0.16f
                val amplitude = when (state) {
                    ZoyaState.IDLE -> 0.04f
                    ZoyaState.LISTENING -> 0.12f
                    ZoyaState.THINKING -> 0.09f
                    ZoyaState.SPEAKING -> 0.16f
                }
                val lobes = 4 + layer
                val phaseOffset = wavePhase * (if (layer % 2 == 0) 1f else -1.3f) + layer * 1.1f

                for (i in 0..steps) {
                    val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
                    val harmonic = sin(theta * lobes + phaseOffset) * amplitude
                    val r = baseRadius * (layerScale + harmonic)
                    val x = center.x + r * cos(theta)
                    val y = center.y + r * sin(theta)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()

                val ribbonColor = if (layer % 2 == 0) primaryTone else secondaryTone
                drawPath(
                    path = path,
                    color = ribbonColor.copy(alpha = 0.46f - layer * 0.10f),
                    style = Stroke(width = (2.0f - layer * 0.35f).dp.toPx())
                )
            }

            val speedFactor = if (state == ZoyaState.THINKING || state == ZoyaState.SPEAKING) 2.2f else 1f
            rotate(arcRotation * speedFactor, pivot = center) {
                val orbitRadius = baseRadius * 1.62f
                drawCircle(
                    color = PearlWhite.copy(alpha = 0.12f),
                    radius = orbitRadius,
                    style = Stroke(width = 1.dp.toPx())
                )
                for (dotIndex in 0 until 4) {
                    val angleRad = (dotIndex * 90.0) * (PI / 180.0)
                    val dx = center.x + orbitRadius * cos(angleRad).toFloat()
                    val dy = center.y + orbitRadius * sin(angleRad).toFloat()
                    drawCircle(
                        color = if (dotIndex % 2 == 0) primaryTone else PearlWhite.copy(alpha = 0.75f),
                        radius = if (dotIndex % 2 == 0) 2.8.dp.toPx() else 1.8.dp.toPx(),
                        center = Offset(dx, dy)
                    )
                }
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        PearlWhite.copy(alpha = 0.96f),
                        primaryTone.copy(alpha = 0.88f),
                        secondaryTone.copy(alpha = 0.74f),
                        ObsidianDeep.copy(alpha = 0.88f)
                    ),
                    center = Offset(center.x - baseRadius * 0.28f, center.y - baseRadius * 0.28f),
                    radius = baseRadius * 1.35f
                ),
                radius = baseRadius
            )

            drawCircle(
                color = PearlWhite.copy(alpha = 0.45f),
                center = Offset(center.x - baseRadius * 0.34f, center.y - baseRadius * 0.34f),
                radius = baseRadius * 0.22f
            )

            drawCircle(
                color = PearlWhite.copy(alpha = 0.35f),
                radius = baseRadius,
                style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}
