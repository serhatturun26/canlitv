package com.tv2000.player.qr

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.tv2000.player.model.XtreamConfig
import org.json.JSONObject
import java.util.concurrent.Executors

sealed class QrImportPayload {
    data class M3u(val url: String) : QrImportPayload()
    data class Xtream(val config: XtreamConfig) : QrImportPayload()
}

private enum class QrFormMode {
    NONE,
    M3U8,
    XTREAM
}

@Composable
fun QrImportSection(
    onPayloadDetected: (QrImportPayload) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isScanning by remember { mutableStateOf(false) }
    var lastScannedRaw by remember { mutableStateOf("") }
    var activeFormMode by remember { mutableStateOf(QrFormMode.NONE) }

    var m3uInput by remember { mutableStateOf("") }
    var xtreamHostInput by remember { mutableStateOf("") }
    var xtreamUserInput by remember { mutableStateOf("") }
    var xtreamPassInput by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityLauncher(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            isScanning = true
        } else {
            onError("Kamera izni verilmedi. QR okutmak için kamera izni gereklidir.")
        }
    }

    fun startCameraScan() {
        lastScannedRaw = ""
        if (hasCameraPermission) {
            isScanning = true
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun processQrContent(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return

        // 1. JSON formatı kontrolü: {"type":"xtream","host":...,"username":...,"password":...} veya {"type":"m3u","url":...}
        if (trimmed.startsWith("{")) {
            try {
                val json = JSONObject(trimmed)
                val type = json.optString("type").lowercase()
                when (type) {
                    "xtream" -> {
                        val host = json.optString("host").trim()
                        val user = json.optString("username", json.optString("user")).trim()
                        val pass = json.optString("password", json.optString("pass")).trim()
                        xtreamHostInput = host
                        xtreamUserInput = user
                        xtreamPassInput = pass
                        activeFormMode = QrFormMode.XTREAM
                        if (host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                            onPayloadDetected(QrImportPayload.Xtream(XtreamConfig(host, user, pass)))
                        }
                        return
                    }
                    "m3u", "m3u8" -> {
                        val url = json.optString("url").trim()
                        m3uInput = url
                        activeFormMode = QrFormMode.M3U8
                        if (url.isNotBlank()) {
                            onPayloadDetected(QrImportPayload.M3u(url))
                        }
                        return
                    }
                }
            } catch (_: Exception) {
                // JSON değilse diğer formatlara devam et
            }
        }

        // 2. Özel şema / URL kontrolü:
        // Örn: 2000tv://import?mode=xtream veya xtream://host=...&user=...&pass=... veya m3u8://...
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()

        if (scheme == "2000tv" || scheme == "tv2000") {
            val mode = uri?.getQueryParameter("mode")?.lowercase() ?: uri?.host?.lowercase()
            if (mode == "xtream") {
                val host = uri?.getQueryParameter("host").orEmpty().trim()
                val user = (uri?.getQueryParameter("username") ?: uri?.getQueryParameter("user")).orEmpty().trim()
                val pass = (uri?.getQueryParameter("password") ?: uri?.getQueryParameter("pass")).orEmpty().trim()
                if (host.isNotBlank()) xtreamHostInput = host
                if (user.isNotBlank()) xtreamUserInput = user
                if (pass.isNotBlank()) xtreamPassInput = pass
                activeFormMode = QrFormMode.XTREAM
                if (host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                    onPayloadDetected(QrImportPayload.Xtream(XtreamConfig(host, user, pass)))
                }
                return
            } else if (mode == "m3u" || mode == "m3u8") {
                val url = uri?.getQueryParameter("url").orEmpty().trim()
                if (url.isNotBlank()) m3uInput = url
                activeFormMode = QrFormMode.M3U8
                if (url.isNotBlank()) {
                    onPayloadDetected(QrImportPayload.M3u(url))
                }
                return
            }
        }

        if (scheme == "xtream") {
            val host = uri?.getQueryParameter("host")
                ?: uri?.host?.let { h -> if (uri.port > 0) "http://$h:${uri.port}" else "http://$h" }
                ?: ""
            val user = (uri?.getQueryParameter("username") ?: uri?.getQueryParameter("user")).orEmpty().trim()
            val pass = (uri?.getQueryParameter("password") ?: uri?.getQueryParameter("pass")).orEmpty().trim()
            xtreamHostInput = host.trim()
            xtreamUserInput = user
            xtreamPassInput = pass
            activeFormMode = QrFormMode.XTREAM
            if (xtreamHostInput.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                onPayloadDetected(QrImportPayload.Xtream(XtreamConfig(xtreamHostInput, user, pass)))
            }
            return
        }

        // 3. Xtream query parametreleri içeren normal URL (username + password varsa)
        val qUser = uri?.getQueryParameter("username") ?: uri?.getQueryParameter("user")
        val qPass = uri?.getQueryParameter("password") ?: uri?.getQueryParameter("pass")
        if (!qUser.isNullOrBlank() && !qPass.isNullOrBlank() && uri != null) {
            val cleanHost = "${uri.scheme ?: "http"}://${uri.host}${if (uri.port > 0) ":${uri.port}" else ""}"
            xtreamHostInput = cleanHost
            xtreamUserInput = qUser.trim()
            xtreamPassInput = qPass.trim()
            activeFormMode = QrFormMode.XTREAM
            onPayloadDetected(QrImportPayload.Xtream(XtreamConfig(cleanHost, qUser.trim(), qPass.trim())))
            return
        }

        // 4. Düz M3U / M3U8 / yayın bağlantısı
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            m3uInput = trimmed
            activeFormMode = QrFormMode.M3U8
            onPayloadDetected(QrImportPayload.M3u(trimmed))
            return
        }

        // 5. Düz metin olarak "xtream" veya "m3u8" yazılmışsa ilgili yükleme formunu aç
        when (trimmed.lowercase()) {
            "xtream" -> activeFormMode = QrFormMode.XTREAM
            "m3u", "m3u8" -> activeFormMode = QrFormMode.M3U8
            else -> onError("QR içeriği tanınamadı: $trimmed")
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Üst aksiyon satırı: Telefon Kamerasıyla QR Okut + Manuel Form Seçimi
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = {
                    if (isScanning) isScanning = false else startCameraScan()
                },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1D4ED8),
                    contentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isScanning) Icons.Default.Close else Icons.Default.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isScanning) "Kamerayı Kapat" else "QR Kod Okut",
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    activeFormMode = if (activeFormMode == QrFormMode.XTREAM) QrFormMode.NONE else QrFormMode.XTREAM
                },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    1.dp,
                    if (activeFormMode == QrFormMode.XTREAM) Color(0xFFFBBF24) else Color(0xFF1E3A5F)
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (activeFormMode == QrFormMode.XTREAM) Color(0xFF162440) else Color(0xFF0E172A),
                    contentColor = Color(0xFFF8FAFC)
                )
            ) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Xtream", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = {
                    activeFormMode = if (activeFormMode == QrFormMode.M3U8) QrFormMode.NONE else QrFormMode.M3U8
                },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    1.dp,
                    if (activeFormMode == QrFormMode.M3U8) Color(0xFF38BDF8) else Color(0xFF1E3A5F)
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (activeFormMode == QrFormMode.M3U8) Color(0xFF162440) else Color(0xFF0E172A),
                    contentColor = Color(0xFFF8FAFC)
                )
            ) {
                Icon(Icons.Default.Link, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("M3U8", fontWeight = FontWeight.Bold)
            }
        }

        // Kamera Önizleme Alanı (QR Okutulduğunda otomatik kapanır ve ilgili yükleme alanını açar)
        if (isScanning && hasCameraPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(185.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
            ) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = androidx.camera.view.PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        val executor = Executors.newSingleThreadExecutor()
                        val scanner = BarcodeScanning.getClient()

                        cameraProviderFuture.addListener({
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }

                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(executor) { imageProxy ->
                                @androidx.camera.core.ExperimentalGetImage
                                val mediaImage = imageProxy.image
                                if (mediaImage != null) {
                                    val image = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    scanner.process(image)
                                        .addOnSuccessListener { barcodes ->
                                            val qr = barcodes.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }
                                            val raw = qr?.rawValue
                                            if (!raw.isNullOrBlank() && raw != lastScannedRaw) {
                                                lastScannedRaw = raw
                                                isScanning = false
                                                processQrContent(raw)
                                            }
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                } else {
                                    imageProxy.close()
                                }
                            }

                            runCatching {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                            }
                        }, ContextCompat.getMainExecutor(ctx))

                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "QR kodu kameraya tutun; Xtream veya M3U8 yükleme alanı açılacak",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // QR okutulduktan sonra açılan XTREAM yükleme alanı
        if (activeFormMode == QrFormMode.XTREAM) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF060B16),
                border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = "Xtream Codes Yükleme Alanı",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = xtreamHostInput,
                        onValueChange = { xtreamHostInput = it },
                        label = { Text("Sunucu URL (ör. http://panel.com:8080)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = xtreamUserInput,
                            onValueChange = { xtreamUserInput = it },
                            label = { Text("Kullanıcı Adı") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = xtreamPassInput,
                            onValueChange = { xtreamPassInput = it },
                            label = { Text("Şifre") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            if (xtreamHostInput.isBlank() || xtreamUserInput.isBlank() || xtreamPassInput.isBlank()) {
                                onError("Lütfen Sunucu URL, Kullanıcı Adı ve Şifre alanlarını doldurun.")
                            } else {
                                onPayloadDetected(
                                    QrImportPayload.Xtream(
                                        XtreamConfig(
                                            host = xtreamHostInput.trim(),
                                            username = xtreamUserInput.trim(),
                                            password = xtreamPassInput.trim()
                                        )
                                    )
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1D4ED8),
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Xtream Listesini Yükle", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // QR okutulduktan sonra açılan M3U8 yükleme alanı
        if (activeFormMode == QrFormMode.M3U8) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF060B16),
                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = "M3U8 / M3U Yükleme Alanı",
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = m3uInput,
                        onValueChange = { m3uInput = it },
                        label = { Text("M3U8 veya M3U Bağlantısı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (m3uInput.isBlank()) {
                                onError("Lütfen geçerli bir M3U8 veya M3U adresi girin.")
                            } else {
                                onPayloadDetected(QrImportPayload.M3u(m3uInput.trim()))
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1D4ED8),
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("M3U8 Listesini Yükle", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
