package com.marcosandriel.subwayautopilot2

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.GestureDescription
import kotlin.math.abs

class AutoPilotService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false
    private var lastMove = 0L
    private var lane = 1
    private var lastShot = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.post(loop)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Captura periódica feita pelo loop para não depender de eventos específicos do jogo.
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
            val running = getSharedPreferences("pilot", MODE_PRIVATE).getBoolean("running", false)
            if (running && Build.VERSION.SDK_INT >= 30 && !busy) {
                busy = true
                takeScreenshot(display!!.displayId, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val hardware = result.hardwareBuffer
                        val bitmap = Bitmap.wrapHardwareBuffer(hardware, result.colorSpace)
                        hardware.close()
                        if (bitmap != null) {
                            try { analyze(bitmap) } finally { bitmap.recycle() }
                        }
                        busy = false
                    }
                    override fun onFailure(errorCode: Int) { busy = false }
                })
            }
            handler.postDelayed(this, 260)
        }
    }

    private fun analyze(bitmap: Bitmap) {
        val now = System.currentTimeMillis()
        if (now - lastMove < 650) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return

        // Amostra três faixas na região à frente do personagem.
        val scores = DoubleArray(3)
        for (i in 0..2) {
            val cx = (w * (0.25 + i * 0.25)).toInt().coerceIn(1, w - 2)
            var hazard = 0.0
            var samples = 0
            for (yy in (h * 0.56).toInt()..(h * 0.73).toInt() step 7) {
                for (xx in (cx - w / 18)..(cx + w / 18) step 7) {
                    if (xx !in 0 until w || yy !in 0 until h) continue
                    val c = bitmap.getPixel(xx, yy)
                    val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                    val max = maxOf(r, g, b); val min = minOf(r, g, b)
                    val saturation = if (max == 0) 0 else (max - min) * 100 / max
                    // Heurística visual genérica: áreas muito saturadas ou muito escuras
                    // podem ser obstáculos, mas também podem ser cenário.
                    hazard += (if (saturation > 55) 1.0 else 0.0) + (if (max < 65) 0.7 else 0.0)
                    samples++
                }
            }
            scores[i] = if (samples == 0) 1.0 else hazard / samples
        }

        val current = scores[lane]
        val bestLane = scores.indices.minByOrNull { scores[it] } ?: lane
        if (current > 0.24 && bestLane != lane && scores[bestLane] < current * 0.78) {
            val direction = if (bestLane < lane) -1 else 1
            swipe(direction)
            lane = bestLane
            lastMove = now
        } else if (current > 0.34) {
            // Sem faixa claramente livre: tenta pular como ação de evasão.
            jump()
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
        dispatchGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, 120)
        ).build(), null, null)
    }

    private fun jump() {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.78f)
            lineTo(w * 0.5f, h * 0.43f)
        }
        dispatchGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, 150)
        ).build(), null, null)
    }
}
