package com.tv2000.player.qr

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.tv2000.player.model.XtreamConfig
import org.json.JSONObject
import java.util.concurrent.Executors

sealed interface QrImportPayload {
    data class M3u(val url: String) : QrImportPayload
    data class Xtream(val config: XtreamConfig) : QrImportPayload
}

object QrPlaylistParser {

    fun parse(rawContent: String): QrImportPayload? {
        val text = rawContent.trim()
        if (text.isEmpty()) return null

        // 1. JSON formatı: {"type":"xtream","host":"...","user":"...","pass":"..."}
        if (text.startsWith("{")) {
            return try {
                val obj = JSONObject(text)
                val host = obj.optString("host", obj.optString("url", "")).trim()
                val user = obj.optString("user", obj.optString("username", "")).trim()
                val pass = obj.optString("pass", obj.optString("password", "")).trim()
                if (host.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) {
                    QrImportPayload.Xtream(XtreamConfig(host, user, pass))
                } else {
                    val m3u = obj.optString("m3u", obj.optString("m3u8", "")).trim()
                    if (m3u.isNotEmpty()) QrImportPayload.M3u(m3u) else null
                }
            } catch (_: Exception) {
                null
            }
        }

        // 2. Xtream get.php veya panel_api.php linki
        if (text.contains("get.php", ignoreCase = true) || text.contains("player_api.php", ignoreCase = true)) {
            return try {
                val uri = Uri.parse(text)
                val user = uri.getQueryParameter("username")?.trim().orEmpty()
                val pass = uri.getQueryParameter("password")?.trim().orEmpty()
                val scheme = uri.scheme?.takeIf { it.isNotBlank() } ?: "http"
                val hostName = uri.host?.takeIf { it.isNotBlank() } ?: return QrImportPayload.M3u(text)
                val portPart = if (uri.port != -1) ":${uri.port}" else ""
                if (user.isNotEmpty() && pass.isNotEmpty()) {
                    QrImportPayload.Xtream(
                        XtreamConfig(
                            host = "$scheme://$hostName$portPart",
                            username = user,
                            password = pass
                        )
                    )
                } else {
                    QrImportPayload.M3u(text)
                }
            } catch (_: Exception) {
                QrImportPayload.M3u(text)
            }
        }

        // 3. Doğrudan M3U / M3U8 / yayın URL'si
        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            return QrImportPayload.M3u(text)
        }

        return null
    }
}

@Composable
fun QrImportSection(
    onPayloadDetected: (QrImportPayload) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var showScanner by remember { mutableStateOf(false) }
    var manualQrText by remember { mutableStateOf("") }
    var isScanBtnFocused by remember { mutableStateOf(false) }
    var isApplyBtnFocused by remember { mutableStateOf(false) }

    val hasCameraPermission by remember(showScanner) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showScanner = true
        } else {
            onError("QR kod okutmak için kamera izni verilmedi. Kodu aşağıya yapıştırabilirsin.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF141923))
            .border(1.dp, Color(0xFF263042), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.QrCode2,
                    contentDescription = null,
                    tint = Color(0xFFF59E0B)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "QR Kod ile Liste Yükle",
                    color = Color(0xFFF8FAFC),
                    fontWeight = FontWeight.Bold
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isScanBtnFocused) Color(0xFF1C2434) else Color(0xFF0B0F17))
                    .border(
                        width = if (isScanBtnFocused) 2.dp else 1.dp,
                        color = if (isScanBtnFocused) Color(0xFFF59E0B) else Color(0xFF38BDF8),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .onFocusChanged { isScanBtnFocused = it.isFocused }
                    .focusable()
                    .clickable {
                        if (showScanner) {
                            showScanner = false
                        } else if (hasCameraPermission) {
                            showScanner = true
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (showScanner) Icons.Default.Close else Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (showScanner) "Kapat" else "Kamerayla Tara",
                        color = Color(0xFFF8FAFC),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (showScanner) {
            Spacer(modifier = Modifier.height(10.dp))
            CameraQrScannerBox(
                onCodeScanned = { code ->
                    val parsed = QrPlaylistParser.parse(code)
                    if (parsed != null) {
                        showScanner = false
                        onPayloadDetected(parsed)
                    } else {
                        showScanner = false
                        onError("QR içeriği M3U8 veya Xtream formatında tanınamadı.")
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = manualQrText,
            onValueChange = { manualQrText = it },
            label = { Text("QR Kod Metni / M3U8 Linki / Xtream JSON") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color(0xFFF8FAFC),
                unfocusedTextColor = Color(0xFFF8FAFC),
                focusedBorderColor = Color(0xFFF59E0B),
                unfocusedBorderColor = Color(0xFF263042),
                focusedLabelColor = Color(0xFFF59E0B),
                unfocusedLabelColor = Color(0xFF94A3B8),
                cursorColor = Color(0xFFF59E0B),
                focusedContainerColor = Color(0xFF0B0F17),
                unfocusedContainerColor = Color(0xFF0B0F17)
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                val parsed = QrPlaylistParser.parse(manualQrText)
                if (parsed != null) {
                    onPayloadDetected(parsed)
                } else {
                    onError("Geçerli bir M3U8 bağlantısı veya Xtream QR verisi girin.")
                }
            },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF38BDF8),
                contentColor = Color(0xFF090C12)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .onFocusChanged { isApplyBtnFocused = it.isFocused }
                .then(
                    if (isApplyBtnFocused) {
                        Modifier.border(2.dp, Color(0xFFF59E0B), RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    }
                )
        ) {
            Text(text = "QR Verisinden Listeyi Yükle", fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraQrScannerBox(
    onCodeScanned: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var alreadyHandled by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .border(BorderStroke(1.5.dp, Color(0xFF38BDF8)), RoundedCornerShape(12.dp))
    ) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }

                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }

                        val scanner = BarcodeScanning.getClient()
                        val analyzerExecutor = Executors.newSingleThreadExecutor()

                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage != null && !alreadyHandled) {
                                        val inputImage = InputImage.fromMediaImage(
                                            mediaImage,
                                            imageProxy.imageInfo.rotationDegrees
                                        )
                                        scanner.process(inputImage)
                                            .addOnSuccessListener { barcodes ->
                                                val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                                if (!raw.isNullOrBlank() && !alreadyHandled) {
                                                    alreadyHandled = true
                                                    onCodeScanned(raw)
                                                }
                                            }
                                            .addOnCompleteListener {
                                                imageProxy.close()
                                            }
                                    } else {
                                        imageProxy.close()
                                    }
                                }
                            }

                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    } catch (_: Exception) {
                        // Kamera açılamazsa kullanıcı manuel kod alanını kullanabilir
                    }
                }, ContextCompat.getMainExecutor(context))

                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
