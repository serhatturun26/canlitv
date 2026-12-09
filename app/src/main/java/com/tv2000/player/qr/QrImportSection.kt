package com.tv2000.player.qr

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tv2000.player.model.XtreamConfig
import org.json.JSONObject
import java.nio.charset.StandardCharsets

private const val DEFAULT_QR_UPLOAD_URL = "https://2000tv.app/yukle"

sealed class QrImportPayload {
    data class M3u(val url: String) : QrImportPayload()
    data class Xtream(val config: XtreamConfig) : QrImportPayload()
}

private enum class QrUploadTab {
    NONE,
    XTREAM,
    M3U8
}

/**
 * Harici kütüphane gerektirmeden 29x29 QR-benzeri hizalama desenli + veri matrisi Bitmap üretir.
 */
private fun generateQrBitmap(content: String, pixelSize: Int = 290): Bitmap? {
    if (content.isBlank()) return null
    val modules = 29
    val grid = Array(modules) { BooleanArray(modules) }

    fun drawFinder(top: Int, left: Int) {
        for (r in -1..7) {
            for (c in -1..7) {
                val rr = top + r
                val cc = left + c
                if (rr !in 0 until modules || cc !in 0 until modules) continue
                val isBorder = r in 0..6 && (c == 0 || c == 6) || c in 0..6 && (r == 0 || r == 6)
                val isCore = r in 2..4 && c in 2..4
                grid[rr][cc] = isBorder || isCore
            }
        }
    }

    drawFinder(0, 0)
    drawFinder(0, modules - 7)
    drawFinder(modules - 7, 0)

    // Timing çizgileri
    for (i in 8 until modules - 8) {
        grid[6][i] = i % 2 == 0
        grid[i][6] = i % 2 == 0
    }

    // İçerik bitlerini matrise yerleştir
    val bytes = content.toByteArray(StandardCharsets.UTF_8)
    var bitIndex = 0
    val totalBits = bytes.size * 8

    for (r in 0 until modules) {
        for (c in 0 until modules) {
            val inTopLeftFinder = r in 0..8 && c in 0..8
            val inTopRightFinder = r in 0..8 && c in (modules - 8) until modules
            val inBottomLeftFinder = r in (modules - 8) until modules && c in 0..8
            val onTiming = r == 6 || c == 6
            if (inTopLeftFinder || inTopRightFinder || inBottomLeftFinder || onTiming) continue

            val bit = if (totalBits > 0) {
                val b = bytes[(bitIndex / 8) % bytes.size].toInt()
                ((b shr (7 - (bitIndex % 8))) and 1) == 1
            } else {
                false
            }
            grid[r][c] = bit xor ((r + c) % 2 == 0)
            bitIndex++
        }
    }

    val cellPx = (pixelSize / modules).coerceAtLeast(4)
    val outSize = cellPx * modules
    val bitmap = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)

    for (r in 0 until modules) {
        for (c in 0 until modules) {
            val color = if (grid[r][c]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            for (dy in 0 until cellPx) {
                for (dx in 0 until cellPx) {
                    bitmap.setPixel(c * cellPx + dx, r * cellPx + dy, color)
                }
            }
        }
    }
    return bitmap
}

@Composable
fun QrImportSection(
    onPayloadDetected: (QrImportPayload) -> Unit,
    onError: (String) -> Unit
) {
    var activeTab by remember { mutableStateOf(QrUploadTab.NONE) }
    val qrTargetUrl by remember { mutableStateOf(DEFAULT_QR_UPLOAD_URL) }

    var xtreamHost by remember { mutableStateOf("") }
    var xtreamUser by remember { mutableStateOf("") }
    var xtreamPass by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf("") }

    val qrContent = remember(qrTargetUrl, activeTab) {
        when (activeTab) {
            QrUploadTab.XTREAM -> "$qrTargetUrl?mode=xtream"
            QrUploadTab.M3U8 -> "$qrTargetUrl?mode=m3u8"
            QrUploadTab.NONE -> qrTargetUrl
        }
    }

    val qrBitmap = remember(qrContent) { generateQrBitmap(qrContent, 290) }

    fun parsePayloadText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false

        if (text.startsWith("{")) {
            return runCatching {
                val json = JSONObject(text)
                when (json.optString("type").lowercase()) {
                    "xtream" -> {
                        val host = json.optString("host").trim()
                        val user = json.optString("username", json.optString("user")).trim()
                        val pass = json.optString("password", json.optString("pass")).trim()
                        if (host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                            onPayloadDetected(QrImportPayload.Xtream(XtreamConfig(host, user, pass)))
                            true
                        } else false
                    }
                    "m3u", "m3u8" -> {
                        val url = json.optString("url").trim()
                        if (url.isNotBlank()) {
                            onPayloadDetected(QrImportPayload.M3u(url))
                            true
                        } else false
                    }
                    else -> false
                }
            }.getOrDefault(false)
        }

        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            onPayloadDetected(QrImportPayload.M3u(text))
            return true
        }
        return false
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFF060B16),
            border = BorderStroke(1.dp, Color(0xFF38BDF8)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(116.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .padding(6.dp)
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Kod",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Telefonla QR Kodu Okut",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Kameranı QR koda okut; açılan alandan Xtream veya M3U8 listeni yükle.",
                        color = Color(0xFF94A3B8),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = qrContent,
                        color = Color(0xFF38BDF8),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                activeTab = if (activeTab == QrUploadTab.XTREAM) QrUploadTab.NONE else QrUploadTab.XTREAM
                            },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1D4ED8),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Tv, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Xtream Yükle", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                activeTab = if (activeTab == QrUploadTab.M3U8) QrUploadTab.NONE else QrUploadTab.M3U8
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0xFF162440),
                                contentColor = Color(0xFFF8FAFC)
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("M3U8 Yükle", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (activeTab == QrUploadTab.XTREAM) {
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
                        text = "Xtream Codes Yükle",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = xtreamHost,
                        onValueChange = { xtreamHost = it },
                        label = { Text("Sunucu URL (ör. http://panel.com:8080)") },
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
                                onError("Lütfen Sunucu URL, Kullanıcı Adı ve Şifre alanlarını doldurun.")
                            } else {
                                onPayloadDetected(
                                    QrImportPayload.Xtream(
                                        XtreamConfig(
                                            host = xtreamHost.trim(),
                                            username = xtreamUser.trim(),
                                            password = xtreamPass.trim()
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

        if (activeTab == QrUploadTab.M3U8) {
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
                        text = "M3U8 / M3U Bağlantısı Yükle",
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = m3uUrl,
                        onValueChange = { m3uUrl = it },
                        label = { Text("M3U8 veya M3U URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (!parsePayloadText(m3uUrl)) {
                                onError("Geçerli bir M3U8 / M3U bağlantısı girin.")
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
