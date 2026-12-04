package com.thientech.tmovie.core.rust

import com.thientech.tmovie.core.model.Api
import com.thientech.tmovie.core.model.CoreException
import com.thientech.tmovie.core.model.Fetch
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The Android apps' entry to tmovie-core: [api] is PhimAPI, the hot list and the 18+ policy, all decided in
 * Rust. The only Android code is the download, through OkHttp.
 */
object Core {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val api: Api by lazy { Api(OkFetch) }

    private object OkFetch : Fetch {
        override suspend fun get(url: String): ByteArray = withContext(Dispatchers.IO) {
            try {
                http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw CoreException.Http(res.code.toUShort())
                    res.body?.bytes() ?: throw CoreException.Http(res.code.toUShort())
                }
            } catch (e: IOException) {
                throw CoreException.Network(e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
