package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.db.AppDatabase
import com.example.data.db.ChannelEntity
import com.example.data.db.EpgProgramEntity
import com.example.data.db.ProviderEntity
import com.example.data.db.RecordingEntity
import com.example.data.db.SettingsStore
import com.example.data.model.AppSettings
import com.example.data.model.BlindSearchCandidate
import com.example.data.model.Channel
import com.example.data.model.EpgProgram
import com.example.data.model.Provider
import com.example.data.model.RecordingItem
import com.example.data.parser.BlindSearchEngine
import com.example.data.parser.BlindSearchMode
import com.example.data.parser.M3uParser
import com.example.data.parser.XmltvParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import com.example.player.HttpNetworkHelper
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

data class PlaylistImportResult(
    val channelCount: Int,
    val epgCount: Int,
    val billedMessage: String = ""
)

class IptvRepository(
    private val context: Context,
    private val db: AppDatabase,
    val settingsStore: SettingsStore
) {
    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val sharedCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            val bucket = cookieStore.getOrPut(url.host) { mutableListOf() }
            synchronized(bucket) {
                bucket.removeAll { existing ->
                    existing.expiresAt < now || cookies.any { it.name == existing.name && it.path == existing.path }
                }
                bucket.addAll(cookies.filter { it.expiresAt >= now })
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val matched = mutableListOf<Cookie>()
            cookieStore.values.forEach { bucket ->
                synchronized(bucket) {
                    bucket.removeAll { it.expiresAt < now }
                    bucket.forEach { cookie ->
                        if (cookie.matches(url)) matched.add(cookie)
                    }
                }
            }
            return matched
        }
    }

    private val strictHttpClient: OkHttpClient = HttpNetworkHelper.buildConfiguredClient(sharedCookieJar, allowInvalidSsl = false)
    private val unsafeSslHttpClient: OkHttpClient = HttpNetworkHelper.buildConfiguredClient(sharedCookieJar, allowInvalidSsl = true)

    @Volatile
    private var allowInvalidSsl: Boolean = false

    fun setAllowInvalidSsl(enabled: Boolean) {
        allowInvalidSsl = enabled
    }

    fun getHttpClient(): OkHttpClient = if (allowInvalidSsl) unsafeSslHttpClient else strictHttpClient

    val okHttpClient: OkHttpClient
        get() = getHttpClient()

    private val blindSearchEngine = BlindSearchEngine(strictHttpClient)

    val providersFlow: Flow<List<Provider>> =
        db.providerDao().observeAll().map { list -> list.map { it.toDomain() } }

    val channelsFlow: Flow<List<Channel>> =
        db.channelDao().observeEnabledChannels().map { list -> list.map { it.toDomain() } }

    val epgProgramsFlow: Flow<List<EpgProgram>> =
        db.epgDao().observeActivePrograms(System.currentTimeMillis() - 6 * 3600_000L)
            .map { list -> list.map { it.toDomain() } }

    val recordingsFlow: Flow<List<RecordingItem>> =
        db.recordingDao().observeAll().map { list -> list.map { it.toDomain() } }

    val settingsFlow: Flow<AppSettings> = settingsStore.settingsFlow

    suspend fun addAndImportM3uProvider(
        name: String,
        m3uUrl: String,
        manualXmltvUrl: String = ""
    ): Result<PlaylistImportResult> = withContext(Dispatchers.IO) {
        val cleanName = name.ifBlank {
            m3uUrl.substringAfterLast("/").substringBefore("?").ifBlank { "Playlist IPTV" }
        }
        val providerId = db.providerDao().insert(
            ProviderEntity(
                name = cleanName,
                m3uUrl = m3uUrl.trim(),
                xmltvUrl = manualXmltvUrl.trim(),
                isEnabled = true,
                lastUpdatedMs = System.currentTimeMillis(),
                channelCount = 0
            )
        )
        runCatching {
            refreshProvider(providerId)
        }.onFailure {
            db.channelDao().deleteByProvider(providerId)
            db.providerDao().deleteById(providerId)
        }
    }

    suspend fun importLocalM3uUri(
        name: String,
        uri: Uri,
        manualXmltvUrl: String = ""
    ): Result<PlaylistImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Tidak dapat membaca berkas M3U")
            val providerId = db.providerDao().insert(
                ProviderEntity(
                    name = name.ifBlank { "Berkas M3U Lokal" },
                    m3uUrl = uri.toString(),
                    xmltvUrl = manualXmltvUrl.trim(),
                    isEnabled = true,
                    lastUpdatedMs = System.currentTimeMillis(),
                    channelCount = 0
                )
            )

            val parsed = M3uParser.parse(ByteArrayInputStream(bytes), providerId)
            val allChannels = parsed.channels.toMutableList()
            val discoveredEpgUrls = linkedSetOf<String>().apply { addAll(parsed.epgUrls) }
            val discoveredBilledMessages = linkedSetOf<String>().apply { addAll(parsed.billedMessages) }

            // Recursively load nested type="playlist" URLs
            val visited = mutableSetOf<String>()
            loadNestedPlaylists(
                refs = parsed.nestedPlaylists,
                providerId = providerId,
                depth = 1,
                visited = visited,
                outChannels = allChannels,
                outEpgUrls = discoveredEpgUrls,
                outBilledMessages = discoveredBilledMessages
            )

            val existingFavs = db.channelDao().getFavorites().map { it.streamUrl }.toSet()
            val entities = allChannels.map { ch ->
                ChannelEntity.fromDomain(ch.copy(isFavorite = existingFavs.contains(ch.streamUrl)))
            }
            db.channelDao().deleteByProvider(providerId)
            db.channelDao().insertAll(entities)

            val epgUrlList = (
                manualXmltvUrl.split(",", ";").map { it.trim() } + discoveredEpgUrls
                ).filter { it.isNotBlank() }.distinct()
            val storedEpgUrl = epgUrlList.joinToString(",")
            db.providerDao().update(
                ProviderEntity(
                    id = providerId,
                    name = name.ifBlank { "Berkas M3U Lokal" },
                    m3uUrl = uri.toString(),
                    xmltvUrl = storedEpgUrl,
                    isEnabled = true,
                    lastUpdatedMs = System.currentTimeMillis(),
                    channelCount = entities.size
                )
            )

            var epgCount = 0
            epgUrlList.forEach { url ->
                epgCount += importXmltvFromUrl(url).getOrDefault(0)
            }
            PlaylistImportResult(
                channelCount = entities.size,
                epgCount = epgCount,
                billedMessage = discoveredBilledMessages.joinToString("   •   ")
            )
        }
    }

    suspend fun refreshProvider(providerId: Long): PlaylistImportResult = withContext(Dispatchers.IO) {
        val provider = db.providerDao().getAll().firstOrNull { it.id == providerId }
            ?: error("Penyedia tidak ditemukan")

        val allChannels = mutableListOf<Channel>()
        val discoveredEpgUrls = linkedSetOf<String>()
        val discoveredBilledMessages = linkedSetOf<String>()

        if (provider.m3uUrl.startsWith("content://")) {
            val uri = Uri.parse(provider.m3uUrl)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val parsed = M3uParser.parse(stream, providerId)
                allChannels.addAll(parsed.channels)
                discoveredEpgUrls.addAll(parsed.epgUrls)
                discoveredBilledMessages.addAll(parsed.billedMessages)
                loadNestedPlaylists(
                    refs = parsed.nestedPlaylists,
                    providerId = providerId,
                    depth = 1,
                    visited = mutableSetOf(provider.m3uUrl),
                    outChannels = allChannels,
                    outEpgUrls = discoveredEpgUrls,
                    outBilledMessages = discoveredBilledMessages
                )
            }
        } else {
            val visited = mutableSetOf<String>()
            fetchAndParseM3uUrl(
                url = provider.m3uUrl,
                providerId = providerId,
                depth = 0,
                visited = visited,
                outChannels = allChannels,
                outEpgUrls = discoveredEpgUrls,
                outBilledMessages = discoveredBilledMessages
            )
        }

        val existingFavs = db.channelDao().getFavorites().map { it.streamUrl }.toSet()
        val entities = allChannels.map { ch ->
            ChannelEntity.fromDomain(ch.copy(isFavorite = existingFavs.contains(ch.streamUrl)))
        }
        db.channelDao().deleteByProvider(providerId)
        db.channelDao().insertAll(entities)

        val urlsToImport = (
            provider.xmltvUrl.split(",", ";").map { it.trim() } + discoveredEpgUrls
            ).filter { it.isNotBlank() }.distinct()
        val effectiveEpgUrl = urlsToImport.joinToString(",")
        db.providerDao().update(
            provider.copy(
                xmltvUrl = effectiveEpgUrl,
                lastUpdatedMs = System.currentTimeMillis(),
                channelCount = entities.size
            )
        )

        var epgCount = 0
        urlsToImport.forEach { url ->
            epgCount += importXmltvFromUrl(url).getOrDefault(0)
        }
        PlaylistImportResult(
            channelCount = entities.size,
            epgCount = epgCount,
            billedMessage = discoveredBilledMessages.joinToString("   •   ")
        )
    }

    private fun executeGetWithFallback(
        url: String,
        preferredUa: String = "",
        preferredReferer: String = "",
        preferredOrigin: String = ""
    ): okhttp3.Response {
        val uaCandidates = listOfNotNull(
            preferredUa.takeIf { it.isNotBlank() },
            com.example.player.StreamResolver.DEFAULT_BROWSER_UA,
            "VLC/3.0.20 LibVLC/3.0.20",
            "Lavf/60.16.100"
        ).distinct()
        val clients = listOf(
            okHttpClient,
            com.example.player.HttpNetworkHelper.buildHttp11Client(okHttpClient)
        )
        var lastResponse: okhttp3.Response? = null
        for (cIdx in clients.indices) {
            val client = clients[cIdx]
            for (idx in uaCandidates.indices) {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", uaCandidates[idx])
                    .header("Accept", "*/*")
                    .get()
                if (preferredReferer.isNotBlank()) {
                    reqBuilder.header("Referer", preferredReferer)
                }
                if (preferredOrigin.isNotBlank()) {
                    reqBuilder.header("Origin", preferredOrigin)
                }
                val resp = client.newCall(reqBuilder.build()).execute()
                val isLastTry = cIdx == clients.lastIndex && idx == uaCandidates.lastIndex
                if (resp.isSuccessful || resp.code !in setOf(400, 401, 403, 406) || isLastTry) {
                    return resp
                }
                lastResponse = resp
                resp.close()
            }
        }
        return lastResponse ?: error("Gagal menghubungi $url")
    }

    private fun fetchAndParseM3uUrl(
        url: String,
        providerId: Long,
        depth: Int,
        visited: MutableSet<String>,
        outChannels: MutableList<Channel>,
        outEpgUrls: MutableSet<String>,
        outBilledMessages: MutableSet<String>,
        defaultGroupTitle: String = "",
        userAgent: String = "",
        referer: String = "",
        origin: String = ""
    ) {
        if (depth > 4 || !visited.add(url)) return
        executeGetWithFallback(url, userAgent, referer, origin).use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} saat memuat playlist")
            val finalUrl = resp.request.url.toString()
            val bodyBytes = resp.body?.bytes() ?: error("Playlist kosong")
            val parsed = M3uParser.parse(
                inputStream = ByteArrayInputStream(bodyBytes),
                providerId = providerId,
                startingIndex = outChannels.size + 1,
                baseUrl = finalUrl,
                defaultGroupTitle = defaultGroupTitle
            )
            outChannels.addAll(parsed.channels)
            outEpgUrls.addAll(parsed.epgUrls)
            outBilledMessages.addAll(parsed.billedMessages)

            loadNestedPlaylists(
                refs = parsed.nestedPlaylists,
                providerId = providerId,
                depth = depth + 1,
                visited = visited,
                outChannels = outChannels,
                outEpgUrls = outEpgUrls,
                outBilledMessages = outBilledMessages
            )
        }
    }

    private fun loadNestedPlaylists(
        refs: List<com.example.data.parser.NestedPlaylistRef>,
        providerId: Long,
        depth: Int,
        visited: MutableSet<String>,
        outChannels: MutableList<Channel>,
        outEpgUrls: MutableSet<String>,
        outBilledMessages: MutableSet<String>
    ) {
        if (depth > 4) return
        refs.forEach { ref ->
            runCatching {
                fetchAndParseM3uUrl(
                    url = ref.url,
                    providerId = providerId,
                    depth = depth,
                    visited = visited,
                    outChannels = outChannels,
                    outEpgUrls = outEpgUrls,
                    outBilledMessages = outBilledMessages,
                    defaultGroupTitle = ref.groupTitle,
                    userAgent = ref.userAgent,
                    referer = ref.referer,
                    origin = ref.origin
                )
            }
        }
    }

    suspend fun importXmltvFromUrl(xmltvUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val offset = settingsFlow.first().epgTimeOffsetHours
            val urls = xmltvUrl.split(",", ";").map { it.trim() }.filter { it.isNotBlank() }.distinct()
            var totalImported = 0
            urls.forEach { targetUrl ->
                executeGetWithFallback(targetUrl).use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} saat memuat EPG XMLTV")
                    val stream = resp.body?.byteStream() ?: error("XMLTV kosong")
                    val programs = XmltvParser.parse(stream, offset)
                    if (programs.isNotEmpty()) {
                        db.epgDao().pruneOld(System.currentTimeMillis() - 12 * 3600_000L)
                        programs.chunked(500).forEach { chunk ->
                            db.epgDao().insertAll(chunk.map { EpgProgramEntity.fromDomain(it) })
                        }
                        totalImported += programs.size
                    }
                }
            }
            totalImported
        }
    }

    suspend fun importXmltvFromUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val offset = settingsFlow.first().epgTimeOffsetHours
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Tidak dapat membuka berkas XMLTV")
            val programs = stream.use { XmltvParser.parse(it, offset) }
            if (programs.isNotEmpty()) {
                programs.chunked(500).forEach { chunk ->
                    db.epgDao().insertAll(chunk.map { EpgProgramEntity.fromDomain(it) })
                }
            }
            programs.size
        }
    }

    suspend fun toggleProviderEnabled(provider: Provider) = withContext(Dispatchers.IO) {
        db.providerDao().update(
            ProviderEntity(
                id = provider.id,
                name = provider.name,
                m3uUrl = provider.m3uUrl,
                xmltvUrl = provider.xmltvUrl,
                isEnabled = !provider.isEnabled,
                lastUpdatedMs = provider.lastUpdatedMs,
                channelCount = provider.channelCount
            )
        )
    }

    suspend fun deleteProvider(providerId: Long) = withContext(Dispatchers.IO) {
        db.channelDao().deleteByProvider(providerId)
        db.providerDao().deleteById(providerId)
    }

    suspend fun toggleFavorite(channel: Channel) = withContext(Dispatchers.IO) {
        db.channelDao().setFavorite(channel.id, !channel.isFavorite)
    }

    suspend fun saveChannelPreferredDecoder(channelId: String, decoderId: String?) = withContext(Dispatchers.IO) {
        db.channelDao().setPreferredDecoder(channelId, decoderId)
    }

    suspend fun addDirectChannel(name: String, url: String, isRadio: Boolean, group: String) = withContext(Dispatchers.IO) {
        val existingProviders = db.providerDao().getAll()
        val providerId = existingProviders.firstOrNull { it.m3uUrl == "manual://blind-search" }?.id
            ?: db.providerDao().insert(
                ProviderEntity(
                    name = "Hasil Pencarian & Manual",
                    m3uUrl = "manual://blind-search",
                    xmltvUrl = "",
                    isEnabled = true,
                    lastUpdatedMs = System.currentTimeMillis(),
                    channelCount = 0
                )
            )
        val currentCount = db.channelDao().observeEnabledChannels().first().size
        val ch = Channel(
            id = "manual_${url.hashCode()}",
            providerId = providerId,
            channelNumber = currentCount + 1,
            channelNumberRaw = (currentCount + 1).toString(),
            name = name.ifBlank { url.substringAfter("://").substringBefore("/") },
            streamUrl = url,
            logoUrl = "",
            onlineFallbackLogoUrl = M3uParser.buildOnlineLogoUrl(name, ""),
            groupTitle = group.ifBlank { "Blind Search" },
            tvgId = "",
            tvgName = name,
            isRadio = isRadio
        )
        db.channelDao().insertAll(listOf(ChannelEntity.fromDomain(ch)))
    }

    suspend fun blindSearch(
        mode: BlindSearchMode,
        hostOrInput: String,
        ports: String,
        scanSubnet: Boolean,
        sweepTemplate: String,
        sweepStartId: Int,
        sweepEndId: Int,
        udpMulticastPrefix: String,
        udpPort: Int,
        onProgress: (Int, Int, String) -> Unit
    ): List<BlindSearchCandidate> = blindSearchEngine.scanHostOrRange(
        mode = mode,
        hostOrBaseInput = hostOrInput,
        portsInput = ports,
        scanSubnet = scanSubnet,
        sweepTemplate = sweepTemplate,
        sweepStartId = sweepStartId,
        sweepEndId = sweepEndId,
        udpMulticastPrefix = udpMulticastPrefix,
        udpPort = udpPort,
        onProgress = onProgress
    )

    suspend fun clearEpg() = withContext(Dispatchers.IO) {
        db.epgDao().clearAll()
    }

    suspend fun saveRecording(recording: RecordingEntity): Long = withContext(Dispatchers.IO) {
        db.recordingDao().insert(recording)
    }

    suspend fun scanStorageRecordings(settings: AppSettings): Int = withContext(Dispatchers.IO) {
        val existing = db.recordingDao().observeAll().first().map { it.filePathOrUri }.toSet()
        val mediaExts = setOf("ts", "mp4", "mkv", "aac", "mp3", "ogg", "opus", "m4a")
        var imported = 0

        // 1. Default internal filesDir/recordings
        val defaultDir = java.io.File(context.filesDir, "recordings")
        if (defaultDir.exists()) {
            defaultDir.listFiles().orEmpty()
                .filter { it.isFile && it.length() > 0 && mediaExts.contains(it.extension.lowercase()) }
                .forEach { file ->
                    if (!existing.contains(file.absolutePath)) {
                        val isRadio = file.extension.lowercase() in setOf("aac", "mp3", "ogg", "opus", "m4a")
                        db.recordingDao().insert(
                            RecordingEntity(
                                channelName = file.nameWithoutExtension.removePrefix("WePlayer_").substringBefore("_"),
                                programTitle = file.name,
                                isRadio = isRadio,
                                filePathOrUri = file.absolutePath,
                                isExternalSaf = false,
                                startedAtMs = file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
                                durationMs = 1000L,
                                fileSizeBytes = file.length(),
                                mimeType = if (isRadio) "audio/*" else "video/mp2t"
                            )
                        )
                        imported++
                    }
                }
        }

        // 2. User-chosen SAF folders (Internal & External SD Card)
        listOf(settings.internalSafTreeUri, settings.externalSafTreeUri)
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { treeStr ->
                runCatching {
                    val treeDoc = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, Uri.parse(treeStr))
                    treeDoc?.listFiles().orEmpty().forEach { doc ->
                        val name = doc.name.orEmpty()
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val uriStr = doc.uri.toString()
                        if (doc.isFile && doc.length() > 0 && mediaExts.contains(ext) && !existing.contains(uriStr)) {
                            val isRadio = ext in setOf("aac", "mp3", "ogg", "opus", "m4a")
                            db.recordingDao().insert(
                                RecordingEntity(
                                    channelName = name.substringBeforeLast('.').removePrefix("WePlayer_").substringBefore("_"),
                                    programTitle = name,
                                    isRadio = isRadio,
                                    filePathOrUri = uriStr,
                                    isExternalSaf = true,
                                    startedAtMs = doc.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
                                    durationMs = 1000L,
                                    fileSizeBytes = doc.length(),
                                    mimeType = doc.type ?: if (isRadio) "audio/*" else "video/mp2t"
                                )
                            )
                            imported++
                        }
                    }
                }
            }
        imported
    }

    suspend fun deleteRecording(item: RecordingItem) = withContext(Dispatchers.IO) {
        runCatching {
            if (item.isExternalSaf) {
                val uri = Uri.parse(item.filePathOrUri)
                androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.delete()
            } else {
                java.io.File(item.filePathOrUri).delete()
            }
        }
        db.recordingDao().deleteById(item.id)
    }
}
