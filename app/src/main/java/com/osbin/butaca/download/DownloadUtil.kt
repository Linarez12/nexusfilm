package com.osbin.butaca.download

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.osbin.butaca.data.Playable
import com.osbin.butaca.util.IframeStreamExtractor
import com.osbin.butaca.util.OkHttpDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume

@OptIn(UnstableApi::class)
object DownloadUtil {
    private const val DOWNLOAD_CONTENT_DIRECTORY = "downloads"
    private const val PREFS_HEADERS = "butaca_download_headers"

    private var databaseProvider: DatabaseProvider? = null
    private var downloadCache: Cache? = null
    private var downloadManager: DownloadManager? = null
    private val headerMemoryCache = ConcurrentHashMap<String, Map<String, String>>()

    @Synchronized
    fun getDatabaseProvider(context: Context): DatabaseProvider {
        if (databaseProvider == null) {
            databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
        }
        return databaseProvider!!
    }

    @Synchronized
    fun getDownloadCache(context: Context): Cache {
        if (downloadCache == null) {
            val dir = File(context.applicationContext.getExternalFilesDir(null), DOWNLOAD_CONTENT_DIRECTORY)
            downloadCache = SimpleCache(
                dir,
                NoOpCacheEvictor(),
                getDatabaseProvider(context),
            )
        }
        return downloadCache!!
    }

    fun getUpstreamDataSourceFactory(context: Context): DataSource.Factory {
        val appCtx = context.applicationContext
        return DataSource.Factory { DynamicOkHttpDataSource(appCtx) }
    }

    fun getCacheDataSourceFactory(
        context: Context,
        upstreamFactory: DataSource.Factory = getUpstreamDataSourceFactory(context),
    ): CacheDataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(getDownloadCache(context))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @Synchronized
    fun getDownloadManager(context: Context): DownloadManager {
        if (downloadManager == null) {
            val appCtx = context.applicationContext
            downloadManager = DownloadManager(
                appCtx,
                getDatabaseProvider(appCtx),
                getDownloadCache(appCtx),
                getUpstreamDataSourceFactory(appCtx),
                Executors.newFixedThreadPool(4),
            ).apply {
                maxParallelDownloads = 3
            }
        }
        return downloadManager!!
    }

    fun findCompletedDownloadRequest(context: Context, url: String): DownloadRequest? {
        if (url.isBlank()) return null
        return runCatching {
            val cursor = getDownloadManager(context).downloadIndex.getDownloads(
                androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
            )
            cursor.use {
                while (it.moveToNext()) {
                    val d = it.download
                    if (d.request.uri.toString() == url) {
                        return@runCatching d.request
                    }
                }
            }
            null
        }.getOrNull()
    }

    fun saveHeaders(context: Context, url: String, headers: Map<String, String>) {
        if (headers.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_HEADERS, Context.MODE_PRIVATE)
        val json = JSONObject().apply {
            headers.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) }
        }.toString()
        val editor = prefs.edit()
            .putString("url:$url", json)
            .putString("last_headers", json)
        headerMemoryCache["url:$url"] = headers
        headerMemoryCache["last_headers"] = headers
        runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() }?.let { host ->
            editor.putString("host:$host", json)
            headerMemoryCache["host:$host"] = headers
        }
        editor.apply()
    }

    fun headersFor(context: Context, uri: Uri): Map<String, String> {
        val urlKey = "url:$uri"
        headerMemoryCache[urlKey]?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_HEADERS, Context.MODE_PRIVATE)
        val raw = prefs.getString(urlKey, null) ?: uri.host?.let { host ->
            val hostKey = "host:$host"
            headerMemoryCache[hostKey]?.let { return it }
            prefs.getString(hostKey, null)
        } ?: prefs.getString("last_headers", null) ?: return emptyMap()

        return parseHeadersJson(raw).also { parsed ->
            headerMemoryCache[urlKey] = parsed
        }
    }

    private fun parseHeadersJson(raw: String): Map<String, String> = runCatching {
        val obj = JSONObject(raw)
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (v.isNotBlank()) put(k, v)
            }
        }
    }.getOrDefault(emptyMap())

    suspend fun enqueueDownload(
        context: Context,
        playable: Playable,
        poster: String = "",
        season: Int? = null,
        episode: Int? = null,
        episodeTitle: String? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        val rawUrl = playable.url.trim()
        if (rawUrl.isBlank()) return false

        val extracted = if (playable.type == "direct" || IframeStreamExtractor.isDirectStreamUrl(rawUrl)) {
            IframeStreamExtractor.ExtractedStream(
                url = rawUrl,
                headers = playable.headers,
                subtitles = playable.subtitles,
                mimeType = playable.mimeType ?: IframeStreamExtractor.inferMimeType(rawUrl),
            )
        } else {
            IframeStreamExtractor.extract(appCtx, rawUrl)
        }

        if (extracted == null || extracted.url.isBlank()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(appCtx, "No se pudo extraer enlace para descargar", Toast.LENGTH_SHORT).show()
            }
            return false
        }

        return enqueueExtractedDownload(
            context = appCtx,
            playable = playable,
            extracted = extracted,
            poster = poster,
            season = season,
            episode = episode,
            episodeTitle = episodeTitle,
        )
    }

    suspend fun enqueueExtractedDownload(
        context: Context,
        playable: Playable,
        extracted: IframeStreamExtractor.ExtractedStream,
        poster: String = "",
        season: Int? = null,
        episode: Int? = null,
        episodeTitle: String? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        val rawUrl = playable.url.trim()
        val streamUrl = extracted.url.trim()
        if (streamUrl.isBlank()) return false

        val mergedHeaders = buildMap {
            putAll(playable.headers)
            putAll(extracted.headers)
        }
        saveHeaders(appCtx, streamUrl, mergedHeaders)

        val resolvedMime = extracted.mimeType
            ?: playable.mimeType
            ?: IframeStreamExtractor.inferMimeType(streamUrl)

        val metaBytes = JSONObject().apply {
            put("title", playable.title.ifBlank { "Video" })
            put("type", playable.type)
            put("url", streamUrl)
            put("sourceUrl", playable.sourceUrl.ifBlank { rawUrl })
            put("poster", poster.ifBlank { playable.continueMeta?.poster.orEmpty() })
            put("watchKey", playable.key)
            if (!resolvedMime.isNullOrBlank()) put("mimeType", resolvedMime)
            if (season != null) put("season", season.toString())
            if (episode != null) put("episode", episode.toString())
            if (!episodeTitle.isNullOrBlank()) put("episodeTitle", episodeTitle)
            if (mergedHeaders.isNotEmpty()) {
                put("headers", JSONObject().apply {
                    mergedHeaders.forEach { (k, v) -> put(k, v) }
                })
            }
        }.toString().toByteArray(Charsets.UTF_8)

        val requestId = (playable.key.ifBlank { rawUrl } + "|" + (season ?: "") + "|" + (episode ?: ""))
            .hashCode()
            .toString()

        val request: DownloadRequest = if (resolvedMime == MimeTypes.APPLICATION_M3U8 || resolvedMime == MimeTypes.APPLICATION_MPD) {
            prepareAdaptiveDownloadRequest(
                context = appCtx,
                requestId = requestId,
                streamUrl = streamUrl,
                mimeType = resolvedMime,
                metaBytes = metaBytes,
            ) ?: DownloadRequest.Builder(requestId, Uri.parse(streamUrl))
                .setMimeType(resolvedMime)
                .setData(metaBytes)
                .build()
        } else {
            DownloadRequest.Builder(requestId, Uri.parse(streamUrl))
                .apply { if (!resolvedMime.isNullOrBlank()) setMimeType(resolvedMime) }
                .setData(metaBytes)
                .build()
        }
        withContext(Dispatchers.Main) {
            DownloadService.sendAddDownload(
                appCtx,
                ButacaDownloadService::class.java,
                request,
                false,
            )
            Toast.makeText(appCtx, "Descarga iniciada", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private suspend fun prepareAdaptiveDownloadRequest(
        context: Context,
        requestId: String,
        streamUrl: String,
        mimeType: String,
        metaBytes: ByteArray,
    ): DownloadRequest? = withTimeoutOrNull(8_000L) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val mediaItem = MediaItem.Builder()
                    .setUri(streamUrl)
                    .setMimeType(mimeType)
                    .build()
                val helper = DownloadHelper.forMediaItem(
                    context,
                    mediaItem,
                    DefaultRenderersFactory(context),
                    getUpstreamDataSourceFactory(context),
                )
                cont.invokeOnCancellation { runCatching { helper.release() } }
                helper.prepare(object : DownloadHelper.Callback {
                    override fun onPrepared(helper: DownloadHelper) {
                        val req = runCatching {
                            helper.getDownloadRequest(requestId, metaBytes)
                        }.getOrNull()
                        runCatching { helper.release() }
                        if (cont.isActive) cont.resume(req)
                    }

                    override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                        runCatching { helper.release() }
                        if (cont.isActive) cont.resume(null)
                    }
                })
            }
        }
    }

    private class DynamicOkHttpDataSource(private val context: Context) : DataSource {
        private var delegate: OkHttpDataSource? = null
        private val listeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            listeners.add(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val saved = headersFor(context, uri)
            val ua = IframeStreamExtractor.headerIgnoreCase(saved, "User-Agent")
                ?: IframeStreamExtractor.userAgentFor(uri.toString())
            val extra = saved.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            val ds = OkHttpDataSource(IframeStreamExtractor.playerOkHttpClient, ua, extra)
            listeners.forEach { ds.addTransferListener(it) }
            delegate = ds
            return ds.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = delegate?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            delegate?.responseHeaders ?: emptyMap()

        override fun close() {
            delegate?.close()
            delegate = null
        }
    }
}
