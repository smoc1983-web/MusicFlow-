package com.musicflow.app

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** TV music metadata only. Cancellation also closes the underlying HTTP call. */
internal object TvSongHttp {
    private val client = OkHttpClient.Builder().callTimeout(7,TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build()

    suspend fun get(url: String, headers: Map<String,String>, limit: Int): String {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name,value) -> header(name,value) }
        }.build()
        return text(request,limit)
    }

    suspend fun clip(url: String): String {
        require(CinemaRutubeCatalog.permittedApi(url))
        val request = Request.Builder().url(url).header("Accept","application/json")
            .header("Referer","https://rutube.ru/")
            .header("User-Agent","Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36")
            .build()
        return text(request,2_400_000,2)
    }

    private suspend fun text(request: Request, limit: Int, redirects: Int = 0): String {
        val result = suspendCancellableCoroutine<Pair<String?,String>> { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    val value = try {
                        response.use {
                            if (redirects > 0 && it.isRedirect) {
                                val next = CinemaRutubeCatalog.redirectTarget(request.url.toString(),it.header("Location"))
                                    ?: throw IOException("Invalid clip redirect")
                                return@use next to ""
                            }
                            if (it.code != 200) throw ProviderHttpException(it.code)
                            val source = it.body?.source() ?: throw IOException("Empty music response")
                            if (source.request(limit.toLong() + 1)) throw IOException("Oversized music response")
                            null to source.readUtf8()
                        }
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                        return
                    }
                    continuation.resume(value)
                }
            })
        }
        val next = result.first ?: return result.second
        return text(request.newBuilder().url(next).build(),limit,redirects - 1)
    }
}
