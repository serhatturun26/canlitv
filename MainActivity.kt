package com.mlmacro.adaptive

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvWeights: TextView

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenCaptureManager.start(this, result.resultCode, result.data!!)
            val intent = Intent(this, MlAdaptiveMacroService::class.java).apply {
                action = MlAdaptiveMacroService.ACTION_START
            }
            startService(intent)
            tvStatus.text = "Durum: Çalışıyor"
        } else {
            tvStatus.text = "Durum: Ekran yakalama izni verilmedi"
        }
        refreshWeights()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvWeights = findViewById(R.id.tvWeights)

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener {
            if (!isAccessibilityEnabled()) {
                tvStatus.text = "Durum: Önce Erişilebilirlik Servisini aç"
                return@setOnClickListener
            }
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(manager.createScreenCaptureIntent())
        }

        findViewById<Button>(R.id.btnStop).setOnClickListener {
            val intent = Intent(this, MlAdaptiveMacroService::class.java).apply {
                action = MlAdaptiveMacroService.ACTION_STOP
            }
            startService(intent)
            ScreenCaptureManager.stop()
            tvStatus.text = "Durum: Durduruldu"
            refreshWeights()
        }
    }

    override fun onResume() {
        super.onResume()
        val running = MlAdaptiveMacroService.getInstance()?.isMacroRunning() == true
        tvStatus.text = when {
            running -> "Durum: Çalışıyor"
            isAccessibilityEnabled() -> "Durum: Erişilebilirlik aktif, başlatmaya hazır"
            else -> "Durum: Erişilebilirlik izni gerekli"
        }
        refreshWeights()
    }

    private fun refreshWeights() {
        tvWeights.text = MlAdaptiveMacroService.getInstance()?.getLearningSummary()
            ?: WeightStorage(this).load().entries.joinToString("\n") { (state, map) ->
                val best = map.maxByOrNull { it.value }
                "$state -> ${best?.key ?: "-"} (${String.format("%.2f", best?.value ?: 0.0)})"
            }.ifBlank { "Henüz öğrenilmiş veri yok." }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.contains("$packageName/${MlAdaptiveMacroService::class.java.canonicalName}") ||
            enabledServices.contains("$packageName/.MlAdaptiveMacroService")
    }
}
