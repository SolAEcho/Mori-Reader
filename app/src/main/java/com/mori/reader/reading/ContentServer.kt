package com.mori.reader.reading

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import com.mori.reader.library.Formats
import com.mori.reader.library.LibraryRepository
import com.mori.reader.library.resolveInside
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * 正文网页的全部请求都由这里应答：页面本身、书库里的文件、联网图片。
 * 其余地址一律拒绝，网页没有别的途径访问网络或文件。
 */
class ContentServer(
    context: Context,
    private val reading: ReadingRepository,
    private val libraries: LibraryRepository,
    private val remoteImages: RemoteImages,
    private val devServer: Boolean,
    private val allowRemote: () -> Boolean,
) {
    private val assets = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()

    val origin = if (devServer) DEV_ORIGIN else ASSET_ORIGIN
    val startUrl = if (devServer) "$DEV_ORIGIN/" else "$ASSET_ORIGIN/assets/reader/index.html"

    /** 返回空表示放行，只用于开发服务器自己的文件。 */
    fun respond(url: Uri): WebResourceResponse? {
        if ("${url.scheme}://${url.encodedAuthority}" != origin) return empty(403)
        val segments = url.pathSegments
        return when (segments.firstOrNull()) {
            "lib" -> library(segments)
            "resolve" -> resolve(segments.getOrNull(1)?.toLongOrNull(), url)
            "remote" -> remote(url.getQueryParameter("u"))
            else -> if (devServer) null else assets.shouldInterceptRequest(url) ?: empty(404)
        }
    }

    private fun library(segments: List<String>): WebResourceResponse {
        val id = segments.getOrNull(1)?.toLongOrNull() ?: return empty(404)
        // 本方法运行在 WebView 的后台线程，可以等待数据库。
        val root = runBlocking { reading.libraryRoot(id) } ?: return empty(404)
        val file = resolveInside(root, segments.drop(2).joinToString("/")) ?: return empty(404)
        val extension = Formats.extension(file.name)
        val imageType = Formats.images[extension]
        return when {
            imageType != null -> ok(imageType, null, file.inputStream())
            extension in Formats.texts -> text(file)
            else -> empty(403)
        }
    }

    /** 查找双链目标：`/resolve/{书库}?from=当前文稿&t=目标&t=目标`，按顺序返回路径，找不到为 null。 */
    private fun resolve(id: Long?, url: Uri): WebResourceResponse {
        if (id == null) return empty(404)
        val index = runBlocking { libraries.links(id) }
        val from = url.getQueryParameter("from").orEmpty()
        val found = JSONArray(url.getQueryParameters("t").map { index.find(from, it) })
        return ok("application/json", "utf-8", ByteArrayInputStream(found.toString().toByteArray()))
    }

    private fun text(file: File): WebResourceResponse {
        if (file.length() > MAX_TEXT_BYTES) return empty(413)
        return ok("text/plain", "utf-8", ByteArrayInputStream(decodeText(file.readBytes()).toByteArray()))
    }

    private fun remote(address: String?): WebResourceResponse {
        if (address == null || !allowRemote()) return empty(403)
        val image = remoteImages.load(address) ?: return empty(404)
        return ok(image.type, null, ByteArrayInputStream(image.bytes))
    }

    private fun ok(type: String, encoding: String?, body: InputStream) =
        WebResourceResponse(type, encoding, 200, "OK", mapOf("Cache-Control" to "no-store"), body)

    private fun empty(status: Int) =
        WebResourceResponse("text/plain", "utf-8", status, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    companion object {
        const val ASSET_ORIGIN = "https://appassets.androidplatform.net"
        const val DEV_ORIGIN = "http://127.0.0.1:5173"
        private const val MAX_TEXT_BYTES = 20L * 1024 * 1024
    }
}
