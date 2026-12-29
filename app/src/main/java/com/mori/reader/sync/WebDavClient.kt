package com.mori.reader.sync

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.xml.parsers.SAXParserFactory

/** 说明文字可以直接显示给用户的错误。 */
open class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 服务器拒绝了某一个请求，其他文件仍可能成功。 */
class HttpStatusException(val code: Int, message: String) : SyncException(message)

/** 证书没有被系统信任，需要用户核对指纹。 */
class UntrustedCertificate(val fingerprint: String, val subject: String) : SyncException("服务器的证书不受信任")

// 不用 data class，免得密码随 toString 进入日志。
class WebDavAccount(val url: HttpUrl, val username: String, val password: String, val fingerprint: String?)

data class RemoteItem(
    /** 相对根地址的路径，已解码。 */
    val path: String,
    val isFolder: Boolean,
    val size: Long = 0,
    val modified: String? = null,
    val etag: String? = null,
) {
    val name: String get() = path.substringAfterLast('/')
}

/** 整理用户输入的地址；没写协议时按 https，去掉其中夹带的账号和参数。 */
fun parseAddress(input: String): HttpUrl? {
    val text = input.trim()
    val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
    val clean = url.newBuilder().username("").password("").query(null).fragment(null)
    return (if (url.pathSegments.last().isEmpty()) clean else clean.addPathSegment("")).build()
}

/** 只读的 WebDAV 客户端：只会列目录（PROPFIND）和下载（GET），没有任何写操作。 */
class WebDavClient(private val account: WebDavAccount) {
    private val certificates = CertificateGuard(account.fingerprint)
    private val client = certificates.applyTo(
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            // 不允许从 https 跳到 http。跳到其他主机时 OkHttp 会去掉 Authorization。
            .followSslRedirects(false),
    ).build()

    /** 列出一层。返回的内容有任何对不上的地方都会报错，免得把"没看懂"当成"服务器上没有"。 */
    fun list(folder: String): List<RemoteItem> {
        val request = request(address(folder, isFolder = true)).method("PROPFIND", PROPFIND_BODY).header("Depth", "1").build()
        return execute(request) { response ->
            if (response.code != 207) throw SyncException("这个地址不是 WebDAV 服务")
            val base = response.request.url
            val found = try {
                parseMultiStatus(response.body.byteStream())
            } catch (e: SAXException) {
                throw SyncException("服务器返回的目录内容无法识别", e)
            }.map { (base.resolve(it.href) ?: throw SyncException("服务器返回了无效的地址")).folders() to it }

            // 列表里最短的一项是文件夹自己。经过反向代理时它的前缀可能与请求的不同，所以以它为准。
            val self = found.minByOrNull { it.first.size }?.first ?: throw SyncException("服务器返回了空的目录信息")
            val asked = base.folders()
            if (self.isNotEmpty() && asked.isNotEmpty() && self.last() != asked.last()) throw SyncException("服务器返回的目录与请求的不一致")
            found.filter { it.first != self }.map { (segments, raw) ->
                val name = segments.last()
                if (segments.size != self.size + 1 || segments.subList(0, self.size) != self || '/' in name || '\u0000' in name || name == "..") {
                    throw SyncException("服务器返回了目录之外的内容")
                }
                RemoteItem(if (folder.isEmpty()) name else "$folder/$name", raw.isFolder, raw.size, raw.modified, raw.etag)
            }
        }
    }

    /** 下载到 [target]。长度与服务器声明的不符时报错。 */
    fun download(path: String, target: File, onBytes: (Long) -> Unit = {}) {
        // 不接受压缩，才能用长度核对是否完整。
        val request = request(address(path, isFolder = false)).header("Accept-Encoding", "identity").build()
        execute(request) { response ->
            val expected = response.body.contentLength()
            var total = 0L
            target.outputStream().use { output ->
                val input = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    total += n
                    onBytes(total)
                }
            }
            if (expected >= 0 && total != expected) throw IOException("下载不完整")
        }
    }

    private fun address(path: String, isFolder: Boolean): HttpUrl {
        val builder = account.url.newBuilder()
        if (path.isNotEmpty()) {
            path.split('/').forEach { builder.addPathSegment(it) }
            if (isFolder) builder.addPathSegment("")
        }
        return builder.build()
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("Authorization", Credentials.basic(account.username, account.password, Charsets.UTF_8))
        .header("User-Agent", "MoriReader")

    private fun <T> execute(request: Request, read: (Response) -> T): T = try {
        call(request).use { response ->
            when (val code = response.code) {
                in 200..299 -> read(response)
                401 -> throw SyncException("用户名或密码不对")
                403 -> throw HttpStatusException(code, "服务器不允许访问")
                404 -> throw HttpStatusException(code, "服务器上没有这个位置")
                405, 501 -> throw SyncException("这个地址不是 WebDAV 服务")
                in 300..399 -> throw SyncException("服务器要求跳转到不安全的地址")
                else -> throw HttpStatusException(code, "服务器出错（$code）")
            }
        }
    } catch (e: IOException) {
        certificates.rejected?.let { throw UntrustedCertificate(fingerprint(it), it.subjectX500Principal.name) }
        throw when (e) {
            is UnknownHostException -> SyncException("找不到服务器，请检查网络和地址", e)
            is SocketTimeoutException -> SyncException("服务器没有响应", e)
            is SSLException -> SyncException("无法建立安全连接", e)
            else -> SyncException(if (mentions(e, "ENOSPC")) "手机存储空间不足" else "连接中断", e)
        }
    }

    // 家用服务器的动态域名偶尔解析失败，隔一会儿再试一次。
    private fun call(request: Request): Response = try {
        client.newCall(request).execute()
    } catch (_: UnknownHostException) {
        Thread.sleep(1500)
        client.newCall(request).execute()
    }

    private fun mentions(e: Throwable, code: String) = generateSequence(e) { it.cause }.any { code in it.message.orEmpty() }

    private fun HttpUrl.folders() = pathSegments.dropLastWhile { it.isEmpty() }

    private companion object {
        val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
    }
}

internal class RawItem(val href: String, val isFolder: Boolean, val size: Long, val modified: String?, val etag: String?)

internal fun parseMultiStatus(input: InputStream): List<RawItem> {
    val items = mutableListOf<RawItem>()
    val handler = object : DefaultHandler() {
        private val text = StringBuilder()
        private var href = ""
        private var folder = false
        private val values = HashMap<String, String>()

        override fun startElement(uri: String?, name: String, qName: String?, attributes: Attributes?) {
            text.setLength(0)
            if (uri != "DAV:") return
            if (name == "response") {
                href = ""
                folder = false
                values.clear()
            } else if (name == "collection") folder = true
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, name: String, qName: String?) {
            if (uri != "DAV:") return
            val value = text.trim().toString()
            when (name) {
                "href" -> if (href.isEmpty()) href = value
                // 服务器没有的属性会以空值出现在另一组里，忽略即可。
                "getcontentlength", "getlastmodified", "getetag" -> if (value.isNotEmpty()) values[name] = value
                "response" -> {
                    if (href.isEmpty()) throw SAXException("缺少地址")
                    items += RawItem(href, folder, values["getcontentlength"]?.toLongOrNull() ?: 0, values["getlastmodified"], values["getetag"])
                }
            }
        }

        // 不读取外部实体。
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
    }
    SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().parse(input, handler)
    return items
}
