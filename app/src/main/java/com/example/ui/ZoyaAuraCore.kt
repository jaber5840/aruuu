package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

private val OrbCircuitViolet = Color(0xFFB794F4)
private val OrbCircuitLavender = Color(0xFFD6BCFA)
private val OrbRingTint = Color(0xFF9F7AEA)

/**
 * Precomputed 3D unit-sphere circuit-maze topology + outer gyroscope tick-ring geometry.
 * Stored in flat FloatArrays so 120 FPS drawing allocates zero objects per frame.
 */
internal class CircuitSphereGeometry {
    // Each segment is 6 floats: x1, y1, z1, x2, y2, z2 on unit sphere
    val segments: FloatArray
    val segmentCount: Int

    // Glowing nodes on sphere intersections: 4 floats each (x, y, z, sizeWeight)
    val nodes: FloatArray
    val nodeCount: Int

    // Unit circle points for 3 orbital rings (96 steps -> 96 * 2 floats = cos, sin)
    val ringCos: FloatArray
    val ringSin: FloatArray
    val tickCos: FloatArray
    val tickSin: FloatArray
    val tickLength: FloatArray

    init {
        val latAnglesDeg = floatArrayOf(-68f, -48f, -29f, -10f, 10f, 29f, 48f, 68f)
        val lonSteps = 16
        val subDivs = 4

        val segList = ArrayList<Float>(160 * subDivs * 6)
        val nodeList = ArrayList<Float>(16 * 4)

        fun pushArc(lat1: Float, lon1: Float, lat2: Float, lon2: Float) {
            for (s in 0 until subDivs) {
                val t1 = s.toFloat() / subDivs
                val t2 = (s + 1).toFloat() / subDivs
                val la1 = lat1 + (lat2 - lat1) * t1
                val lo1 = lon1 + (lon2 - lon1) * t1
                val la2 = lat1 + (lat2 - lat1) * t2
                val lo2 = lon1 + (lon2 - lon1) * t2

                val cla1 = cos(la1)
                val cla2 = cos(la2)

                segList.add(cla1 * cos(lo1))
                segList.add(sin(la1))
                segList.add(cla1 * sin(lo1))

                segList.add(cla2 * cos(lo2))
                segList.add(sin(la2))
                segList.add(cla2 * sin(lo2))
            }
        }

        // Deterministic maze-like spherical circuit pattern matching the reference visual
        for (i in latAnglesDeg.indices) {
            val latRad = latAnglesDeg[i] * (PI.toFloat() / 180f)
            for (j in 0 until lonSteps) {
                val lon1 = j * (2f * PI.toFloat() / lonSteps)
                val lon2 = (j + 1) * (2f * PI.toFloat() / lonSteps)
                val hashH = ((i * 31 + j * 17 + i * j * 7) and 0x7FFFFFFF) % 10
                if (hashH < 6) {
                    pushArc(latRad, lon1, latRad, lon2)
                }

                if (i < latAnglesDeg.lastIndex) {
                    val nextLatRad = latAnglesDeg[i + 1] * (PI.toFloat() / 180f)
                    val hashV = ((i * 19 + j * 29 + 13) and 0x7FFFFFFF) % 10
                    if (hashV < 6) {
                        pushArc(latRad, lon1, nextLatRad, lon1)
                    }
                }
            }
        }

        // Add subtle polar cap connectors for cohesive sphere silhouette
        val topLat = latAnglesDeg.last() * (PI.toFloat() / 180f)
        val botLat = latAnglesDeg.first() * (PI.toFloat() / 180f)
        for (j in 0 until lonSteps step 2) {
            val lon1 = j * (2f * PI.toFloat() / lonSteps)
            val lon2 = (j + 1) * (2f * PI.toFloat() / lonSteps)
            pushArc(topLat, lon1, topLat, lon2)
            pushArc(botLat, lon1, botLat, lon2)
        }

        // Select crisp junction nodes across front & back of sphere
        val nodeCoords = arrayOf(
            intArrayOf(2, 2, 1),
            intArrayOf(5, 5, 2),
            intArrayOf(3, 8, 1),
            intArrayOf(6, 11, 1),
            intArrayOf(1, 13, 2),
            intArrayOf(4, 15, 1),
            intArrayOf(2, 6, 1),
            intArrayOf(5, 10, 1),
            intArrayOf(0, 4, 1),
            intArrayOf(7, 1, 1),
            intArrayOf(3, 3, 2),
            intArrayOf(4, 12, 1)
        )
        for (nc in nodeCoords) {
            val latRad = latAnglesDeg[nc[0]] * (PI.toFloat() / 180f)
            val lonRad = nc[1] * (2f * PI.toFloat() / lonSteps)
            val cl = cos(latRad)
            nodeList.add(cl * cos(lonRad))
            nodeList.add(sin(latRad))
            nodeList.add(cl * sin(lonRad))
            nodeList.add(nc[2].toFloat())
        }

        segments = segList.toFloatArray()
        segmentCount = segList.size / 6
        nodes = nodeList.toFloatArray()
        nodeCount = nodeList.size / 4

        val ringSteps = 96
        ringCos = FloatArray(ringSteps + 1)
        ringSin = FloatArray(ringSteps + 1)
        for (k in 0..ringSteps) {
            val a = k * (2f * PI.toFloat() / ringSteps)
            ringCos[k] = cos(a)
            ringSin[k] = sin(a)
        }

        val ticks = 36
        tickCos = FloatArray(ticks)
        tickSin = FloatArray(ticks)
        tickLength = FloatArray(ticks)
        for (t in 0 until ticks) {
            val a = t * (2f * PI.toFloat() / ticks)
            tickCos[t] = cos(a)
            tickSin[t] = sin(a)
            tickLength[t] = if (t % 3 == 0) 0.055f else 0.028f
        }
    }
}

@Composable
fun ObsidianAuroraBackdrop(
    state: ZoyaState,
    modifier: Modifier = Modifier
) {
    val accentColor = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> SkyGlowPrimary
            ZoyaState.LISTENING -> AuroraViolet
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(700),
        label = "backdropAccent"
    )
    val secondaryColor = animateColorAsState(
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
    val driftState: State<Float> = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "driftPhase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val drift = driftState.value
        val accent = accentColor.value
        val secondary = secondaryColor.value

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(ObsidianDeep, ObsidianSurface, ObsidianDeep)
            )
        )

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
                    accent.copy(alpha = 0.18f),
                    accent.copy(alpha = 0.05f),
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
                    secondary.copy(alpha = 0.14f),
                    secondary.copy(alpha = 0.03f),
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
    audioLevel: Float = 0f,
    modifier: Modifier = Modifier
) {
    val geometry = remember { CircuitSphereGeometry() }

    val smoothLevel by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 80),
        label = "orbAudioLevel"
    )

    val lineAccentState = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> OrbCircuitViolet
            ZoyaState.LISTENING -> OrbCircuitLavender
            ZoyaState.THINKING -> Color(0xFFD8B4FE)
            ZoyaState.SPEAKING -> Color(0xFFA5F3FC)
        },
        animationSpec = tween(550),
        label = "orbCircuitAccent"
    )
    val haloTintState = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> OrbRingTint
            ZoyaState.LISTENING -> SkyGlowLight
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(550),
        label = "orbHaloTint"
    )

    val scaleAnim = remember { Animatable(1f) }
    LaunchedEffect(state) {
        val targetScale = when (state) {
            ZoyaState.IDLE -> 0.98f
            ZoyaState.LISTENING -> 1.03f
            ZoyaState.THINKING -> 1.01f
            ZoyaState.SPEAKING -> 1.07f
        }
        scaleAnim.animateTo(
            targetValue = targetScale,
            animationSpec = spring(dampingRatio = 0.7f, stiffness = 200f)
        )
    }

    val targetSpeed by animateFloatAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> 0.42f
            ZoyaState.LISTENING -> 0.85f + smoothLevel * 0.75f
            ZoyaState.THINKING -> 1.55f
            ZoyaState.SPEAKING -> 1.25f + smoothLevel * 0.65f
        },
        animationSpec = tween(220),
        label = "orbAngularSpeed"
    )

    // Frame-synced delta-time accumulator: runs smoothly at 60/90/120Hz with zero state jump
    val phaseState = remember { mutableFloatStateOf(0f) }
    val pulseState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phaseState.floatValue = (phaseState.floatValue + dt * targetSpeed) % (200f * PI.toFloat())
                    pulseState.floatValue = (pulseState.floatValue + dt * 2.4f) % (2f * PI.toFloat())
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier.size(198.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val yaw = phaseState.floatValue
            val pulse = pulseState.floatValue
            val lineColor = lineAccentState.value
            val haloColor = haloTintState.value
            val currentScale = scaleAnim.value
            val voiceBoost = if (state == ZoyaState.LISTENING || state == ZoyaState.SPEAKING) {
                smoothLevel * 0.11f
            } else {
                0f
            }

            val breathing = 1f + voiceBoost + if (state == ZoyaState.SPEAKING) 0.025f * sin(pulse * 2f) else 0.01f * sin(pulse)
            val sphereRadius = size.minDimension * 0.34f * currentScale * breathing

            // Ambient deep inner sphere glow (expands smoothly with voice amplitude)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = (0.22f + smoothLevel * 0.24f).coerceAtMost(0.5f)),
                        lineColor.copy(alpha = (0.08f + smoothLevel * 0.12f).coerceAtMost(0.24f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = sphereRadius * (1.48f + smoothLevel * 0.22f)
                ),
                center = center,
                radius = sphereRadius * (1.48f + smoothLevel * 0.22f)
            )

            // Precompute trig for sphere rotation (Y-axis spin + slight X-axis axial tilt 16 deg)
            val tiltX = 0.28f
            val cosTilt = cos(tiltX)
            val sinTilt = sin(tiltX)
            val cosYaw = cos(yaw)
            val sinYaw = sin(yaw)

            val segs = geometry.segments
            val frontStroke = 1.65.dp.toPx()
            val backStroke = 0.95.dp.toPx()

            // Pass 1: Draw back-hemisphere circuit traces first (subtle depth)
            var idx = 0
            while (idx < geometry.segmentCount * 6) {
                val x1 = segs[idx]
                val y1 = segs[idx + 1]
                val z1 = segs[idx + 2]
                val x2 = segs[idx + 3]
                val y2 = segs[idx + 4]
                val z2 = segs[idx + 5]
                idx += 6

                // Rotate around Y
                val rx1 = x1 * cosYaw + z1 * sinYaw
                val rz1 = -x1 * sinYaw + z1 * cosYaw
                val rx2 = x2 * cosYaw + z2 * sinYaw
                val rz2 = -x2 * sinYaw + z2 * cosYaw

                // Tilt around X
                val ty1 = y1 * cosTilt - rz1 * sinTilt
                val tz1 = y1 * sinTilt + rz1 * cosTilt
                val ty2 = y2 * cosTilt - rz2 * sinTilt
                val tz2 = y2 * sinTilt + rz2 * cosTilt

                val avgZ = (tz1 + tz2) * 0.5f
                if (avgZ < 0f) {
                    val alpha = (0.10f + (avgZ + 1f) * 0.14f).coerceIn(0.08f, 0.24f)
                    drawLine(
                        color = lineColor.copy(alpha = alpha),
                        start = Offset(center.x + rx1 * sphereRadius, center.y - ty1 * sphereRadius),
                        end = Offset(center.x + rx2 * sphereRadius, center.y - ty2 * sphereRadius),
                        strokeWidth = backStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Pass 2: Draw front-hemisphere luminous circuit traces
            idx = 0
            while (idx < geometry.segmentCount * 6) {
                val x1 = segs[idx]
                val y1 = segs[idx + 1]
                val z1 = segs[idx + 2]
                val x2 = segs[idx + 3]
                val y2 = segs[idx + 4]
                val z2 = segs[idx + 5]
                idx += 6

                val rx1 = x1 * cosYaw + z1 * sinYaw
                val rz1 = -x1 * sinYaw + z1 * cosYaw
                val rx2 = x2 * cosYaw + z2 * sinYaw
                val rz2 = -x2 * sinYaw + z2 * cosYaw

                val ty1 = y1 * cosTilt - rz1 * sinTilt
                val tz1 = y1 * sinTilt + rz1 * cosTilt
                val ty2 = y2 * cosTilt - rz2 * sinTilt
                val tz2 = y2 * sinTilt + rz2 * cosTilt

                val avgZ = (tz1 + tz2) * 0.5f
                if (avgZ >= 0f) {
                    val alpha = (0.36f + avgZ * 0.60f).coerceIn(0.36f, 0.96f)
                    drawLine(
                        color = lineColor.copy(alpha = alpha),
                        start = Offset(center.x + rx1 * sphereRadius, center.y - ty1 * sphereRadius),
                        end = Offset(center.x + rx2 * sphereRadius, center.y - ty2 * sphereRadius),
                        strokeWidth = frontStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Pass 3: Draw glowing circuit junction nodes
            val nodes = geometry.nodes
            var nIdx = 0
            while (nIdx < geometry.nodeCount * 4) {
                val nx = nodes[nIdx]
                val ny = nodes[nIdx + 1]
                val nz = nodes[nIdx + 2]
                val weight = nodes[nIdx + 3]
                nIdx += 4

                val rx = nx * cosYaw + nz * sinYaw
                val rz = -nx * sinYaw + nz * cosYaw
                val ty = ny * cosTilt - rz * sinTilt
                val tz = ny * sinTilt + rz * cosTilt

                if (tz > -0.15f) {
                    val screenPos = Offset(center.x + rx * sphereRadius, center.y - ty * sphereRadius)
                    val depthAlpha = ((tz + 0.15f) / 1.15f).coerceIn(0.15f, 1f)
                    val twinkle = 0.78f + 0.22f * sin(pulse + nIdx)

                    if (weight > 1.5f) {
                        // Hero node with soft outer halo like screenshot
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.22f * depthAlpha * twinkle),
                            radius = 7.5.dp.toPx(),
                            center = screenPos
                        )
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.96f * depthAlpha),
                            radius = 3.1.dp.toPx(),
                            center = screenPos
                        )
                    } else {
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.85f * depthAlpha * twinkle),
                            radius = 1.9.dp.toPx(),
                            center = screenPos
                        )
                    }
                }
            }

            // Pass 4: Draw 3 tilted precision orbital tick-mark rings (astro-gyroscope)
            val ringStroke = 0.95.dp.toPx()
            val tickStroke = 0.85.dp.toPx()
            val ringCount = 3
            for (rIndex in 0 until ringCount) {
                val ringRadius = sphereRadius * when (rIndex) {
                    0 -> 1.17f
                    1 -> 1.25f
                    else -> 1.32f
                }
                val tiltA = when (rIndex) {
                    0 -> 0.98f
                    1 -> -0.82f
                    else -> 1.18f
                }
                val tiltB = when (rIndex) {
                    0 -> 0.42f
                    1 -> -0.58f
                    else -> 0.14f
                }
                val ringSpin = yaw * when (rIndex) {
                    0 -> 0.55f
                    1 -> -0.45f
                    else -> 0.32f
                }

                val cSpin = cos(ringSpin)
                val sSpin = sin(ringSpin)
                val cA = cos(tiltA)
                val sA = sin(tiltA)
                val cB = cos(tiltB)
                val sB = sin(tiltB)

                val rCos = geometry.ringCos
                val rSin = geometry.ringSin
                val steps = rCos.size - 1
                val baseRingColor = if (rIndex == 0) lineColor else haloColor

                var prevX = 0f
                var prevY = 0f
                for (k in 0..steps) {
                    // Point in ring's local XY plane rotated by ringSpin
                    val lx = rCos[k] * cSpin - rSin[k] * sSpin
                    val ly = rCos[k] * sSpin + rSin[k] * cSpin
                    // Rotate around X by tiltA
                    val yA = ly * cA
                    val zA = ly * sA
                    // Rotate around Z by tiltB
                    val fx = lx * cB - yA * sB
                    val fy = lx * sB + yA * cB

                    val sx = center.x + fx * ringRadius
                    val sy = center.y - fy * ringRadius
                    if (k > 0) {
                        val depthAlpha = (0.24f + ((zA + 1f) * 0.5f) * 0.34f).coerceIn(0.18f, 0.58f)
                        drawLine(
                            color = baseRingColor.copy(alpha = depthAlpha),
                            start = Offset(prevX, prevY),
                            end = Offset(sx, sy),
                            strokeWidth = ringStroke
                        )
                    }
                    prevX = sx
                    prevY = sy
                }

                // Draw radial tick marks along the tilted ring
                val tCos = geometry.tickCos
                val tSin = geometry.tickSin
                val tLen = geometry.tickLength
                for (t in tCos.indices) {
                    val lx = tCos[t] * cSpin - tSin[t] * sSpin
                    val ly = tCos[t] * sSpin + tSin[t] * cSpin
                    val yA = ly * cA
                    val zA = ly * sA
                    val fx = lx * cB - yA * sB
                    val fy = lx * sB + yA * cB

                    val innerScale = 1f - tLen[t]
                    val sx1 = center.x + fx * ringRadius
                    val sy1 = center.y - fy * ringRadius
                    val sx2 = center.x + fx * (ringRadius * innerScale)
                    val sy2 = center.y - fy * (ringRadius * innerScale)

                    val tickAlpha = (0.22f + ((zA + 1f) * 0.5f) * 0.42f).coerceIn(0.18f, 0.64f)
                    drawLine(
                        color = PearlWhite.copy(alpha = tickAlpha),
                        start = Offset(sx1, sy1),
                        end = Offset(sx2, sy2),
                        strokeWidth = tickStroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
