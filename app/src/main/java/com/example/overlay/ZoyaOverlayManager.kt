package com.example.overlay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.ZoyaForegroundService
import com.example.live.ZoyaState
import com.example.ui.CircuitSphereGeometry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

object ZoyaOverlayManager {

    private const val TAG = "ZoyaOverlay"
    private const val PREFS_NAME = "ZoyaPrefs"
    const val PREF_FLOATING_ORB_ENABLED = "floating_orb_enabled"
    private const val PREF_POS_X = "overlay_orb_x"
    private const val PREF_POS_Y = "overlay_orb_y"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var isAppInForeground: Boolean = true

    @Volatile
    private var isZoyaStarted: Boolean = false

    @Volatile
    private var manuallyDismissedInSession: Boolean = false

    @Volatile
    private var currentState: ZoyaState = ZoyaState.IDLE

    private var windowManager: WindowManager? = null
    private var orbView: SiriFloatingOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: SiriDismissTargetView? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    private fun isServiceCurrentlyActive(): Boolean {
        return isZoyaStarted || ZoyaForegroundService.activeService != null
    }

    fun isFloatingOrbEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_FLOATING_ORB_ENABLED, true)
    }

    fun setFloatingOrbEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_FLOATING_ORB_ENABLED, enabled).apply()
        if (!enabled) {
            hide()
        } else if (!isAppInForeground && isServiceCurrentlyActive() && canDrawOverlays(context)) {
            manuallyDismissedInSession = false
            show(context)
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun openOverlayPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open overlay settings", e)
        }
    }

    fun setServiceActive(context: Context, active: Boolean) {
        appContext = context.applicationContext
        isZoyaStarted = active
        if (!active) {
            manuallyDismissedInSession = false
            currentState = ZoyaState.IDLE
            hide()
        } else if (!isAppInForeground && isFloatingOrbEnabled(context) && canDrawOverlays(context) && !manuallyDismissedInSession) {
            show(context)
        }
    }

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        appContext = context.applicationContext
        isAppInForeground = inForeground
        if (inForeground) {
            manuallyDismissedInSession = false
            hide()
        } else {
            if (isServiceCurrentlyActive() && isFloatingOrbEnabled(context) && canDrawOverlays(context) && !manuallyDismissedInSession) {
                show(context)
            }
        }
    }

    fun updateState(state: ZoyaState) {
        currentState = state
        mainHandler.post {
            orbView?.setZoyaState(state)
        }
    }

    fun show(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        mainHandler.post {
            if (isAppInForeground || !isServiceCurrentlyActive() || !isFloatingOrbEnabled(ctx) || !canDrawOverlays(ctx)) {
                return@post
            }
            if (orbView != null) {
                orbView?.setZoyaState(currentState)
                return@post
            }

            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                windowManager = wm

                val density = ctx.resources.displayMetrics.density
                val orbSizePx = (104f * density).toInt()
                val (screenW, screenH) = getScreenBounds(wm)

                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val defaultX = ((screenW - orbSizePx) / 2f).toInt()
                val defaultY = (screenH - orbSizePx - (96f * density)).toInt().coerceAtLeast((40f * density).toInt())
                val savedX = prefs.getInt(PREF_POS_X, defaultX).coerceIn(0, (screenW - orbSizePx).coerceAtLeast(0))
                val savedY = prefs.getInt(PREF_POS_Y, defaultY).coerceIn(0, (screenH - orbSizePx).coerceAtLeast(0))

                val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    orbSizePx,
                    orbSizePx,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = savedX
                    y = savedY
                }

                val view = SiriFloatingOrbView(
                    context = ctx,
                    initialState = currentState,
                    onDragStart = { showDismissTarget(ctx, wm, overlayType, screenW, screenH) },
                    onDragMove = { dx, dy -> moveOrbBy(ctx, wm, dx, dy, screenW, screenH, orbSizePx) },
                    onDragEnd = { finishedInDismiss ->
                        hideDismissTarget(wm)
                        if (finishedInDismiss) {
                            manuallyDismissedInSession = true
                            hide()
                        } else {
                            saveOrbPosition(ctx)
                        }
                    },
                    onTap = { handleOrbTap(ctx) }
                )

                wm.addView(view, params)
                orbView = view
                orbParams = params
            } catch (e: Exception) {
                Log.e(TAG, "Unable to attach Siri floating orb", e)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            val wm = windowManager ?: return@post
            dismissTargetView?.let { target ->
                try {
                    wm.removeViewImmediate(target)
                } catch (_: Exception) {
                    try {
                        wm.removeView(target)
                    } catch (_: Exception) {}
                }
            }
            dismissTargetView = null
            dismissParams = null

            orbView?.let { orb ->
                try {
                    wm.removeViewImmediate(orb)
                } catch (_: Exception) {
                    try {
                        wm.removeView(orb)
                    } catch (_: Exception) {}
                }
            }
            orbView = null
            orbParams = null
        }
    }

    private fun showDismissTarget(
        ctx: Context,
        wm: WindowManager,
        overlayType: Int,
        screenW: Int,
        screenH: Int
    ) {
        if (dismissTargetView != null) return
        try {
            val density = ctx.resources.displayMetrics.density
            val targetSizePx = (68f * density).toInt()
            val params = WindowManager.LayoutParams(
                targetSizePx,
                targetSizePx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((screenW - targetSizePx) / 2f).toInt()
                y = (screenH - targetSizePx - (42f * density)).toInt().coerceAtLeast(0)
            }
            val target = SiriDismissTargetView(ctx)
            wm.addView(target, params)
            dismissTargetView = target
            dismissParams = params
        } catch (e: Exception) {
            Log.e(TAG, "Error showing dismiss target", e)
        }
    }

    private fun hideDismissTarget(wm: WindowManager) {
        dismissTargetView?.let { target ->
            try {
                wm.removeViewImmediate(target)
            } catch (_: Exception) {
                try {
                    wm.removeView(target)
                } catch (_: Exception) {}
            }
        }
        dismissTargetView = null
        dismissParams = null
    }

    private fun moveOrbBy(
        ctx: Context,
        wm: WindowManager,
        dx: Int,
        dy: Int,
        screenW: Int,
        screenH: Int,
        orbSizePx: Int
    ): Boolean {
        val view = orbView ?: return false
        val params = orbParams ?: return false
        params.x = (params.x + dx).coerceIn(0, (screenW - orbSizePx).coerceAtLeast(0))
        params.y = (params.y + dy).coerceIn(0, (screenH - orbSizePx).coerceAtLeast(0))
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {}

        val dParams = dismissParams
        val dView = dismissTargetView
        if (dParams != null && dView != null) {
            val orbCenterX = params.x + orbSizePx * 0.5f
            val orbCenterY = params.y + orbSizePx * 0.5f
            val targetCenterX = dParams.x + dParams.width * 0.5f
            val targetCenterY = dParams.y + dParams.height * 0.5f
            val hitRadius = 62f * ctx.resources.displayMetrics.density
            val isHovering = hypot(orbCenterX - targetCenterX, orbCenterY - targetCenterY) <= hitRadius
            dView.setDismissActive(isHovering)
            return isHovering
        }
        return false
    }

    private fun saveOrbPosition(ctx: Context) {
        val params = orbParams ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_POS_X, params.x)
            .putInt(PREF_POS_Y, params.y)
            .apply()
    }

    private fun handleOrbTap(ctx: Context) {
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null) {
            if (ZoyaForegroundService.currentState == ZoyaState.IDLE) {
                activeService.reconnectSession()
            } else {
                openZoyaApp(ctx)
            }
            return
        }

        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedKey = (prefs.getString("api_key", "") ?: "").trim()
        val buildKey = BuildConfig.GEMINI_API_KEY.trim().takeIf {
            it.isNotEmpty() && it != "MY_GEMINI_API_KEY" && it != "YOUR_API_KEY"
        } ?: ""
        val hasApiKey = storedKey.isNotEmpty() || buildKey.isNotEmpty()
        val hasMic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (hasApiKey && hasMic) {
            try {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, ZoyaForegroundService::class.java)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Falling back to opening MainActivity from orb tap", e)
                openZoyaApp(ctx)
            }
        } else {
            openZoyaApp(ctx)
        }
    }

    private fun openZoyaApp(ctx: Context) {
        try {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open MainActivity from orb", e)
        }
    }

    private fun getScreenBounds(wm: WindowManager): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }
}

/**
 * Hardware-accelerated 120 FPS floating Siri-style Zoya 3D Circuit-Maze Sphere View.
 * Precomputes Paint objects and shaders outside onDraw so frame rendering stays zero-allocation.
 */
private class SiriFloatingOrbView(
    context: Context,
    initialState: ZoyaState,
    private val onDragStart: () -> Unit,
    private val onDragMove: (dx: Int, dy: Int) -> Boolean,
    private val onDragEnd: (finishedInDismiss: Boolean) -> Unit,
    private val onTap: () -> Unit
) : View(context), Choreographer.FrameCallback {

    private val geometry = CircuitSphereGeometry()
    private val choreographer = Choreographer.getInstance()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var state: ZoyaState = initialState
    private var isRunning = false
    private var lastFrameNanos = 0L

    private var yaw = 0f
    private var pulse = 0f
    private var entryProgress = 0f
    private var currentSpeed = speedFor(initialState)
    private var currentScale = scaleFor(initialState)

    private var currentLineColor = lineColorFor(initialState)
    private var currentHaloColor = haloColorFor(initialState)
    private var currentSiriEdgeColor = siriEdgeColorFor(initialState)

    private val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(232, 9, 13, 24)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val outerSiriRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * resources.displayMetrics.density
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nodeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val nodeCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * resources.displayMetrics.density
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.8f * resources.displayMetrics.density
    }

    private var cachedCenterX = 0f
    private var cachedCenterY = 0f
    private var cachedRadius = 0f
    private var lastShaderState: ZoyaState? = null
    private var ambientShader: RadialGradient? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downTimeMs = 0L
    private var isDragging = false
    private var hoveringDismiss = false

    fun setZoyaState(newState: ZoyaState) {
        state = newState
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        entryProgress = 0f
        lastFrameNanos = 0L
        if (!isRunning) {
            isRunning = true
            choreographer.postFrameCallback(this)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isRunning = false
        choreographer.removeFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedCenterX = w * 0.5f
        cachedCenterY = h * 0.5f
        cachedRadius = min(w, h) * 0.5f
        rebuildAmbientShader()
    }

    private fun rebuildAmbientShader() {
        if (cachedRadius <= 0f) return
        lastShaderState = state
        val halo = haloColorFor(state)
        val siri = siriEdgeColorFor(state)
        ambientShader = RadialGradient(
            cachedCenterX,
            cachedCenterY,
            cachedRadius,
            intArrayOf(
                withAlpha(siri, 115),
                withAlpha(halo, 70),
                withAlpha(siri, 20),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.45f, 0.72f, 0.88f, 1.0f),
            Shader.TileMode.CLAMP
        )
        ambientPaint.shader = ambientShader
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isRunning) return
        if (lastFrameNanos != 0L) {
            val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)

            if (entryProgress < 1f) {
                entryProgress = (entryProgress + dt * 3.8f).coerceAtMost(1f)
            }

            val blend = (dt * 6f).coerceIn(0f, 1f)
            currentSpeed += (speedFor(state) - currentSpeed) * blend
            currentScale += (scaleFor(state) - currentScale) * blend

            currentLineColor = lerpColor(currentLineColor, lineColorFor(state), blend)
            currentHaloColor = lerpColor(currentHaloColor, haloColorFor(state), blend)
            currentSiriEdgeColor = lerpColor(currentSiriEdgeColor, siriEdgeColorFor(state), blend)

            yaw = (yaw + dt * currentSpeed) % (200f * PI.toFloat())
            pulse = (pulse + dt * 2.6f) % (2f * PI.toFloat())

            if (lastShaderState != state) {
                rebuildAmbientShader()
            }
            invalidate()
        }
        lastFrameNanos = frameTimeNanos
        choreographer.postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = cachedCenterX
        val cy = cachedCenterY
        val minDim = min(width, height).toFloat()
        if (minDim <= 0f) return

        // Smooth overshoot spring curve for entry
        val t = entryProgress
        val springEntry = if (t >= 1f) 1f else {
            val inv = t - 1f
            1f + 2.4f * inv * inv * inv + 1.4f * inv * inv
        }

        val density = resources.displayMetrics.density
        val breathing = 1f + when (state) {
            ZoyaState.SPEAKING -> 0.045f * sin(pulse * 2.2f)
            ZoyaState.LISTENING -> 0.028f * sin(pulse * 1.4f)
            else -> 0.014f * sin(pulse)
        }

        val glassRadius = minDim * 0.37f * currentScale * springEntry * breathing
        val sphereRadius = minDim * 0.255f * currentScale * springEntry * breathing

        // 1. Siri-style outer luminous ambient glow
        ambientPaint.alpha = (180 + (55 * (0.5f + 0.5f * sin(pulse)))).toInt().coerceIn(120, 245)
        canvas.drawCircle(cx, cy, cachedRadius * springEntry, ambientPaint)

        // 2. Pulsing Siri halo ring outside glass orb
        val haloPulseRadius = glassRadius * (1.07f + 0.04f * sin(pulse * 1.5f))
        outerSiriRingPaint.color = withAlpha(
            currentSiriEdgeColor,
            if (state == ZoyaState.SPEAKING || state == ZoyaState.LISTENING) 145 else 85
        )
        canvas.drawCircle(cx, cy, haloPulseRadius, outerSiriRingPaint)

        // 3. Frosted Obsidian Glass Sphere backing (keeps orb crisp over bright apps)
        canvas.drawCircle(cx, cy, glassRadius, glassFillPaint)
        rimPaint.color = withAlpha(currentLineColor, 165)
        canvas.drawCircle(cx, cy, glassRadius, rimPaint)

        // 4. 3D Rotating Circuit-Maze Sphere (Zero allocation)
        val tiltX = 0.28f
        val cosTilt = cos(tiltX)
        val sinTilt = sin(tiltX)
        val cosYaw = cos(yaw)
        val sinYaw = sin(yaw)

        val segs = geometry.segments
        val frontStroke = 1.2f * density
        val backStroke = 0.75f * density

        // Back-hemisphere traces
        linePaint.strokeWidth = backStroke
        var idx = 0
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
            if (avgZ < 0f) {
                val alphaF = (0.12f + (avgZ + 1f) * 0.14f).coerceIn(0.10f, 0.26f)
                linePaint.color = withAlpha(currentLineColor, (alphaF * 255f).toInt())
                canvas.drawLine(
                    cx + rx1 * sphereRadius,
                    cy - ty1 * sphereRadius,
                    cx + rx2 * sphereRadius,
                    cy - ty2 * sphereRadius,
                    linePaint
                )
            }
        }

        // Front-hemisphere luminous traces
        linePaint.strokeWidth = frontStroke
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
                val alphaF = (0.42f + avgZ * 0.55f).coerceIn(0.42f, 0.97f)
                linePaint.color = withAlpha(currentLineColor, (alphaF * 255f).toInt())
                canvas.drawLine(
                    cx + rx1 * sphereRadius,
                    cy - ty1 * sphereRadius,
                    cx + rx2 * sphereRadius,
                    cy - ty2 * sphereRadius,
                    linePaint
                )
            }
        }

        // Glowing junction nodes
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
                val sx = cx + rx * sphereRadius
                val sy = cy - ty * sphereRadius
                val depthAlpha = ((tz + 0.15f) / 1.15f).coerceIn(0.15f, 1f)
                val twinkle = 0.78f + 0.22f * sin(pulse + nIdx)

                if (weight > 1.5f) {
                    nodeHaloPaint.color = withAlpha(Color.WHITE, (0.26f * depthAlpha * twinkle * 255f).toInt())
                    canvas.drawCircle(sx, sy, 4.8f * density, nodeHaloPaint)
                    nodeCorePaint.color = withAlpha(Color.WHITE, (0.96f * depthAlpha * 255f).toInt())
                    canvas.drawCircle(sx, sy, 2.0f * density, nodeCorePaint)
                } else {
                    nodeCorePaint.color = withAlpha(Color.WHITE, (0.85f * depthAlpha * twinkle * 255f).toInt())
                    canvas.drawCircle(sx, sy, 1.3f * density, nodeCorePaint)
                }
            }
        }

        // 3 Tilted precision orbital tick-mark rings
        for (rIndex in 0 until 3) {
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
            val baseRingColor = if (rIndex == 0) currentLineColor else currentHaloColor

            var prevX = 0f
            var prevY = 0f
            for (k in 0..steps) {
                val lx = rCos[k] * cSpin - rSin[k] * sSpin
                val ly = rCos[k] * sSpin + rSin[k] * cSpin
                val yA = ly * cA
                val zA = ly * sA
                val fx = lx * cB - yA * sB
                val fy = lx * sB + yA * cB

                val sx = cx + fx * ringRadius
                val sy = cy - fy * ringRadius
                if (k > 0) {
                    val depthAlpha = (0.28f + ((zA + 1f) * 0.5f) * 0.34f).coerceIn(0.20f, 0.62f)
                    ringPaint.color = withAlpha(baseRingColor, (depthAlpha * 255f).toInt())
                    canvas.drawLine(prevX, prevY, sx, sy, ringPaint)
                }
                prevX = sx
                prevY = sy
            }

            val tCos = geometry.tickCos
            val tSin = geometry.tickSin
            val tLen = geometry.tickLength
            for (tIdx in tCos.indices step 2) {
                val lx = tCos[tIdx] * cSpin - tSin[tIdx] * sSpin
                val ly = tCos[tIdx] * sSpin + tSin[tIdx] * cSpin
                val yA = ly * cA
                val zA = ly * sA
                val fx = lx * cB - yA * sB
                val fy = lx * sB + yA * cB

                val innerScale = 1f - tLen[tIdx]
                val tickAlpha = (0.24f + ((zA + 1f) * 0.5f) * 0.42f).coerceIn(0.20f, 0.66f)
                tickPaint.color = withAlpha(Color.WHITE, (tickAlpha * 255f).toInt())
                canvas.drawLine(
                    cx + fx * ringRadius,
                    cy - fy * ringRadius,
                    cx + fx * (ringRadius * innerScale),
                    cy - fy * (ringRadius * innerScale),
                    tickPaint
                )
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                downTimeMs = event.eventTime
                isDragging = false
                hoveringDismiss = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val totalDist = hypot(event.rawX - downRawX, event.rawY - downRawY)
                if (!isDragging && totalDist > touchSlop) {
                    isDragging = true
                    onDragStart()
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    val nowHovering = onDragMove(dx, dy)
                    if (nowHovering != hoveringDismiss) {
                        hoveringDismiss = nowHovering
                        if (nowHovering) {
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    onDragEnd(hoveringDismiss)
                } else if (event.eventTime - downTimeMs < 400L) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onTap()
                }
                isDragging = false
                hoveringDismiss = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    onDragEnd(false)
                }
                isDragging = false
                hoveringDismiss = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private fun speedFor(state: ZoyaState): Float = when (state) {
            ZoyaState.IDLE -> 0.45f
            ZoyaState.LISTENING -> 0.92f
            ZoyaState.THINKING -> 1.65f
            ZoyaState.SPEAKING -> 1.32f
        }

        private fun scaleFor(state: ZoyaState): Float = when (state) {
            ZoyaState.IDLE -> 0.96f
            ZoyaState.LISTENING -> 1.02f
            ZoyaState.THINKING -> 1.00f
            ZoyaState.SPEAKING -> 1.06f
        }

        private fun lineColorFor(state: ZoyaState): Int = when (state) {
            ZoyaState.IDLE -> Color.rgb(183, 148, 244)
            ZoyaState.LISTENING -> Color.rgb(214, 188, 250)
            ZoyaState.THINKING -> Color.rgb(252, 211, 77)
            ZoyaState.SPEAKING -> Color.rgb(165, 243, 252)
        }

        private fun haloColorFor(state: ZoyaState): Int = when (state) {
            ZoyaState.IDLE -> Color.rgb(159, 122, 234)
            ZoyaState.LISTENING -> Color.rgb(56, 189, 248)
            ZoyaState.THINKING -> Color.rgb(245, 158, 11)
            ZoyaState.SPEAKING -> Color.rgb(52, 211, 153)
        }

        private fun siriEdgeColorFor(state: ZoyaState): Int = when (state) {
            ZoyaState.IDLE -> Color.rgb(129, 140, 248)
            ZoyaState.LISTENING -> Color.rgb(56, 189, 248)
            ZoyaState.THINKING -> Color.rgb(244, 114, 182)
            ZoyaState.SPEAKING -> Color.rgb(45, 212, 191)
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(
                alpha.coerceIn(0, 255),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
        }

        private fun lerpColor(from: Int, to: Int, t: Float): Int {
            val f = t.coerceIn(0f, 1f)
            val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * f).toInt()
            val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * f).toInt()
            val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f).toInt()
            return Color.rgb(r, g, b)
        }
    }
}

/**
 * Floating circular dismiss target ("×") shown at bottom-center only while dragging the Siri Orb.
 */
private class SiriDismissTargetView(context: Context) : View(context) {
    private var dismissActive = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.4f * resources.displayMetrics.density
        color = Color.WHITE
    }

    fun setDismissActive(isHovering: Boolean) {
        if (dismissActive != isHovering) {
            dismissActive = isHovering
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = min(width, height) * (if (dismissActive) 0.44f else 0.37f)

        bgPaint.color = if (dismissActive) Color.argb(230, 220, 38, 38) else Color.argb(215, 16, 20, 34)
        borderPaint.color = if (dismissActive) Color.argb(255, 254, 202, 202) else Color.argb(140, 255, 255, 255)

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, borderPaint)

        val d = radius * 0.34f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, crossPaint)
        canvas.drawLine(cx - d, cy + d, cx + d, cy - d, crossPaint)
    }
}
