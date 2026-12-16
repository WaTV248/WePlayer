package com.example.player

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.RecordingEntity
import com.example.data.model.AppSettings
import com.example.data.model.Channel
import com.example.data.model.RecordingStorageMode
import com.example.data.repository.IptvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ActiveRecordingState(
    val isRecording: Boolean = false,
    val channelName: String = "",
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val bytesWritten: Long = 0L,
    val storageLabel: String = ""
)

class StreamRecorder(
    private val context: Context,
    private val clientProvider: () -> OkHttpClient,
    private val repository: IptvRepository,
    private val scope: CoroutineScope
) {
    private val client: OkHttpClient
        get() = clientProvider()
    private val _state = MutableStateFlow(ActiveRecordingState())
    val state: StateFlow<ActiveRecordingState> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var tickerJob: Job? = null

    fun startRecording(
        channel: Channel,
        programTitle: String,
        settings: AppSettings,
        onError: (String) -> Unit
    ) {
        if (_state.value.isRecording) return

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = channel.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
        val ext = if (channel.isRadio) "aac" else "ts"
        val mime = if (channel.isRadio) "audio/aac" else "video/mp2t"
        val fileName = "WePlayer_${safeName}_$stamp.$ext"

        val targetSafUriStr = when (settings.recordingStorageMode) {
            RecordingStorageMode.EXTERNAL_SAF -> settings.externalSafTreeUri
            RecordingStorageMode.INTERNAL -> settings.internalSafTreeUri
        }
        val useSaf = targetSafUriStr.isNotBlank()

        val startedAt = System.currentTimeMillis()
        _state.value = ActiveRecordingState(
            isRecording = true,
            channelName = channel.name,
            startedAtMs = startedAt,
            elapsedMs = 0L,
            bytesWritten = 0L,
            storageLabel = if (settings.recordingStorageMode == RecordingStorageMode.EXTERNAL_SAF) "Eksternal" else "Internal"
        )

        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && _state.value.isRecording) {
                _state.value = _state.value.copy(
                    elapsedMs = System.currentTimeMillis() - startedAt
                )
                delay(500L)
            }
        }

        recordJob = scope.launch(Dispatchers.IO) {
            var totalBytes = 0L
            var outputPathOrUri = ""
            var actualSaf = false
            var outputStream: OutputStream? = null

            try {
                if (useSaf) {
                    val treeUri = Uri.parse(targetSafUriStr)
                    val dir = DocumentFile.fromTreeUri(context, treeUri)
                    val doc = dir?.createFile(mime, fileName)
                    if (doc != null) {
                        outputStream = context.contentResolver.openOutputStream(doc.uri)
                        outputPathOrUri = doc.uri.toString()
                        actualSaf = true
                    }
                }

                if (outputStream == null) {
                    val recDir = File(context.filesDir, "recordings").apply { mkdirs() }
                    val file = File(recDir, fileName)
                    outputStream = FileOutputStream(file)
                    outputPathOrUri = file.absolutePath
                    actualSaf = false
                }

                val resolved = StreamResolver.resolve(channel, client)
                val headers = resolved.headers
                val targetUrl = resolved.resolvedUrl

                if (targetUrl.contains(".m3u8", true) ||
                    resolved.mimeType == androidx.media3.common.MimeTypes.APPLICATION_M3U8
                ) {
                    totalBytes = recordHlsLoop(targetUrl, headers, outputStream)
                } else {
                    totalBytes = recordDirectStream(targetUrl, headers, outputStream)
                }
            } catch (e: Exception) {
                if (totalBytes == 0L) {
                    scope.launch(Dispatchers.Main) {
                        onError(e.message ?: "Gagal merekam siaran")
                    }
                }
            } finally {
                runCatching { outputStream?.flush() }
                runCatching { outputStream?.close() }

                val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(1000L)
                if (totalBytes > 0 && outputPathOrUri.isNotBlank()) {
                    repository.saveRecording(
                        RecordingEntity(
                            channelName = channel.name,
                            programTitle = programTitle.ifBlank { "Rekaman Siaran" },
                            isRadio = channel.isRadio,
                            filePathOrUri = outputPathOrUri,
                            isExternalSaf = actualSaf,
                            startedAtMs = startedAt,
                            durationMs = duration,
                            fileSizeBytes = totalBytes,
                            mimeType = mime
                        )
                    )
                }
                _state.value = ActiveRecordingState()
                tickerJob?.cancel()
            }
        }
    }

    fun stopRecording() {
        recordJob?.cancel()
        tickerJob?.cancel()
        _state.value = _state.value.copy(isRecording = false)
    }

    private suspend fun recordDirectStream(
        url: String,
        headers: Map<String, String>,
        out: OutputStream
    ): Long {
        var total = 0L
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.get().build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val stream = resp.body?.byteStream() ?: error("Stream kosong")
            val buffer = ByteArray(16 * 1024)
            while (recordJob?.isActive == true) {
                val read = stream.read(buffer)
                if (read == -1) break
                out.write(buffer, 0, read)
                total += read
                _state.value = _state.value.copy(bytesWritten = total)
            }
        }
        return total
    }

    private suspend fun recordHlsLoop(
        m3u8Url: String,
        headers: Map<String, String>,
        out: OutputStream
    ): Long {
        var total = 0L
        var activePlaylistUrl = resolveVariantPlaylist(m3u8Url, headers)
        val seenSegments = LinkedHashSet<String>()

        while (recordJob?.isActive == true) {
            val playlistText = fetchText(activePlaylistUrl, headers) ?: break
            val lines = playlistText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val segments = lines.filter { !it.startsWith("#") }.map { resolveRelativeUrl(activePlaylistUrl, it) }

            var newDownloaded = false
            for (segUrl in segments) {
                if (recordJob?.isActive != true) break
                if (seenSegments.add(segUrl)) {
                    newDownloaded = true
                    val reqBuilder = Request.Builder().url(segUrl)
                    headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                    runCatching {
                        client.newCall(reqBuilder.get().build()).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val bytes = resp.body?.bytes()
                                if (bytes != null) {
                                    out.write(bytes)
                                    total += bytes.size
                                    _state.value = _state.value.copy(bytesWritten = total)
                                }
                            }
                        }
                    }
                    if (seenSegments.size > 200) {
                        val iter = seenSegments.iterator()
                        if (iter.hasNext()) {
                            iter.next()
                            iter.remove()
                        }
                    }
                }
            }
            if (lines.any { it.startsWith("#EXT-X-ENDLIST") }) break
            delay(if (newDownloaded) 1500L else 2500L)
        }
        return total
    }

    private fun resolveVariantPlaylist(masterUrl: String, headers: Map<String, String>): String {
        val text = fetchText(masterUrl, headers) ?: return masterUrl
        if (!text.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return masterUrl
        val lines = text.lines().map { it.trim() }
        var bestUrl = masterUrl
        var bestBw = -1
        for (i in lines.indices) {
            if (lines[i].startsWith("#EXT-X-STREAM-INF", true)) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val nextLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (nextLine != null && bw >= bestBw) {
                    bestBw = bw
                    bestUrl = resolveRelativeUrl(masterUrl, nextLine)
                }
            }
        }
        return bestUrl
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        return runCatching {
            val reqBuilder = Request.Builder().url(url)
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            client.newCall(reqBuilder.get().build()).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun resolveRelativeUrl(baseUrl: String, target: String): String {
        return runCatching {
            java.net.URI(baseUrl).resolve(target).toString()
        }.getOrDefault(target)
    }
}
