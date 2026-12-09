package com.marcosandriel.subwayautopilot2

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class AutoPilotService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false
    private var lastMove = 0L
    private var lane = 1
    private var nextEscapeIsJump = true
    @Volatile private var foregroundPackage: String? = null
    private val supportedGamePackages = setOf("ss.randomkzn.com", "com.kiloo.subwaysurf")

    override fun onServiceConnected() {
        super.onServiceConnected()
        foregroundPackage = rootInActiveWindow?.packageName?.toString()
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString()
        if (!packageName.isNullOrBlank()) {
            // Unity games can expose an empty accessibility node tree. Track the
            // foreground app from window events instead of relying only on rootInActiveWindow.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                foregroundPackage = packageName
            }
        }
    }

    override fun onInterrupt() {
        busy = false
        getSharedPreferences("pilot", MODE_PRIVATE).edit()
            .putBoolean("running", false).apply()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private val loop = object : Runnable {
        override fun run() {
            val running = getSharedPreferences("pilot", MODE_PRIVATE)
                .getBoolean("running", false)

            // A non-null root is useful as a secondary signal, but some Unity
            // fullscreen surfaces return no root node at all.
            val rootPackage = rootInActiveWindow?.packageName?.toString()
            if (!rootPackage.isNullOrBlank()) foregroundPackage = rootPackage

            val isGameVisible = foregroundPackage in supportedGamePackages
            if (running && isGameVisible && Build.VERSION.SDK_INT >= 30 && !busy) {
                busy = true
                takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val hardware = result.hardwareBuffer
                            try {
                                val bitmap = Bitmap.wrapHardwareBuffer(hardware, result.colorSpace)
                                if (bitmap != null) {
                                    try { analyze(bitmap) } finally { bitmap.recycle() }
                                }
                            } catch (_: Throwable) {
                                // A failed frame is skipped; the loop will retry.
                            } finally {
                                hardware.close()
                                busy = false
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            busy = false
                        }
                    })
            }
            // Android may reject screenshots requested too close together.
            handler.postDelayed(this, 700)
        }
    }

    private fun analyze(bitmap: Bitmap) {
        val now = System.currentTimeMillis()
        if (now - lastMove < 650) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return

        val scores = DoubleArray(3)
        for (i in 0..2) {
            val cx = (w * (0.25 + i * 0.25)).toInt().coerceIn(1, w - 2)
            var hazard = 0.0
            var samples = 0
            val yStart = (h * 0.56).toInt().coerceAtMost(h - 1)
            val yEnd = (h * 0.73).toInt().coerceAtMost(h - 1)
            for (yy in yStart..yEnd step 7) {
                for (xx in (cx - w / 18)..(cx + w / 18) step 7) {
                    if (xx !in 0 until w || yy !in 0 until h) continue
                    val color = bitmap.getPixel(xx, yy)
                    val r = Color.red(color)
                    val g = Color.green(color)
                    val b = Color.blue(color)
                    val max = maxOf(r, g, b)
                    val min = minOf(r, g, b)
                    val saturation = if (max == 0) 0 else (max - min) * 100 / max
                    hazard += (if (saturation > 55) 1.0 else 0.0) +
                        (if (max < 65) 0.7 else 0.0)
                    samples++
                }
            }
            scores[i] = if (samples == 0) 1.0 else hazard / samples
        }

        val currentRisk = scores[lane]
        val safestLane = scores.indices.minByOrNull { scores[it] } ?: lane
        if (currentRisk > 0.24 && safestLane != lane &&
            scores[safestLane] < currentRisk * 0.78) {
            swipe(if (safestLane < lane) -1 else 1)
            lane = safestLane
            lastMove = now
        } else if (currentRisk > 0.34) {
            if (nextEscapeIsJump) jump() else slide()
            nextEscapeIsJump = !nextEscapeIsJump
            lastMove = now
        }
    }

    private fun swipe(direction: Int) {
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        val path = Path().apply {
            moveTo(width * 0.5f, height * 0.72f)
            lineTo(width * 0.5f + direction * width * 0.24f, height * 0.72f)
        }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 120))
            .build(), null, null)
    }

    private fun jump() = verticalSwipe(up = true)
    private fun slide() = verticalSwipe(up = false)

    private fun verticalSwipe(up: Boolean) {
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        val startY = if (up) height * 0.78f else height * 0.43f
        val endY = if (up) height * 0.43f else height * 0.78f
        val path = Path().apply {
            moveTo(width * 0.5f, startY)
            lineTo(width * 0.5f, endY)
        }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 150))
            .build(), null, null)
    }
}
