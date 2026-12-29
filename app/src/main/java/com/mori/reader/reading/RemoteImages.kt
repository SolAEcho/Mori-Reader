package com.mori.reader.reading

import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** 由原生下载并缓存文稿里的联网图片，正文网页本身不联网。 */
class RemoteImages(cacheDir: File) {
    class Image(val type: String, val bytes: ByteArray)

    private val client = OkHttpClient.Builder()
        .cache(Cache(cacheDir, 200L * 1024 * 1024))
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    fun load(address: String): Image? {
        // 图片不走明文请求，http 图片改用 https 尝试。
        val url = address.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://").toHttpUrlOrNull() ?: return null
        if (!url.isHttps) return null
        return runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val type = response.body.contentType()
                if (!response.isSuccessful || type?.type != "image" || response.body.contentLength() > MAX_BYTES) return null
                val source = response.body.source()
                // 服务器可能不给长度，读取时再限制一次。
                if (source.request(MAX_BYTES + 1)) return null
                Image("${type.type}/${type.subtype}", source.readByteArray())
            }
        }.getOrNull()
    }

    private companion object {
        const val MAX_BYTES = 30L * 1024 * 1024
    }
}
