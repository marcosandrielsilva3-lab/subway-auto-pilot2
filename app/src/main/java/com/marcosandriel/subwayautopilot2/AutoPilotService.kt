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
    private val supportedGamePackages = setOf("ss.randomkzn.com", "com.kiloo.subwaysurf")

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.post(loop)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // O jogo é analisado em intervalos curtos pelo loop.
    }

    override fun onInterrupt() {
        busy = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private val loop = object : Runnable {
        override fun run() {
            val running = getSharedPreferences("pilot", MODE_PRIVATE)
                .getBoolean("running", false)
            val activePackage = rootInActiveWindow?.packageName?.toString()
            val isSubwaySurfers = activePackage in supportedGamePackages
            if (running && isSubwaySurfers && Build.VERSION.SDK_INT >= 30 && !busy) {
                busy = true
                takeScreenshot(display?.displayId ?: 0, mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val hardware = result.hardwareBuffer
                            try {
                                val bitmap = Bitmap.wrapHardwareBuffer(hardware, result.colorSpace)
                                if (bitmap != null) {
                                    try { analyze(bitmap) } finally { bitmap.recycle() }
                                }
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
            handler.postDelayed(this, 300)
        }
    }

    private fun analyze(bitmap: Bitmap) {
        val now = System.currentTimeMillis()
        if (now - lastMove < 650) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return

        // Amostragem heurística: ainda não é um detector treinado para reconhecer
        // cada obstáculo do Subway Surfers.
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
                    val c = bitmap.getPixel(xx, yy)
                    val r = Color.red(c)
                    val g = Color.green(c)
                    val b = Color.blue(c)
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

        val current = scores[lane]
        val bestLane = scores.indices.minByOrNull { scores[it] } ?: lane
        if (current > 0.24 && bestLane != lane && scores[bestLane] < current * 0.78) {
            swipe(if (bestLane < lane) -1 else 1)
            lane = bestLane
            lastMove = now
        } else if (current > 0.34) {
            if (nextEscapeIsJump) jump() else slide()
            nextEscapeIsJump = !nextEscapeIsJump
            lastMove = now
        }
    }

    private fun swipe(direction: Int) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val x = w * 0.5f
        val path = Path().apply {
            moveTo(x, h * 0.72f)
            lineTo(x + direction * w * 0.24f, h * 0.72f)
        }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 120))
            .build(), null, null)
    }

    private fun jump() = verticalSwipe(up = true)

    private fun slide() = verticalSwipe(up = false)

    private fun verticalSwipe(up: Boolean) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val startY = if (up) h * 0.78f else h * 0.43f
        val endY = if (up) h * 0.43f else h * 0.78f
        val path = Path().apply {
            moveTo(w * 0.5f, startY)
            lineTo(w * 0.5f, endY)
        }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 150))
            .build(), null, null)
    }
}
