package com.mori.reader

import com.mori.reader.data.SyncEntryEntity
import com.mori.reader.sync.HttpStatusException
import com.mori.reader.sync.LARGE_FILE_BYTES
import com.mori.reader.sync.RemoteItem
import com.mori.reader.sync.SyncException
import com.mori.reader.sync.SyncStore
import com.mori.reader.sync.Syncer
import com.mori.reader.sync.UntrustedCertificate
import com.mori.reader.sync.WebDavAccount
import com.mori.reader.sync.WebDavClient
import com.mori.reader.sync.fingerprint
import com.mori.reader.sync.parseAddress
import com.mori.reader.sync.planSync
import com.mori.reader.sync.sendsPasswordInClear
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Credentials
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

/** 内存里的 WebDAV 服务器：键是相对路径，值是内容。 */
private class FakeDav(val files: MutableMap<String, String>) : Dispatcher() {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    var override: (String, String) -> MockResponse? = { _, _ -> null }
    var withEtag = true

    private fun encode(path: String) = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun entry(path: String, folder: Boolean): String {
        val body = if (folder) "<d:resourcetype><d:collection/></d:resourcetype>" else {
            val content = files.getValue(path)
            "<d:resourcetype/><d:getcontentlength>${content.toByteArray().size}</d:getcontentlength>" +
                "<d:getlastmodified>Tue, 01 Dec 2026 08:00:00 GMT</d:getlastmodified>" +
                if (withEtag) "<d:getetag>\"${content.hashCode()}\"</d:getetag>" else ""
        }
        val href = "/dav/库/$path".trimEnd('/') + if (folder) "/" else ""
        return "<d:response><d:href>${encode(href).replace("&", "&amp;")}</d:href><d:propstat><d:prop>$body</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
    }

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests += request
        val path = request.url.pathSegments.drop(2).joinToString("/").trimEnd('/')
        override(request.method, path)?.let { return it }
        if (request.headers["Authorization"] != Credentials.basic("读者", "密:码", Charsets.UTF_8)) return MockResponse(401)
        if (request.method == "GET") return files[path]?.let { MockResponse(200, body = it) } ?: MockResponse(404)
        val prefix = if (path.isEmpty()) "" else "$path/"
        val children = files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
        val folders = children.filter { '/' in it }.map { it.substringBefore('/') }.distinct()
        val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""" + entry(path, true) +
            folders.joinToString("") { entry(prefix + it, true) } +
            children.filter { '/' !in it }.joinToString("") { entry(prefix + it, false) } + "</d:multistatus>"
        return MockResponse(207, body = xml)
    }
}

private class MemoryStore : SyncStore {
    val entries = java.util.concurrent.ConcurrentHashMap<String, SyncEntryEntity>()
    override suspend fun all() = entries.values.toList()
    override suspend fun put(entry: SyncEntryEntity) { entries[entry.path] = entry }
    override suspend fun remove(paths: List<String>) = paths.forEach { entries.remove(it) }
}

class SyncTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val server = MockWebServer()
    private val store = MemoryStore()
    private val dav = FakeDav(sortedMapOf("首页.md" to "一", "笔记/a & b#1%.md" to "二", "笔记/图/x.png" to "三", ".claude/c.md" to "四", ".git/d.md" to "不要", "包.zip" to "不要"))
    private val root by lazy { temp.root.resolve("files") }

    @Before
    fun start() {
        server.dispatcher = dav
        server.start()
    }

    @After
    fun stop() = server.close()

    private fun account(password: String = "密:码", fingerprint: String? = null) =
        WebDavAccount(server.url("/dav/库/"), "读者", password, fingerprint)

    private fun syncer(account: WebDavAccount = account()) =
        Syncer(WebDavClient(account), 1, root, temp.root.resolve("part"), store, setOf(".git"))

    private fun sync() = runBlocking { syncer().run() }
    private fun local() = root.walk().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toSortedSet()
    private fun gets() = dav.requests.count { it.method == "GET" }

    @Test
    fun 首次同步下载能打开的文件_再次同步不重复下载() {
        assertEquals(4, sync().downloaded)
        assertEquals(sortedSetOf(".claude/c.md", "笔记/a & b#1%.md", "笔记/图/x.png", "首页.md"), local())
        assertEquals("二", root.resolve("笔记/a & b#1%.md").readText())
        assertEquals(1796112000000, root.resolve("首页.md").lastModified())
        assertEquals(4, gets())
        assertEquals(0, sync().downloaded)
        assertEquals(4, gets())
        assertTrue(temp.root.resolve("part").list().orEmpty().isEmpty())
        assertEquals(setOf("GET", "PROPFIND"), dav.requests.map { it.method }.toSet())
    }

    @Test
    fun 更新和删除() {
        sync()
        dav.files["首页.md"] = "改"
        dav.files.remove("笔记/图/x.png")
        assertEquals(1, sync().downloaded)
        assertEquals("改", root.resolve("首页.md").readText())
        assertFalse(root.resolve("笔记/图").exists())
        assertTrue(root.resolve("笔记").exists())
    }

    @Test
    fun 没有ETag时比较大小和时间() {
        dav.withEtag = false
        sync()
        dav.files["首页.md"] = "长一点"
        assertEquals(1, sync().downloaded)
        assertEquals(0, sync().downloaded)
    }

    @Test
    fun 本地副本丢失会重新下载() {
        sync()
        root.resolve("首页.md").delete()
        assertEquals(1, sync().downloaded)
    }

    @Test
    fun 有一层列不出来时什么都不删() {
        sync()
        dav.files.remove("首页.md")
        dav.override = { method, path -> if (method == "PROPFIND" && path == "笔记/图") MockResponse(500) else null }
        assertThrows(SyncException::class.java) { sync() }
        assertTrue(root.resolve("首页.md").exists())
        dav.override = { method, path -> if (method == "PROPFIND" && path == "笔记") MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() else null }
        assertThrows(SyncException::class.java) { sync() }
        dav.override = { method, path -> if (method == "PROPFIND" && path == "笔记") MockResponse(207, body = """<d:multistatus xmlns:d="DAV:"><d:response>""") else null }
        assertThrows(SyncException::class.java) { sync() }
        dav.override = { method, path -> if (method == "PROPFIND" && path == "笔记") MockResponse(207, body = """<d:multistatus xmlns:d="DAV:"/>""") else null }
        assertThrows(SyncException::class.java) { sync() }
        assertEquals(4, local().size)
    }

    @Test
    fun 大量删除和清空要先确认() {
        sync()
        dav.files.clear()
        val emptied = sync()
        assertEquals(4, emptied.unconfirmedDeletes.size)
        assertEquals(4, local().size)
        dav.files["首页.md"] = "一"
        val most = sync()
        assertEquals(3, most.unconfirmedDeletes.size)
        runBlocking { syncer().delete(most.unconfirmedDeletes) }
        assertEquals(sortedSetOf("首页.md"), local())
        assertTrue(sync().unconfirmedDeletes.isEmpty())
    }

    @Test
    fun 有文件下载失败时不删除旧文件() {
        sync()
        dav.files.remove("首页.md")
        dav.files["改名.md"] = "一"
        dav.override = { method, path -> if (method == "GET" && path == "改名.md") MockResponse(500) else null }
        assertEquals(1, sync().failed)
        assertTrue(root.resolve("首页.md").exists())
        dav.override = { _, _ -> null }
        sync()
        assertFalse(root.resolve("首页.md").exists())
        assertTrue(root.resolve("改名.md").exists())
    }

    @Test
    fun 下载中断不会留下残缺文件() {
        sync()
        dav.files["首页.md"] = "新内容".repeat(9000)
        dav.override = { method, path ->
            if (method == "GET" && path == "首页.md") MockResponse.Builder().body("新内容".repeat(9000)).onResponseBody(SocketEffect.CloseSocket()).build() else null
        }
        assertThrows(SyncException::class.java) { sync() }
        assertEquals("一", root.resolve("首页.md").readText())
        dav.override = { _, _ -> null }
        assertEquals(1, sync().downloaded)
    }

    @Test
    fun 文件换成同名文件夹() {
        sync()
        dav.files.remove("首页.md")
        dav.files["首页.md/里面.md"] = "五"
        sync()
        assertEquals("五", root.resolve("首页.md/里面.md").readText())
    }

    @Test
    fun 目录之外的地址被拒绝() {
        for (href in listOf("/dav/别处/x.md", "/dav/库/%2E%2E%2Fx.md", "/dav/库/a/b.md", "/dav/x.md")) {
            dav.override = { _, _ ->
                MockResponse(207, body = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/dav/%E5%BA%93/</d:href></d:response><d:response><d:href>$href</d:href></d:response></d:multistatus>""")
            }
            assertThrows(href, SyncException::class.java) { sync() }
        }
        assertTrue(local().isEmpty())
    }

    @Test
    fun 反向代理改过前缀也能识别() {
        dav.override = { method, _ ->
            if (method == "PROPFIND") MockResponse(207, body = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/%E5%BA%93/</d:href></d:response><d:response><d:href>/%E5%BA%93/%E9%A6%96%E9%A1%B5.md</d:href></d:response></d:multistatus>""") else null
        }
        assertEquals(1, sync().downloaded)
    }

    @Test
    fun 密码不对() {
        val e = assertThrows(SyncException::class.java) { WebDavClient(account("错")).list("") }
        assertEquals("用户名或密码不对", e.message)
        assertFalse(account().toString().contains("密"))
    }

    @Test
    fun 跳到其他主机时不带密码() {
        MockWebServer().use { other ->
            other.start()
            other.enqueue(MockResponse(404))
            dav.override = { _, _ -> MockResponse.Builder().code(307).addHeader("Location", other.url("/x/")).build() }
            assertThrows(HttpStatusException::class.java) { WebDavClient(account()).list("") }
            val received = other.takeRequest()
            assertEquals("PROPFIND", received.method)
            assertNull(received.headers["Authorization"])
        }
    }

    @Test
    fun 自签名证书要先确认指纹() {
        fun serve(certificate: HeldCertificate) = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
            dispatcher = dav
            start()
        }
        // 主机名故意不匹配：确认过的那一张仍应接受。
        val certificate = HeldCertificate.Builder().commonName("nas").addSubjectAlternativeName("nas.example").build()
        serve(certificate).use { https ->
            val url = https.url("/dav/库/")
            val e = assertThrows(UntrustedCertificate::class.java) { WebDavClient(WebDavAccount(url, "读者", "密:码", null)).list("") }
            assertEquals(fingerprint(certificate.certificate), e.fingerprint)
            assertTrue(dav.requests.isEmpty())
            assertEquals(5, WebDavClient(WebDavAccount(url, "读者", "密:码", e.fingerprint)).list("").size)
        }
        serve(HeldCertificate.Builder().commonName("nas").build()).use { https ->
            assertThrows(UntrustedCertificate::class.java) {
                WebDavClient(WebDavAccount(https.url("/dav/库/"), "读者", "密:码", fingerprint(certificate.certificate))).list("")
            }
        }
    }

    @Test
    fun 大文件只登记() {
        val big = RemoteItem("大.md", false, LARGE_FILE_BYTES + 1, null, "1")
        val plan = planSync(emptyList(), listOf(big), emptySet()) { false }
        assertEquals(listOf(big), plan.large)
        assertTrue(plan.download.isEmpty())
        val known = SyncEntryEntity(1, "大.md", "1", null, LARGE_FILE_BYTES + 1, large = true)
        assertTrue(planSync(listOf(known), listOf(big), emptySet()) { false }.large.isEmpty())
        assertEquals(1, planSync(listOf(known), listOf(big.copy(etag = "2")), emptySet()) { false }.large.size)
        assertTrue(planSync(listOf(known.copy(large = false)), listOf(big), emptySet()) { true }.large.isEmpty())
    }

    @Test
    fun 地址整理与明文警告() {
        assertEquals("https://nas.example:5666/notebook/", parseAddress(" nas.example:5666/notebook ").toString())
        assertEquals("https://nas.example/a/", parseAddress("https://u:p@nas.example/a/?x=1#y").toString())
        assertNull(parseAddress("http://"))
        assertNull(parseAddress("ftp://nas/a"))
        for (address in listOf("192.168.1.5", "10.0.0.2", "172.20.0.1", "127.0.0.1", "[fd00::1]", "[fe80::1]", "nas.local")) {
            assertFalse(address, sendsPasswordInClear(parseAddress("http://$address/")!!))
        }
        for (address in listOf("8.8.8.8", "172.32.0.1", "nas.example", "[2001:db8::1]", "10.0.0.2.example")) {
            assertTrue(address, sendsPasswordInClear(parseAddress("http://$address/")!!))
        }
        assertFalse(sendsPasswordInClear(parseAddress("https://nas.example/")!!))
    }

    @Test
    fun 改了跳过名单后删掉副本_不当作服务器丢了文件() {
        fun known(path: String) = SyncEntryEntity(1, path, "e", null, 1, false)
        val paths = listOf("附件/a.png", "附件/b.png", "甲/附件/c.png", "甲/正文.md")
        val plan = planSync(paths.map(::known), listOf(RemoteItem("甲/正文.md", false, 1, null, "e")), setOf("附件")) { true }
        assertEquals(paths.take(3), plan.dropped)
        assertTrue(plan.delete.isEmpty())
        assertFalse(plan.suspicious)
    }
}
