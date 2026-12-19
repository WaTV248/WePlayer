package com.example.player

import android.annotation.SuppressLint
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object HttpNetworkHelper {

    fun buildConfiguredClient(
        cookieJar: CookieJar,
        allowInvalidSsl: Boolean
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .cookieJar(cookieJar)
            .authenticator(UrlCredentialsAuthenticator)

        if (allowInvalidSsl) {
            applyUnsafeSsl(builder)
        }
        return builder.build()
    }

    fun buildHttp11Client(
        base: OkHttpClient,
        forceNoCookies: Boolean = false
    ): OkHttpClient {
        val builder = base.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
        if (forceNoCookies) {
            builder.cookieJar(CookieJar.NO_COOKIES)
        }
        return builder.build()
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun applyUnsafeSsl(builder: OkHttpClient.Builder) {
        runCatching {
            val trustAllManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(trustAllManager), SecureRandom())
            builder.sslSocketFactory(sslContext.socketFactory, trustAllManager)
            builder.hostnameVerifier { _, _ -> true }
        }
    }

    fun encodeBase64Utf8(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

            out.append(table[b0 ushr 2])
            out.append(table[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            out.append(if (hasB1) table[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            out.append(if (hasB2) table[b2 and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }
}

/**
 * Supports HTTP Basic and HTTP Digest (RFC 2617 / 7616) authentication from embedded URL
 * credentials (`http://user:pass@host:9981/...`), commonly used by TVHeadend and proxies.
 */
object UrlCredentialsAuthenticator : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        val url = response.request.url
        val username = url.username
        val password = url.password
        if (username.isEmpty() && password.isEmpty()) return null

        val prevAuth = response.request.header("Authorization").orEmpty()
        val challenges = response.challenges()

        // Prefer Digest if offered by server (e.g., TVHeadend) and not already tried with Digest
        val digestChallenge = challenges.firstOrNull { it.scheme.equals("Digest", ignoreCase = true) }
        if (digestChallenge != null && !prevAuth.startsWith("Digest ", ignoreCase = true)) {
            val digestHeader = buildDigestHeader(
                method = response.request.method,
                uri = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: ""),
                username = username,
                password = password,
                params = digestChallenge.authParams
            )
            if (digestHeader != null) {
                return response.request.newBuilder()
                    .header("Authorization", digestHeader)
                    .build()
            }
        }

        // Fall back to Basic if not already attempted
        val basicChallenge = challenges.firstOrNull { it.scheme.equals("Basic", ignoreCase = true) }
        if (basicChallenge != null && !prevAuth.startsWith("Basic ", ignoreCase = true)) {
            val encoded = HttpNetworkHelper.encodeBase64Utf8("$username:$password")
            return response.request.newBuilder()
                .header("Authorization", "Basic $encoded")
                .build()
        }

        return null
    }

    private fun buildDigestHeader(
        method: String,
        uri: String,
        username: String,
        password: String,
        params: Map<String?, String>
    ): String? {
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        val algorithm = params["algorithm"] ?: "MD5"
        val opaque = params["opaque"]
        val qopRaw = params["qop"] ?: ""
        val qopOptions = qopRaw.split(",").map { it.trim().lowercase() }
        val qop = when {
            "auth" in qopOptions -> "auth"
            else -> null
        }

        val digestAlgo = if (algorithm.contains("256", ignoreCase = true)) "SHA-256" else "MD5"
        fun hash(s: String): String {
            val bytes = MessageDigest.getInstance(digestAlgo).digest(s.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        var ha1 = hash("$username:$realm:$password")
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)
        if (algorithm.endsWith("-sess", ignoreCase = true)) {
            ha1 = hash("$ha1:$nonce:$cnonce")
        }
        val ha2 = hash("$method:$uri")
        val nc = "00000001"

        val responseDigest = if (qop != null) {
            hash("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
        } else {
            hash("$ha1:$nonce:$ha2")
        }

        return buildString {
            append("Digest ")
            append("username=\"").append(username).append("\", ")
            append("realm=\"").append(realm).append("\", ")
            append("nonce=\"").append(nonce).append("\", ")
            append("uri=\"").append(uri).append("\", ")
            append("response=\"").append(responseDigest).append("\"")
            if (qop != null) {
                append(", qop=").append(qop)
                append(", nc=").append(nc)
                append(", cnonce=\"").append(cnonce).append("\"")
            }
            if (!opaque.isNullOrBlank()) {
                append(", opaque=\"").append(opaque).append("\"")
            }
            append(", algorithm=").append(algorithm)
        }
    }
}
