package com.music.spotui.data.api

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Shared OkHttpClient and power-save helpers: keeps a single connection/thread pool across
 * artwork lookups, Welcome mosaic fetches, Room link resolution, and APK updates.
 */
object AppHttp {
    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** Derived client sharing the same connection pool and dispatcher as [base]. */
    fun client(timeoutMs: Long = 5_000L, followRedirects: Boolean = true): OkHttpClient =
        if (timeoutMs == 30_000L && followRedirects) base
        else base.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .followRedirects(followRedirects)
            .build()

    /** Cancellable GET request that aborts the underlying HTTP call on coroutine cancellation. */
    suspend fun getString(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 5_000L,
    ): Pair<Int, String?> = suspendCancellableCoroutine { cont ->
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        val call = client(timeoutMs).newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(0 to null)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    val body = if (r.isSuccessful) runCatching { r.body.string() }.getOrNull() else null
                    if (cont.isActive) cont.resume(r.code to body)
                }
            }
        })
    }

    fun isPowerSave(context: Context): Boolean =
        runCatching { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false)
}
