package com.mori.reader.reading

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.MotionEvent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class TocItem(val id: String, val level: Int, val text: String)

data class WebSettings(
    val theme: String,
    val font: String,
    val fontSize: Int,
    val lineHeight: Float,
    val margin: Int,
    val remoteImages: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("theme", theme)
        .put("font", font)
        .put("fontSize", fontSize)
        .put("lineHeight", lineHeight.toDouble())
        .put("margin", margin)
        .put("remoteImages", remoteImages)
}

interface ReaderEvents {
    /** [view] 表示整篇是一张可以缩放的图。 */
    fun onOpened(items: List<TocItem>, at: Float, view: Boolean)
    fun onPosition(position: String, at: Float)
    fun onFinished()
    fun onDocumentLink(path: String, hash: String)
    fun onExternalLink(url: String)
    fun onNext()

    /** 读者滚动了正文。打开时恢复位置引起的滚动不算。 */
    fun onScrolled()
    fun onCopy(text: String)

    /** 嵌入块的查看器打开或关闭。 */
    fun onViewer(open: Boolean)
    fun onTap()
    fun onCrashed()
}

/** 从搜索结果打开时要找的文字，以及它在原文里所在的一行。 */
data class FindText(val text: String, val line: String)

data class OpenRequest(val url: String, val position: String?, val hash: String?, val find: FindText?, val next: String?)

/** 装载正文网页的 WebView，以及与它之间的消息收发。每个阅读页各用一个，只打开一篇文稿。 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class ReaderWebView(
    context: Context,
    private val server: ContentServer,
    private val events: ReaderEvents,
) : WebView(context) {
    private var reply: JavaScriptReplyProxy? = null
    private var request: OpenRequest? = null
    private var webSettings: WebSettings? = null
    private var closed = false
    private val slop = 24 * resources.displayMetrics.density
    private var touched = false
    private var travelled = 0

    init {
        isVerticalScrollBarEnabled = true
        overScrollMode = OVER_SCROLL_NEVER
        settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            // 字号由应用自己的设置控制，不再叠加系统字体缩放。
            textZoom = 100
        }
        webViewClient = Client()
        WebViewCompat.addWebMessageListener(this, "MoriBridge", setOf(server.origin)) { _, message, _, isMainFrame, proxy ->
            if (closed || !isMainFrame) return@addWebMessageListener
            reply = proxy
            message.data?.let { runCatching { JSONObject(it) }.getOrNull() }?.let(::handle)
        }
        loadUrl(server.startUrl)
    }

    fun open(request: OpenRequest) {
        this.request = request
        sendOpen()
    }

    fun apply(settings: WebSettings) {
        if (settings == webSettings) return
        val first = webSettings == null
        webSettings = settings
        if (first) sendOpen() else post(JSONObject().put("t", "settings").put("settings", settings.toJson()))
    }

    fun goTo(id: String) = post(JSONObject().put("t", "goto").put("id", id))

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) startScroll()
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (!touched) return
        travelled += abs(t - oldt)
        if (travelled > slop) events.onScrolled()
    }

    private fun startScroll() {
        touched = true
        travelled = 0
    }

    /** 图表和图片文稿：旋转 90 度。 */
    fun rotate() = post(JSONObject().put("t", "view").put("act", "rotate"))

    /** 图表和图片文稿：整张适应屏幕。 */
    fun fit() = post(JSONObject().put("t", "view").put("act", "fit"))

    /** 翻一屏，1 向下，-1 向上。 */
    fun turn(direction: Int) {
        startScroll()
        post(JSONObject().put("t", "page").put("direction", direction))
    }

    fun closeViewer() = post(JSONObject().put("t", "closeViewer"))

    /** 取走最后的位置再销毁，避免丢掉停止滚动前后那一瞬间的进度。 */
    fun close() {
        if (closed) return
        flush { destroy() }
        closed = true
    }

    fun flush(then: () -> Unit = {}) {
        if (closed) return
        evaluateJavascript("window.mori ? JSON.stringify(window.mori.snapshot()) : null") { result ->
            // 返回值是再包了一层引号的 JSON 字符串。
            runCatching { JSONArray("[$result]").getString(0) }.getOrNull()
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?.takeIf { it.optInt("token") == TOKEN }
                ?.optJSONObject("position")
                ?.let(::reportPosition)
            then()
        }
    }

    private fun sendOpen() {
        val request = request ?: return
        val settings = webSettings ?: return
        post(
            JSONObject()
                .put("t", "open")
                .put("token", TOKEN)
                .put("url", request.url)
                .put("position", request.position?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject.NULL)
                .put("hash", request.hash ?: JSONObject.NULL)
                .put("find", request.find?.let { JSONObject().put("text", it.text).put("line", it.line) } ?: JSONObject.NULL)
                .put("next", request.next ?: JSONObject.NULL)
                .put("settings", settings.toJson()),
        )
    }

    private fun post(message: JSONObject) {
        if (!closed) reply?.postMessage(message.toString())
    }

    private fun reportPosition(position: JSONObject) =
        events.onPosition(position.toString(), position.optDouble("percent", 0.0).toFloat().coerceIn(0f, 1f))

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "ready" -> sendOpen()
            "opened" -> {
                val items = m.optJSONArray("toc") ?: JSONArray()
                events.onOpened(
                    (0 until items.length()).map { i ->
                        items.getJSONObject(i).let { TocItem(it.optString("id"), it.optInt("level", 1), it.optString("text")) }
                    },
                    m.optDouble("percent", 0.0).toFloat(),
                    m.optBoolean("view"),
                )
            }
            "position" -> m.optJSONObject("position")?.let(::reportPosition)
            "finished" -> events.onFinished()
            "doc" -> events.onDocumentLink(m.optString("path"), m.optString("hash"))
            "external" -> events.onExternalLink(m.optString("url"))
            "next" -> events.onNext()
            "copy" -> events.onCopy(m.optString("text"))
            "viewer" -> events.onViewer(m.optBoolean("open"))
            "tap" -> events.onTap()
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            server.respond(request.url)

        // 正文里的链接都经消息桥处理，网页自身不允许跳转。
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            closed = true
            events.onCrashed()
            destroy()
            return true
        }
    }

    companion object {
        /** 一个 WebView 只打开一篇文稿，编号固定即可。 */
        private const val TOKEN = 1

        fun documentUrl(libraryId: Long, path: String): String =
            "/lib/$libraryId/" + path.split('/').joinToString("/") { Uri.encode(it) }
    }
}
