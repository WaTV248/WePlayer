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
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class IptvRepository(
    private val context: Context,
    private val db: AppDatabase,
    val settingsStore: SettingsStore
) {
    private val cookieStore = ConcurrentHashMap<String, List<Cookie>>()

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookieStore[url.host] = cookies
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                return cookieStore[url.host].orEmpty()
            }
        })
        .build()

    private val blindSearchEngine = BlindSearchEngine(okHttpClient)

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
    ): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        runCatching {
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
            refreshProvider(providerId)
        }
    }

    suspend fun importLocalM3uUri(
        name: String,
        uri: Uri,
        manualXmltvUrl: String = ""
    ): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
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
            val discoveredEpgUrls = parsed.epgUrls.toMutableSet()

            // Recursively load nested type="playlist" URLs
            val visited = mutableSetOf<String>()
            loadNestedPlaylists(
                urls = parsed.nestedPlaylistUrls,
                providerId = providerId,
                depth = 1,
                visited = visited,
                outChannels = allChannels,
                outEpgUrls = discoveredEpgUrls
            )

            val existingFavs = db.channelDao().getFavorites().map { it.streamUrl }.toSet()
            val entities = allChannels.map { ch ->
                ChannelEntity.fromDomain(ch.copy(isFavorite = existingFavs.contains(ch.streamUrl)))
            }
            db.channelDao().deleteByProvider(providerId)
            db.channelDao().insertAll(entities)

            val epgUrl = manualXmltvUrl.ifBlank { discoveredEpgUrls.firstOrNull().orEmpty() }
            db.providerDao().update(
                ProviderEntity(
                    id = providerId,
                    name = name.ifBlank { "Berkas M3U Lokal" },
                    m3uUrl = uri.toString(),
                    xmltvUrl = epgUrl,
                    isEnabled = true,
                    lastUpdatedMs = System.currentTimeMillis(),
                    channelCount = entities.size
                )
            )

            var epgCount = 0
            if (epgUrl.isNotBlank()) {
                epgCount = importXmltvFromUrl(epgUrl).getOrDefault(0)
            }
            entities.size to epgCount
        }
    }

    suspend fun refreshProvider(providerId: Long): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val provider = db.providerDao().getAll().firstOrNull { it.id == providerId }
            ?: error("Penyedia tidak ditemukan")

        val allChannels = mutableListOf<Channel>()
        val discoveredEpgUrls = linkedSetOf<String>()

        if (provider.m3uUrl.startsWith("content://")) {
            val uri = Uri.parse(provider.m3uUrl)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val parsed = M3uParser.parse(stream, providerId)
                allChannels.addAll(parsed.channels)
                discoveredEpgUrls.addAll(parsed.epgUrls)
                loadNestedPlaylists(
                    urls = parsed.nestedPlaylistUrls,
                    providerId = providerId,
                    depth = 1,
                    visited = mutableSetOf(provider.m3uUrl),
                    outChannels = allChannels,
                    outEpgUrls = discoveredEpgUrls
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
                outEpgUrls = discoveredEpgUrls
            )
        }

        val existingFavs = db.channelDao().getFavorites().map { it.streamUrl }.toSet()
        val entities = allChannels.map { ch ->
            ChannelEntity.fromDomain(ch.copy(isFavorite = existingFavs.contains(ch.streamUrl)))
        }
        db.channelDao().deleteByProvider(providerId)
        db.channelDao().insertAll(entities)

        val effectiveEpgUrl = provider.xmltvUrl.ifBlank { discoveredEpgUrls.firstOrNull().orEmpty() }
        db.providerDao().update(
            provider.copy(
                xmltvUrl = effectiveEpgUrl,
                lastUpdatedMs = System.currentTimeMillis(),
                channelCount = entities.size
            )
        )

        var epgCount = 0
        val urlsToImport = (listOf(provider.xmltvUrl) + discoveredEpgUrls)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        urlsToImport.forEach { url ->
            epgCount += importXmltvFromUrl(url).getOrDefault(0)
        }
        entities.size to epgCount
    }

    private fun fetchAndParseM3uUrl(
        url: String,
        providerId: Long,
        depth: Int,
        visited: MutableSet<String>,
        outChannels: MutableList<Channel>,
        outEpgUrls: MutableSet<String>
    ) {
        if (depth > 3 || !visited.add(url)) return
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "WePlayer-IPTV/1.0")
            .get()
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} saat memuat playlist")
            val bodyBytes = resp.body?.bytes() ?: error("Playlist kosong")
            val parsed = M3uParser.parse(
                inputStream = ByteArrayInputStream(bodyBytes),
                providerId = providerId,
                startingIndex = outChannels.size + 1
            )
            outChannels.addAll(parsed.channels)
            outEpgUrls.addAll(parsed.epgUrls)

            loadNestedPlaylists(
                urls = parsed.nestedPlaylistUrls,
                providerId = providerId,
                depth = depth + 1,
                visited = visited,
                outChannels = outChannels,
                outEpgUrls = outEpgUrls
            )
        }
    }

    private fun loadNestedPlaylists(
        urls: List<String>,
        providerId: Long,
        depth: Int,
        visited: MutableSet<String>,
        outChannels: MutableList<Channel>,
        outEpgUrls: MutableSet<String>
    ) {
        if (depth > 3) return
        urls.forEach { nestedUrl ->
            runCatching {
                fetchAndParseM3uUrl(nestedUrl, providerId, depth, visited, outChannels, outEpgUrls)
            }
        }
    }

    suspend fun importXmltvFromUrl(xmltvUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val offset = settingsFlow.first().epgTimeOffsetHours
            val req = Request.Builder()
                .url(xmltvUrl.trim())
                .header("User-Agent", "WePlayer-IPTV/1.0")
                .get()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code} saat memuat EPG XMLTV")
                val stream = resp.body?.byteStream() ?: error("XMLTV kosong")
                val programs = XmltvParser.parse(stream, offset)
                if (programs.isNotEmpty()) {
                    db.epgDao().pruneOld(System.currentTimeMillis() - 12 * 3600_000L)
                    programs.chunked(500).forEach { chunk ->
                        db.epgDao().insertAll(chunk.map { EpgProgramEntity.fromDomain(it) })
                    }
                }
                programs.size
            }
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
