package com.tv2000.player.qr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tv2000.player.model.XtreamConfig

sealed class QrImportPayload {
    data class M3u(val url: String) : QrImportPayload()
    data class Xtream(val config: XtreamConfig) : QrImportPayload()
}

private enum class ManualFormType {
    NONE,
    XTREAM,
    M3U8
}

@Composable
fun QrImportSection(
    onPayloadDetected: (QrImportPayload) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current

    val server = remember {
        LocalQrUploadServer(
            context = context,
            port = 8080,
            onPayloadReceived = onPayloadReceived@{ payload ->
                onPayloadDetected(payload)
            }
        )
    }

    DisposableEffect(server) {
        server.start()
        onDispose { server.stop() }
    }

    val uploadUrl = remember { server.getUploadUrl() }
    val macAddress = remember { server.getMacAddress() }
    val deviceId = remember { server.getDeviceId() }
    val qrBitmap = remember(uploadUrl) { QrCodeGenerator.createBitmap(uploadUrl, 360) }

    var manualForm by remember { mutableStateOf(ManualFormType.NONE) }
    var xtreamHost by remember { mutableStateOf("") }
    var xtreamUser by remember { mutableStateOf("") }
    var xtreamPass by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf("") }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Elle Oynatma Listesi Ekle butonu
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFF7C3A00).copy(alpha = 0.72f),
            border = BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    manualForm = if (manualForm == ManualFormType.NONE) ManualFormType.XTREAM else ManualFormType.NONE
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Elle Oynatma Listesi Ekle",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }

        // Yerel Ağ Üzerinden QR Kod İle Ekle bloğu
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFF060B16),
            border = BorderStroke(1.dp, Color(0xFF1E3A5F)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = "Yerel Ağ Üzerinden QR Kod İle Ekle",
                    color = Color(0xFFF8FAFC),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(144.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(8.dp))
                        .padding(6.dp)
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Yerel Ağ QR Kodu",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(72.dp)
                        )
                    }
                }

                Text(
                    text = uploadUrl,
                    color = Color(0xFFF8FAFC),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Bu Giriş Ekranı Cihazınız İle Aynı Ağda Çalışır.",
                    color = Color(0xFF94A3B8),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )

                // Alt MAC & DeviceID bilgi bandı
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0E172A),
                    border = BorderStroke(1.dp, Color(0xFF1E3A5F)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 10.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "MAC (wifi/eth0)",
                                color = Color(0xFF94A3B8),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = macAddress,
                                color = Color(0xFFF8FAFC),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "DeviceID (Sunucu)",
                                color = Color(0xFF94A3B8),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = deviceId,
                                color = Color(0xFFF8FAFC),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        // Elle Ekle seçildiğinde açılan Xtream / M3U8 formu
        if (manualForm != ManualFormType.NONE) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0E172A),
                border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { manualForm = ManualFormType.XTREAM },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (manualForm == ManualFormType.XTREAM) Color(0xFF1D4ED8) else Color(0xFF162440)
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Xtream", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { manualForm = ManualFormType.M3U8 },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (manualForm == ManualFormType.M3U8) Color(0xFF1D4ED8) else Color(0xFF162440)
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("M3U8", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (manualForm == ManualFormType.XTREAM) {
                        OutlinedTextField(
                            value = xtreamHost,
                            onValueChange = { xtreamHost = it },
                            label = { Text("Sunucu URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = xtreamUser,
                                onValueChange = { xtreamUser = it },
                                label = { Text("Kullanıcı Adı") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = xtreamPass,
                                onValueChange = { xtreamPass = it },
                                label = { Text("Şifre") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                if (xtreamHost.isBlank() || xtreamUser.isBlank() || xtreamPass.isBlank()) {
                                    onError("Sunucu URL, Kullanıcı Adı ve Şifre gerekli.")
                                } else {
                                    onPayloadDetected(
                                        QrImportPayload.Xtream(
                                            XtreamConfig(xtreamHost.trim(), xtreamUser.trim(), xtreamPass.trim())
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Xtream Yükle", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedTextField(
                            value = m3uUrl,
                            onValueChange = { m3uUrl = it },
                            label = { Text("M3U8 / M3U Bağlantısı") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (m3uUrl.isBlank()) {
                                    onError("Geçerli bir M3U8 / M3U bağlantısı girin.")
                                } else {
                                    onPayloadDetected(QrImportPayload.M3u(m3uUrl.trim()))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("M3U8 Yükle", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
