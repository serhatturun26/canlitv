package com.mlmacro.adaptive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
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
    private lateinit var engine: LearningMacroEngine

    private var lastState: String? = null
    private var lastAction: MacroAction? = null
    private var lastSampleMetric: Double? = null

    private val sampleActions = listOf(
        MacroAction(id = "skill_1", x = 1820f, y = 860f, delayMs = 900L),
        MacroAction(id = "skill_2", x = 1940f, y = 710f, delayMs = 900L),
        MacroAction(id = "basic_or_heal", x = 2060f, y = 940f, delayMs = 1100L)
    )

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            val frame = ScreenCaptureManager.acquireLatestBitmap()
            val metric = readRegionBrightness(frame, normX = 0.18f, normY = 0.08f)
            frame?.recycle()

            val stateKey = classifyState(metric)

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

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        engine = LearningMacroEngine(sampleActions, WeightStorage(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!::engine.isInitialized) {
            engine = LearningMacroEngine(sampleActions, WeightStorage(this))
        }
        when (intent?.action) {
            ACTION_START -> startMacro()
            ACTION_STOP -> stopMacro()
        }
        return START_STICKY
    }

    private fun readRegionBrightness(bitmap: Bitmap?, normX: Float, normY: Float): Double {
        if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) {
            return 0.5
        }
        val px = (bitmap.width * normX).roundToInt().coerceIn(0, bitmap.width - 1)
        val py = (bitmap.height * normY).roundToInt().coerceIn(0, bitmap.height - 1)
        val pixel = bitmap.getPixel(px, py)
        return (0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)) / 255.0
    }

    private fun classifyState(brightness: Double): String {
        return when {
            brightness < 0.35 -> "LOW_SIGNAL"
            brightness < 0.70 -> "MID_SIGNAL"
            else -> "HIGH_SIGNAL"
        }
    }

    fun tapAt(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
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

    fun isMacroRunning(): Boolean = isRunning

    fun getLearningSummary(): String {
        return if (::engine.isInitialized) engine.getBestSummary() else "Servis hazır değil."
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopMacro()
    }

    override fun onDestroy() {
        stopMacro()
        if (instance == this) instance = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.mlmacro.adaptive.START"
        const val ACTION_STOP = "com.mlmacro.adaptive.STOP"
        private var instance: MlAdaptiveMacroService? = null

        fun getInstance(): MlAdaptiveMacroService? = instance
    }
}
