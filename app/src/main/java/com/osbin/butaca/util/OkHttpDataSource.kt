package com.osbin.butaca.util

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Call
import okhttp3.Headers
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import kotlin.math.min

/**
 * [DataSource] HTTP/2 respaldado por OkHttp para Media3 ExoPlayer.
 * Evita que servidores CDN que rechazan HttpURLConnection (HTTP/1.1) devuelvan HTTP 403.
 */
@UnstableApi
class OkHttpDataSource(
    private val callFactory: Call.Factory,
    private val userAgent: String,
    private val defaultRequestProperties: Map<String, String> = emptyMap(),
) : BaseDataSource(/* isNetwork= */ true) {

    class Factory(
        private val callFactory: Call.Factory,
        private val userAgent: String,
        private val defaultRequestProperties: Map<String, String> = emptyMap(),
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            OkHttpDataSource(callFactory, userAgent, defaultRequestProperties)
    }

    private var currentSpec: DataSpec? = null
    private var response: Response? = null
    private var responseStream: InputStream? = null
    private var opened = false
    private var bytesToRead = 0L
    private var bytesRead = 0L

    override fun open(dataSpec: DataSpec): Long {
        currentSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val request = buildRequest(dataSpec)
        val resp = try {
            callFactory.newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }

        response = resp
        val code = resp.code
        if (!resp.isSuccessful) {
            val headers = resp.headers.toMultimap()
            val errorBody = runCatching { resp.body?.bytes() ?: ByteArray(0) }.getOrDefault(ByteArray(0))
            closeQuietly()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                resp.message,
                /* cause= */ null,
                headers,
                dataSpec,
                errorBody,
            )
        }

        val body = resp.body ?: run {
            closeQuietly()
            throw HttpDataSource.HttpDataSourceException(
                "Empty response body",
                dataSpec,
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        responseStream = body.byteStream()

        val contentLength = body.contentLength()
        bytesToRead = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLength != -1L -> contentLength
            else -> C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = bytesToRead - bytesRead
            if (remaining <= 0L) return C.RESULT_END_OF_INPUT
        }

        val stream = responseStream ?: return C.RESULT_END_OF_INPUT
        val maxRead = if (bytesToRead == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(length.toLong(), bytesToRead - bytesRead).toInt()
        }

        return try {
            val read = stream.read(buffer, offset, maxRead)
            if (read == -1) {
                C.RESULT_END_OF_INPUT
            } else {
                bytesRead += read
                bytesTransferred(read)
                read
            }
        } catch (e: IOException) {
            val spec = currentSpec ?: DataSpec(Uri.EMPTY)
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                spec,
                HttpDataSource.HttpDataSourceException.TYPE_READ,
            )
        }
    }

    override fun getUri(): Uri? =
        response?.request?.url?.toString()?.let { Uri.parse(it) } ?: currentSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: emptyMap()

    override fun close() {
        currentSpec = null
        closeQuietly()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun buildRequest(dataSpec: DataSpec): Request {
        val headersBuilder = Headers.Builder()
        headersBuilder.set("User-Agent", userAgent)
        defaultRequestProperties.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) && v.isNotBlank()) {
                headersBuilder.set(k, v)
            }
        }
        dataSpec.httpRequestHeaders.forEach { (k, v) ->
            if (v.isNotBlank()) headersBuilder.set(k, v)
        }
        if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            val rangeEnd = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                (dataSpec.position + dataSpec.length - 1).toString()
            } else {
                ""
            }
            headersBuilder.set("Range", "bytes=${dataSpec.position}-$rangeEnd")
        }

        val body = dataSpec.httpBody?.toRequestBody(null)
        val method = when (dataSpec.httpMethod) {
            DataSpec.HTTP_METHOD_POST -> "POST"
            DataSpec.HTTP_METHOD_HEAD -> "HEAD"
            else -> "GET"
        }

        return Request.Builder()
            .url(dataSpec.uri.toString())
            .headers(headersBuilder.build())
            .method(method, body)
            .build()
    }

    private fun closeQuietly() {
        runCatching { responseStream?.close() }
        runCatching { response?.close() }
        responseStream = null
        response = null
    }
}
