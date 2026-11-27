package com.mlmacro.adaptive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlin.math.roundToInt

class MlAdaptiveMacroService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false

    // Örnek koordinatlar: cihaz çözünürlüğüne göre yetenek / iksir / aksiyon noktalarıyla güncellenmeli
    private val sampleActions = listOf(
        MacroAction(id = "skill_1", x = 1820f, y = 860f, delayMs = 900L),
        MacroAction(id = "skill_2", x = 1940f, y = 710f, delayMs = 900L),
        MacroAction(id = "basic_or_heal", x = 2060f, y = 940f, delayMs = 1100L)
    )

    private val engine = LearningMacroEngine(sampleActions)
    private var lastState: String? = null
    private var lastAction: MacroAction? = null
    private var lastSampleMetric: Double? = null

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            // MediaProjection karesi bağlandığında gerçek Bitmap ile değiştirilir
            val currentFrame: Bitmap? = null
            val metric = readRegionBrightness(currentFrame, normX = 0.18f, normY = 0.08f)
            val stateKey = classifyState(metric)

            // Önceki aksiyonun ekran metriğine etkisini ödül/ceza olarak hesapla
            val prevState = lastState
            val prevAction = lastAction
            val prevMetric = lastSampleMetric
            if (prevState != null && prevAction != null && prevMetric != null) {
                val delta = metric - prevMetric
                val reward = when {
                    delta > 0.03 -> 1.0
                    delta < -0.03 -> -1.0
                    else -> 0.1
                }
                engine.updateReward(prevState, prevAction.id, reward)
            }

            val nextAction = engine.selectAction(stateKey)
            tapAt(nextAction.x, nextAction.y)

            lastState = stateKey
            lastAction = nextAction
            lastSampleMetric = metric

            handler.postDelayed(this, nextAction.delayMs)
        }
    }

    private fun readRegionBrightness(bitmap: Bitmap?, normX: Float, normY: Float): Double {
        if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) {
            return 0.5
        }
        val px = (bitmap.width * normX).roundToInt().coerceIn(0, bitmap.width - 1)
        val py = (bitmap.height * normY).roundToInt().coerceIn(0, bitmap.height - 1)
        val pixel = bitmap.getPixel(px, py)
        val lum = (0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)) / 255.0
        return lum
    }

    private fun classifyState(brightness: Double): String {
        return when {
            brightness < 0.35 -> "LOW_SIGNAL"
            brightness < 0.70 -> "MID_SIGNAL"
            else -> "HIGH_SIGNAL"
        }
    }

    fun tapAt(x: Float, y: Float) {
        val path = Path().apply {
            moveTo(x, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()

        dispatchGesture(gesture, null, null)
    }

    fun startMacro() {
        if (isRunning) return
        isRunning = true
        handler.post(loopRunnable)
    }

    fun stopMacro() {
        isRunning = false
        handler.removeCallbacks(loopRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Oyun içi ekran geçişleri burada izlenebilir
    }

    override fun onInterrupt() {
        stopMacro()
    }

    override fun onDestroy() {
        stopMacro()
        super.onDestroy()
    }
}
