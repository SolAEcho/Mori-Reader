package com.mori.reader.sync

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager

/** 证书的 SHA-256 指纹，写成便于核对的形式。 */
fun fingerprint(certificate: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString(":") { "%02X".format(it) }

/** 除系统信任的证书外，只额外接受用户确认过的那一张。 */
internal class CertificateGuard(private val trusted: String?) : X509ExtendedTrustManager() {
    private val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()

    /** 最近一次被拒绝的证书，用来向用户显示指纹。 */
    @Volatile
    var rejected: X509Certificate? = null
        private set

    fun applyTo(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@CertificateGuard), null) }
        val standard = OkHttpClient().hostnameVerifier
        return builder.sslSocketFactory(context.socketFactory, this).hostnameVerifier { host, session ->
            val certificate = session.peerCertificates.first() as X509Certificate
            (accepted(certificate) || standard.verify(host, session)).also { if (!it) rejected = certificate }
        }
    }

    private fun accepted(certificate: X509Certificate) = trusted != null && fingerprint(certificate) == trusted

    private fun check(chain: Array<X509Certificate>, bySystem: () -> Unit) {
        if (accepted(chain[0])) return
        try {
            bySystem()
        } catch (e: CertificateException) {
            rejected = chain[0]
            throw e
        }
    }

    // 必须把连接信息一起交给系统：网络安全配置里有按域名的规则时，安卓会拒绝不知道主机名的校验。
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
        check(chain) { system.checkServerTrusted(chain, authType, socket) }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
        check(chain) { system.checkServerTrusted(chain, authType, engine) }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        check(chain) { system.checkServerTrusted(chain, authType) }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException()
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) = throw CertificateException()
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) = throw CertificateException()

    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
}

/** 用 http 连到公网地址时，密码会明文经过沿途的网络。内网 IP 和 .local 名称除外。 */
fun sendsPasswordInClear(url: HttpUrl): Boolean {
    if (url.isHttps) return false
    val host = url.host
    if (host == "localhost" || host.endsWith(".local")) return false
    // 只解析 IP 字面量；域名一律当作公网，不去查询 DNS。
    val isLiteral = ':' in host || host.matches(Regex("\\d+(\\.\\d+){3}"))
    if (!isLiteral) return true
    val ip = InetAddress.getByName(host)
    val bytes = ip.address
    val uniqueLocal = bytes.size == 16 && bytes[0].toInt() and 0xFE == 0xFC
    return !(ip.isSiteLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress || uniqueLocal)
}
