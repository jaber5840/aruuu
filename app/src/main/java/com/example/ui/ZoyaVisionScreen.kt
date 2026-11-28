package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ZoyaForegroundService
import com.example.live.ZoyaState
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Composable
fun ZoyaVisionTabContent(
    zoyaState: ZoyaState,
    serviceStarted: Boolean,
    apiKeyMissing: Boolean,
    onStartVoiceSession: () -> Unit,
    onRequestApiKey: () -> Unit,
    onOpenTools: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var isTorchEnabled by remember { mutableStateOf(false) }
    var isVisionFeedEnabled by remember { mutableStateOf(true) }
    var frameCounter by remember { mutableLongStateOf(0L) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val snapAskPending = remember { AtomicBoolean(false) }
    val lastFrameSentMs = remember { AtomicLong(0L) }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            Toast.makeText(context, "Camera permission lagebe Zoya Vision er jonno", Toast.LENGTH_SHORT).show()
        }
    }

    val isAiSessionLive = serviceStarted && zoyaState != ZoyaState.IDLE
    val isLiveStreaming = hasCameraPermission && isVisionFeedEnabled && isAiSessionLive

    val latestMessages = ZoyaForegroundService.messages.collectAsState().value
    val latestZoyaLine = remember(latestMessages) {
        latestMessages.lastOrNull { it.startsWith("Zoya:") || it.startsWith("You:") }
    }

    val hudAccent by animateColorAsState(
        targetValue = when {
            isLiveStreaming && zoyaState == ZoyaState.SPEAKING -> EmeraldGlow
            isLiveStreaming -> AuroraTeal
            hasCameraPermission -> SkyGlowLight
            else -> SilverMuted
        },
        animationSpec = tween(350),
        label = "visionHudAccent"
    )

    fun triggerToggleVisionOrb() {
        if (apiKeyMissing) {
            onRequestApiKey()
            return
        }
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        if (!isAiSessionLive) {
            isVisionFeedEnabled = true
            onStartVoiceSession()
            Toast.makeText(context, "Zoya Vision live hocche...", Toast.LENGTH_SHORT).show()
        } else {
            isVisionFeedEnabled = !isVisionFeedEnabled
            Toast.makeText(
                context,
                if (isVisionFeedEnabled) "Camera Vision ON" else "Camera Vision Paused",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun triggerSnapAndAsk() {
        if (apiKeyMissing) {
            onRequestApiKey()
            return
        }
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        isVisionFeedEnabled = true
        snapAskPending.set(true)
        if (!isAiSessionLive) {
            onStartVoiceSession()
            Toast.makeText(context, "Zoya camera dekhche...", Toast.LENGTH_SHORT).show()
        } else {
            ZoyaForegroundService.activeService?.sendTextMessage(
                "Ekhon amar camera-r samne ki ache dekho ebong clearly bolo."
            )
            Toast.makeText(context, "Zoya ke camera dekhate bola hoyeche", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Header outside/above viewport for Zoya-distinct look
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(hudAccent)
                )
                Text(
                    text = "Zoya Vision",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                Surface(
                    color = hudAccent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, hudAccent.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = if (isLiveStreaming) "LIVE EYE" else "STANDBY",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = hudAccent,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isTorchEnabled) SkyGlowPrimary.copy(alpha = 0.25f) else ObsidianElevated,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (isTorchEnabled) SkyGlowLight.copy(alpha = 0.7f) else HairlineBorder
                    )
                ) {
                    IconButton(
                        onClick = {
                            if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                                Toast.makeText(context, "Front camera-e flash nei", Toast.LENGTH_SHORT).show()
                                return@IconButton
                            }
                            val cam = boundCamera
                            if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                                val next = !isTorchEnabled
                                isTorchEnabled = next
                                cam.cameraControl.enableTorch(next)
                            } else {
                                Toast.makeText(context, "Flash available nei", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vision_flash_button")
                    ) {
                        Icon(
                            imageVector = if (isTorchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "Toggle Camera Flash",
                            tint = if (isTorchEnabled) SkyGlowLight else PearlWhite
                        )
                    }
                }

                Surface(
                    color = ObsidianElevated,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onOpenTools,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vision_tools_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GridView,
                            contentDescription = "Open Quick Tools",
                            tint = PearlWhite
                        )
                    }
                }
            }
        }

        // Main Camera HUD Card
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(ObsidianDeep)
                .border(
                    width = 1.5.dp,
                    brush = Brush.verticalGradient(
                        listOf(hudAccent.copy(alpha = 0.55f), HairlineBorder)
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
        ) {
            if (!hasCameraPermission) {
                CameraPermissionEmptyCard(
                    onGrantClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
                )
            } else {
                val previewView = remember {
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                }

                DisposableEffect(lifecycleOwner, lensFacing, hasCameraPermission) {
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    val mainExecutor = ContextCompat.getMainExecutor(context)
                    var cameraProviderRef: ProcessCameraProvider? = null

                    cameraProviderFuture.addListener({
                        try {
                            val cameraProvider = cameraProviderFuture.get()
                            cameraProviderRef = cameraProvider

                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }

                            val imageAnalysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                try {
                                    val service = ZoyaForegroundService.activeService
                                    val now = System.currentTimeMillis()
                                    val sessionLive = service != null && ZoyaForegroundService.currentState != ZoyaState.IDLE
                                    val shouldSendSnap = sessionLive && snapAskPending.compareAndSet(true, false)
                                    val shouldStreamPeriodic =
                                        isVisionFeedEnabled &&
                                            sessionLive &&
                                            (now - lastFrameSentMs.get()) >= 900L

                                    if (shouldSendSnap || shouldStreamPeriodic) {
                                        val jpeg = imageProxyToCompressedJpeg(imageProxy)
                                        if (jpeg != null) {
                                            lastFrameSentMs.set(now)
                                            service?.sendVisionFrame(jpeg)
                                            mainExecutor.execute {
                                                frameCounter += 1L
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    Log.w("ZoyaVision", "Frame analysis warning: ${e.message}")
                                } finally {
                                    imageProxy.close()
                                }
                            }

                            val selector = CameraSelector.Builder()
                                .requireLensFacing(lensFacing)
                                .build()

                            cameraProvider.unbindAll()
                            val cam = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                imageAnalysis
                            )
                            boundCamera = cam
                            if (lensFacing == CameraSelector.LENS_FACING_BACK && isTorchEnabled && cam.cameraInfo.hasFlashUnit()) {
                                cam.cameraControl.enableTorch(true)
                            }
                        } catch (e: Exception) {
                            Log.e("ZoyaVision", "Failed to bind CameraX use cases", e)
                        }
                    }, mainExecutor)

                    onDispose {
                        boundCamera = null
                        try {
                            cameraProviderRef?.unbindAll()
                        } catch (_: Exception) {}
                    }
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Dark top & bottom edge scrims for crisp HUD readability
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to ObsidianDeep.copy(alpha = 0.62f),
                                0.24f to Color.Transparent,
                                0.68f to Color.Transparent,
                                1f to ObsidianDeep.copy(alpha = 0.85f)
                            )
                        )
                )

                // Distinctive Zoya Optical HUD Reticle + Animated Scan Beam
                ZoyaOpticalHudOverlay(
                    accent = hudAccent,
                    isScanning = isLiveStreaming,
                    modifier = Modifier.fillMaxSize()
                )

                // Top HUD Telemetry Strip inside viewport
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = ObsidianSurface.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, hudAccent.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RemoveRedEye,
                                    contentDescription = null,
                                    tint = hudAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isLiveStreaming) "AI FEED ACTIVE" else "VISION STANDBY",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 1.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = PearlWhite
                                )
                            }
                        }

                        Surface(
                            color = ObsidianSurface.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HairlineBorder)
                        ) {
                            Text(
                                text = "${if (lensFacing == CameraSelector.LENS_FACING_BACK) "BACK" else "FRONT"} • FRM ${frameCounter.toString().padStart(4, '0')}",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                color = SilverMuted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
                    ) {
                        Text(
                            text = when {
                                isLiveStreaming && zoyaState == ZoyaState.SPEAKING ->
                                    "Zoya camera dekhe bolche..."
                                isLiveStreaming ->
                                    "Camera live ache — kichu jiggesh korle Zoya dekhe bolbe"
                                isAiSessionLive ->
                                    "Vision paused — center orb tap kore camera feed on koro"
                                else ->
                                    "Orb tap koro, Zoya ke chokh dao aar camera dekhiye kotha bolo"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = PearlWhite.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                // Bottom HUD Console inside viewport
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!latestZoyaLine.isNullOrBlank()) {
                        Surface(
                            color = DockSurface.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, hudAccent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = latestZoyaLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = PearlWhite,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Flip Camera
                        HudActionOrbButton(
                            label = "FLIP",
                            icon = Icons.Rounded.Cameraswitch,
                            accent = SkyGlowLight,
                            modifier = Modifier.testTag("vision_flip_button"),
                            onClick = {
                                if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    isTorchEnabled = false
                                    lensFacing = CameraSelector.LENS_FACING_FRONT
                                } else {
                                    lensFacing = CameraSelector.LENS_FACING_BACK
                                }
                            }
                        )

                        // Center Luminous AI Vision Orb
                        val pulseTransition = rememberInfiniteTransition(label = "visionOrbPulse")
                        val haloAlpha by pulseTransition.animateFloat(
                            initialValue = 0.28f,
                            targetValue = 0.72f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(1400, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "haloAlpha"
                        )
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .shadow(
                                    elevation = if (isLiveStreaming) 18.dp else 8.dp,
                                    shape = CircleShape,
                                    ambientColor = hudAccent,
                                    spotColor = hudAccent
                                )
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = if (isLiveStreaming) {
                                            listOf(PearlWhite, AuroraTeal, SkyGlowDeep)
                                        } else {
                                            listOf(PearlWhite, SkyGlowLight.copy(alpha = 0.85f), ObsidianElevated)
                                        }
                                    )
                                )
                                .border(
                                    width = 2.5.dp,
                                    color = hudAccent.copy(alpha = if (isLiveStreaming) haloAlpha else 0.45f),
                                    shape = CircleShape
                                )
                                .clickable { triggerToggleVisionOrb() }
                                .testTag("vision_orb_toggle"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RemoveRedEye,
                                contentDescription = if (isLiveStreaming) "Pause Zoya Vision" else "Start Zoya Vision",
                                tint = ObsidianDeep,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        // Snap & Ask AI about what's on camera right now
                        HudActionOrbButton(
                            label = "ASK AI",
                            icon = Icons.Rounded.AutoAwesome,
                            accent = if (isLiveStreaming) EmeraldGlow else SkyGlowLight,
                            modifier = Modifier.testTag("vision_snap_ask_button"),
                            onClick = { triggerSnapAndAsk() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudActionOrbButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Surface(
            color = DockSurface.copy(alpha = 0.82f),
            shape = CircleShape,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
            modifier = Modifier.size(50.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = accent
        )
    }
}

@Composable
private fun ZoyaOpticalHudOverlay(
    accent: Color,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "hudAnim")
    val sweepFraction by transition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.84f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scanLine"
    )
    val rotationDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reticleRotation"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val reticleRadius = minOf(w, h) * 0.27f

        // Corner precision brackets
        val pad = 26.dp.toPx()
        val arm = 24.dp.toPx()
        val bracketStroke = 2.dp.toPx()
        val bracketColor = accent.copy(alpha = 0.55f)

        // Top-left
        drawLine(bracketColor, Offset(pad, pad), Offset(pad + arm, pad), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + arm), bracketStroke, StrokeCap.Round)
        // Top-right
        drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad - arm, pad), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad, pad + arm), bracketStroke, StrokeCap.Round)
        // Bottom-left
        drawLine(bracketColor, Offset(pad, h - pad), Offset(pad + arm, h - pad), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(pad, h - pad), Offset(pad, h - pad - arm), bracketStroke, StrokeCap.Round)
        // Bottom-right
        drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad - arm, h - pad), bracketStroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad, h - pad - arm), bracketStroke, StrokeCap.Round)

        // Subtle outer optical ticks & dual rotating scanner arcs
        val outerStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(
            color = accent.copy(alpha = 0.22f),
            radius = reticleRadius * 1.12f,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx())
        )
        drawArc(
            color = accent.copy(alpha = if (isScanning) 0.85f else 0.45f),
            startAngle = rotationDeg,
            sweepAngle = 72f,
            useCenter = false,
            topLeft = Offset(cx - reticleRadius, cy - reticleRadius),
            size = Size(reticleRadius * 2f, reticleRadius * 2f),
            style = outerStroke
        )
        drawArc(
            color = RoseSilk.copy(alpha = if (isScanning) 0.72f else 0.28f),
            startAngle = rotationDeg + 180f,
            sweepAngle = 64f,
            useCenter = false,
            topLeft = Offset(cx - reticleRadius, cy - reticleRadius),
            size = Size(reticleRadius * 2f, reticleRadius * 2f),
            style = outerStroke
        )

        // Center focus diamond crosshair
        val innerR = reticleRadius * 0.56f
        drawArc(
            color = PearlWhite.copy(alpha = 0.35f),
            startAngle = -rotationDeg * 1.4f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(cx - innerR, cy - innerR),
            size = Size(innerR * 2f, innerR * 2f),
            style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
        )
        drawCircle(
            color = accent,
            radius = 3.5.dp.toPx(),
            center = Offset(cx, cy)
        )

        // Animated horizon beam while live AI vision is streaming
        if (isScanning) {
            val scanY = h * sweepFraction
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, accent.copy(alpha = 0.85f), Color.Transparent)
                ),
                start = Offset(pad * 1.4f, scanY),
                end = Offset(w - pad * 1.4f, scanY),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

@Composable
private fun CameraPermissionEmptyCard(
    onGrantClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = SkyGlowPrimary.copy(alpha = 0.16f),
                shape = CircleShape,
                border = BorderStroke(1.dp, SkyGlowLight.copy(alpha = 0.35f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = "Camera Permission",
                    tint = SkyGlowLight,
                    modifier = Modifier
                        .padding(18.dp)
                        .size(36.dp)
                )
            }
            Text(
                text = "Zoya ke chokh dao",
                style = MaterialTheme.typography.headlineMedium,
                color = PearlWhite
            )
            Text(
                text = "Camera permission allow korle Zoya sora-sori camera dekhe jinish, lekha, ba okol-pakol niye kotha bolte parbe.",
                style = MaterialTheme.typography.bodyMedium,
                color = SilverMuted
            )
            Button(
                onClick = onGrantClick,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyGlowPrimary,
                    contentColor = ObsidianDeep
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("vision_grant_camera_button")
            ) {
                Text(
                    text = "Allow Camera",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

private fun imageProxyToCompressedJpeg(imageProxy: ImageProxy): ByteArray? {
    val rawBitmap = imageProxy.toBitmap()
    val rotationDegrees = imageProxy.imageInfo.rotationDegrees.toFloat()
    val rotatedBitmap = if (rotationDegrees != 0f) {
        val matrix = Matrix().apply { postRotate(rotationDegrees) }
        Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true).also {
            if (it !== rawBitmap) rawBitmap.recycle()
        }
    } else {
        rawBitmap
    }

    val maxDim = 640
    val scale = minOf(
        1f,
        maxDim.toFloat() / maxOf(rotatedBitmap.width, rotatedBitmap.height).toFloat()
    )
    val scaledBitmap = if (scale < 1f) {
        val targetW = (rotatedBitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (rotatedBitmap.height * scale).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(rotatedBitmap, targetW, targetH, true).also {
            if (it !== rotatedBitmap) rotatedBitmap.recycle()
        }
    } else {
        rotatedBitmap
    }

    return try {
        val baos = ByteArrayOutputStream()
        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 65, baos)
        baos.toByteArray()
    } finally {
        scaledBitmap.recycle()
    }
}
