package com.example.simpleottplayer

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class DvrRecorder(private val context: Context) {

    private val isRecording = AtomicBoolean(false)
    private var recordingThread: Thread? = null
    private var currentOutputFile: File? = null

    val activeFilePath: String?
        get() = currentOutputFile?.absolutePath

    fun isCurrentlyRecording(): Boolean = isRecording.get()

    fun startRecording(
        streamUrl: String,
        channelName: String,
        onStarted: (File) -> Unit = {},
        onError: (String) -> Unit = {},
        onStopped: (File?) -> Unit = {}
    ) {
        if (isRecording.get()) {
            onError("Zaten aktif bir kayıt devam ediyor.")
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = channelName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "stream" }
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val outFile = File(baseDir, "${safeName}_${timestamp}.ts")
        currentOutputFile = outFile

        isRecording.set(true)
        recordingThread = Thread {
            var connection: HttpURLConnection? = null
            try {
                val url = URL(streamUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "SimpleOttPlayer/1.0")
                }
                connection.connect()

                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }

                onStarted(outFile)

                connection.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (isRecording.get()) {
                            val bytesRead = input.read(buffer)
                            if (bytesRead == -1) break
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                }
            } catch (e: Exception) {
                if (isRecording.get()) {
                    onError("Kayıt hatası: ${e.message ?: "Bilinmeyen hata"}")
                }
            } finally {
                connection?.disconnect()
                isRecording.set(false)
                onStopped(currentOutputFile)
            }
        }.apply {
            name = "DvrRecorderThread"
            isDaemon = true
            start()
        }
    }

    fun stopRecording() {
        isRecording.set(false)
        recordingThread?.interrupt()
        recordingThread = null
    }
}
