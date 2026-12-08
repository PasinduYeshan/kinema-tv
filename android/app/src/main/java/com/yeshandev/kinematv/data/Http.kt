package com.yeshandev.kinematv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Why a provider call failed. Messages are safe to show: no URLs, tokens or bodies. */
sealed class ProviderException(message: String) : Exception(message) {
    class Network : ProviderException("Couldn't reach the service. Check the connection and try again.")
    class CredentialRejected(service: String) : ProviderException("$service rejected the API token. Update it in Settings.")
    class RateLimited(service: String) : ProviderException("$service is busy. Try again in a minute.")
    class Service(service: String, detail: String) : ProviderException("$service: $detail")
    class Malformed(service: String) : ProviderException("$service sent a response Kinema can't read.")
    class TooLarge(service: String) : ProviderException("$service sent too much data.")
    /** The prepared job can't serve this file (any more); prepare again. */
    class FileNotFound(service: String) : ProviderException("$service no longer has this file. Try again.")
}

val json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    explicitNulls = false
}

/**
 * Shared HTTP rules (from kinema's adapters): bounded timeouts, no redirects so
 * a bearer token can never follow one, and a cap on response size.
 */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Cinemeta redirects catalogs to a sibling host; only its own HTTPS hosts are allowed. */
    private val cinemetaHosts = setOf("v3-cinemeta.strem.io", "cinemeta-catalogs.strem.io")
    val catalog: OkHttpClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (!url.isHttps || url.host !in cinemetaHosts) throw IOException("redirect outside Cinemeta")
            chain.proceed(chain.request())
        }
        .build()

    /** Images and media may redirect to CDNs; they never carry provider tokens. */
    val media: OkHttpClient = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    class Reply(val code: Int, val body: String)

    suspend fun execute(
        request: Request,
        service: String,
        maxBytes: Long = 4L * 1024 * 1024,
        using: OkHttpClient = client,
    ): Reply =
        withContext(Dispatchers.IO) {
            val response = try {
                using.newCall(request).await()
            } catch (e: IOException) {
                throw ProviderException.Network()
            }
            response.use {
                val source = it.body.source()
                // request() buffers up to maxBytes + 1; true means the body is larger.
                val tooLarge = try {
                    source.request(maxBytes + 1)
                } catch (e: IOException) {
                    throw ProviderException.Network()
                }
                if (tooLarge) throw ProviderException.TooLarge(service)
                Reply(it.code, source.buffer.readUtf8())
            }
        }

    class Bytes(val code: Int, val body: ByteArray)

    /** Like [execute], for a binary or not-yet-decoded body. */
    suspend fun executeBytes(
        request: Request,
        service: String,
        maxBytes: Long,
        using: OkHttpClient = client,
    ): Bytes =
        withContext(Dispatchers.IO) {
            val response = try {
                using.newCall(request).await()
            } catch (e: IOException) {
                throw ProviderException.Network()
            }
            response.use {
                val source = it.body.source()
                val tooLarge = try {
                    source.request(maxBytes + 1)
                } catch (e: IOException) {
                    throw ProviderException.Network()
                }
                if (tooLarge) throw ProviderException.TooLarge(service)
                Bytes(it.code, source.buffer.readByteArray())
            }
        }

    suspend fun getJson(
        request: Request,
        service: String,
        maxBytes: Long = 4L * 1024 * 1024,
        using: OkHttpClient = client,
    ): JsonElement {
        val reply = execute(request, service, maxBytes, using)
        when (reply.code) {
            in 200..299 -> {}
            401, 403 -> throw ProviderException.CredentialRejected(service)
            429 -> throw ProviderException.RateLimited(service)
            404 -> throw ProviderException.Service(service, "not found")
            else -> throw ProviderException.Service(service, "error ${reply.code}")
        }
        // Off the caller's thread: a catalog page or a source list can be half a megabyte,
        // and screens ask for them from the main thread.
        return withContext(Dispatchers.Default) {
            try {
                json.parseToJsonElement(reply.body)
            } catch (e: Exception) {
                throw ProviderException.Malformed(service)
            }
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
    })
}
