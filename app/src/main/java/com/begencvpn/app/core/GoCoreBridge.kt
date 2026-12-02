package com.begencvpn.app.core

import android.util.Base64
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.SubscriptionPayload
import com.begencvpn.app.data.model.TrafficSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Bridges Kotlin to the compiled Go `vpncore.aar` library (built with gomobile bind).
 * If `vpncore.aar` has not yet been built into `app/libs/`, link parsing, subscription
 * fetching, and latency probing gracefully use Kotlin fallbacks so the UI remains testable.
 */
object GoCoreBridge {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val vpncoreClass: Class<*>? by lazy {
        runCatching { Class.forName("vpncore.Vpncore") }.getOrNull()
    }

    val isNativeGoCoreLoaded: Boolean
        get() = vpncoreClass != null

    fun startTunnel(
        tunFd: Int,
        configJson: String,
        protector: (Int) -> Boolean,
        logger: (String, String) -> Unit
    ): Result<Unit> {
        val core = vpncoreClass
        if (core == null) {
            logger("WARN", "vpncore.aar not bundled yet; running Kotlin standby TUN loop. Run build_go_core script to enable Go engine.")
            return Result.success(Unit)
        }

        return runCatching {
            val protectorInterface = Class.forName("vpncore.SocketProtector")
            val loggerInterface = Class.forName("vpncore.LogHandler")

            val protectorProxy = Proxy.newProxyInstance(
                protectorInterface.classLoader,
                arrayOf(protectorInterface)
            ) { _, method, args ->
                if (method.name == "protect" && args != null && args.isNotEmpty()) {
                    protector((args[0] as Number).toInt())
                } else {
                    false
                }
            }

            val loggerProxy = Proxy.newProxyInstance(
                loggerInterface.classLoader,
                arrayOf(loggerInterface)
            ) { _, method, args ->
                if (method.name == "onLog" && args != null && args.size >= 2) {
                    logger(args[0]?.toString() ?: "INFO", args[1]?.toString() ?: "")
                }
                null
            }

            val startMethod = core.getMethod(
                "startTunnel",
                Int::class.javaPrimitiveType,
                String::class.java,
                protectorInterface,
                loggerInterface
            )
            startMethod.invoke(null, tunFd, configJson, protectorProxy, loggerProxy)
            Unit
        }
    }

    fun stopTunnel() {
        val core = vpncoreClass ?: return
        runCatching {
            core.getMethod("stopTunnel").invoke(null)
        }
    }

    fun getTrafficStats(): TrafficSnapshot? {
        val core = vpncoreClass ?: return null
        return runCatching {
            val statsObj = core.getMethod("getTrafficStats").invoke(null) ?: return null
            val cls = statsObj.javaClass
            TrafficSnapshot(
                txBytes = (cls.getMethod("getTxBytes").invoke(statsObj) as Number).toLong(),
                rxBytes = (cls.getMethod("getRxBytes").invoke(statsObj) as Number).toLong(),
                txSpeed = (cls.getMethod("getTxSpeed").invoke(statsObj) as Number).toLong(),
                rxSpeed = (cls.getMethod("getRxSpeed").invoke(statsObj) as Number).toLong(),
                activeConns = (cls.getMethod("getActiveConns").invoke(statsObj) as Number).toInt(),
                uptimeSec = (cls.getMethod("getUptimeSec").invoke(statsObj) as Number).toLong()
            )
        }.getOrNull()
    }

    suspend fun parseShareLink(rawLink: String): Result<ServerNode> = withContext(Dispatchers.IO) {
        val trimmed = rawLink.trim()
        val core = vpncoreClass
        if (core != null) {
            val goResult = runCatching {
                val method = core.getMethod("parseShareLink", String::class.java)
                val nodeJson = method.invoke(null, trimmed) as String
                json.decodeFromString<ServerNode>(nodeJson)
            }
            if (goResult.isSuccess) return@withContext goResult
        }
        runCatching { parseShareLinkFallback(trimmed) }
    }

    suspend fun fetchSubscription(url: String, customName: String = ""): Result<SubscriptionPayload> =
        withContext(Dispatchers.IO) {
            val cleaned = url.trim()
            val core = vpncoreClass
            if (core != null) {
                val goResult = runCatching {
                    val method = core.getMethod("fetchSubscription", String::class.java, String::class.java)
                    val payloadJson = method.invoke(null, cleaned, customName.trim()) as String
                    json.decodeFromString<SubscriptionPayload>(payloadJson)
                }
                if (goResult.isSuccess) return@withContext goResult
            }
            runCatching { fetchSubscriptionFallback(cleaned, customName.trim()) }
        }

    suspend fun measureLatency(host: String, port: Int, timeoutMs: Int = 2500): Long =
        withContext(Dispatchers.IO) {
            val core = vpncoreClass
            if (core != null) {
                val goPing = runCatching {
                    val method = core.getMethod(
                        "measureLatency",
                        String::class.java,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType
                    )
                    (method.invoke(null, host, port, timeoutMs) as Number).toLong()
                }.getOrNull()
                if (goPing != null) return@withContext goPing
            }

            runCatching {
                val start = System.currentTimeMillis()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }.getOrDefault(-1L)
        }

    // --- Kotlin Fallbacks (used if vpncore.aar has not been compiled yet) ---

    private fun fetchSubscriptionFallback(subUrl: String, customName: String): SubscriptionPayload {
        require(subUrl.isNotEmpty()) { "Subscription URL is empty" }
        val request = Request.Builder()
            .url(subUrl)
            .header("User-Agent", "Happ/2.3.1 (Android; Begenc VPN)")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val nodes = parseSubscriptionNodesFallback(body)

            var upload = 0L
            var download = 0L
            var total = 0L
            var expire = 0L
            response.header("Subscription-Userinfo")?.split(";")?.forEach { pair ->
                val kv = pair.trim().split("=", limit = 2)
                if (kv.size == 2) {
                    val v = kv[1].trim().toLongOrNull() ?: 0L
                    when (kv[0].trim().lowercase()) {
                        "upload" -> upload = v
                        "download" -> download = v
                        "total" -> total = v
                        "expire" -> expire = v
                    }
                }
            }

            val profileTitle = response.header("Profile-Title")?.let { rawTitle ->
                if (rawTitle.startsWith("base64:", ignoreCase = true)) {
                    decodeBase64(rawTitle.substring(7)).trim()
                } else {
                    rawTitle.trim()
                }
            }.orEmpty()

            val interval = response.header("Profile-Update-Interval")?.trim()?.toIntOrNull() ?: 12
            val supportUrl = response.header("Support-Url")?.trim().orEmpty()
            val resolvedName = customName.ifEmpty {
                profileTitle.ifEmpty {
                    runCatching { URI(subUrl).host }.getOrNull().orEmpty().ifEmpty { "Subscription" }
                }
            }

            return SubscriptionPayload(
                url = subUrl,
                name = resolvedName,
                uploadBytes = upload,
                downloadBytes = download,
                totalBytes = total,
                expireTimestamp = expire,
                updateIntervalHours = interval,
                supportUrl = supportUrl,
                nodes = nodes
            )
        }
    }

    private fun parseSubscriptionNodesFallback(body: String): List<ServerNode> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyList()
        val content = if (!trimmed.contains("://")) {
            runCatching { decodeBase64(trimmed) }.getOrDefault(trimmed)
        } else {
            trimmed
        }
        return content.replace("\r\n", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line -> runCatching { parseShareLinkFallback(line) }.getOrNull() }
    }

    private fun parseShareLinkFallback(raw: String): ServerNode {
        require(raw.isNotEmpty()) { "Empty share link" }
        val lower = raw.lowercase()
        return when {
            lower.startsWith("happ://") -> parseHappFallback(raw)
            lower.startsWith("vless://") -> parseStandardUriFallback("VLESS", raw)
            lower.startsWith("trojan://") -> parseStandardUriFallback("Trojan", raw)
            lower.startsWith("hysteria2://") || lower.startsWith("hy2://") ->
                parseStandardUriFallback("Hysteria2", raw)
            lower.startsWith("vmess://") -> parseVmessFallback(raw)
            lower.startsWith("ss://") -> parseShadowsocksFallback(raw)
            else -> {
                val decoded = runCatching { decodeBase64(raw) }.getOrNull().orEmpty()
                if (decoded.contains("://")) {
                    parseShareLinkFallback(decoded.trim())
                } else {
                    error("Unsupported link format")
                }
            }
        }
    }

    private fun parseHappFallback(raw: String): ServerNode {
        val payload = raw.substring("happ://".length).trim()
        if (payload.contains("://") && !payload.lowercase().startsWith("add/")) {
            require(!payload.lowercase().startsWith("http")) {
                "Use Subscriptions tab to import subscription URLs"
            }
            return parseShareLinkFallback(payload).copy(rawLink = raw)
        }
        if (payload.lowercase().startsWith("add/")) {
            val inner = URLDecoder.decode(payload.substring(4), "UTF-8")
            if (inner.contains("://")) {
                return parseShareLinkFallback(inner)
            }
        }
        val candidate = when {
            payload.lowercase().startsWith("crypt/") -> payload.substring(6)
            else -> payload
        }
        val decoded = runCatching { decodeBase64(candidate) }.getOrNull()
        if (!decoded.isNullOrBlank()) {
            if (decoded.contains("://")) {
                return parseShareLinkFallback(decoded.trim()).copy(rawLink = raw)
            }
            runCatching { json.decodeFromString<ServerNode>(decoded) }.getOrNull()?.let { node ->
                if (node.host.isNotBlank()) return node.copy(rawLink = raw)
            }
        }
        val uri = URI(raw)
        require(!uri.host.isNullOrBlank()) { "Invalid happ:// link" }
        val port = if (uri.port > 0) uri.port else 443
        val query = parseQuery(uri.rawQuery)
        return ServerNode(
            id = shortHash(raw),
            name = decodeUriComponent(uri.rawFragment).ifBlank { "Happ ${uri.host}:$port" },
            protocol = "Happ",
            host = uri.host,
            port = port,
            uuid = uri.userInfo.orEmpty(),
            security = query["security"] ?: "tls",
            network = query["type"] ?: "tcp",
            path = query["path"].orEmpty(),
            sni = query["sni"] ?: uri.host,
            alpn = query["alpn"].orEmpty(),
            rawLink = raw
        )
    }

    private fun parseStandardUriFallback(protocol: String, raw: String): ServerNode {
        val uri = URI(raw)
        val host = uri.host
        require(!host.isNullOrBlank()) { "Missing host" }
        val port = if (uri.port > 0) uri.port else 443
        val query = parseQuery(uri.rawQuery)
        val name = decodeUriComponent(uri.rawFragment).ifBlank { "$protocol $host:$port" }
        return ServerNode(
            id = shortHash(raw),
            name = name,
            protocol = protocol,
            host = host,
            port = port,
            uuid = uri.userInfo.orEmpty(),
            security = query["security"] ?: "tls",
            network = query["type"] ?: "tcp",
            path = query["path"] ?: query["serviceName"].orEmpty(),
            sni = query["sni"] ?: query["peer"] ?: host,
            alpn = query["alpn"].orEmpty(),
            fingerprint = query["fp"].orEmpty(),
            publicKey = query["pbk"].orEmpty(),
            shortId = query["sid"].orEmpty(),
            rawLink = raw
        )
    }

    private fun parseVmessFallback(raw: String): ServerNode {
        val decoded = decodeBase64(raw.substring("vmess://".length).trim())
        val map = json.decodeFromString<Map<String, kotlinx.serialization.json.JsonElement>>(decoded)
        fun str(k: String) = map[k]?.let {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.content
        }.orEmpty()
        val host = str("add")
        require(host.isNotBlank()) { "Missing VMess host" }
        val port = str("port").toIntOrNull() ?: 443
        val name = str("ps").ifBlank { "VMess $host:$port" }
        return ServerNode(
            id = shortHash(raw),
            name = name,
            protocol = "VMess",
            host = host,
            port = port,
            uuid = str("id"),
            security = str("tls").ifBlank { "none" },
            network = str("net").ifBlank { "tcp" },
            path = str("path"),
            sni = str("sni").ifBlank { str("host").ifBlank { host } },
            alpn = str("alpn"),
            fingerprint = str("fp"),
            rawLink = raw
        )
    }

    private fun parseShadowsocksFallback(raw: String): ServerNode {
        var body = raw.substring("ss://".length).trim()
        var name = ""
        val hashIdx = body.indexOf('#')
        if (hashIdx != -1) {
            name = decodeUriComponent(body.substring(hashIdx + 1))
            body = body.substring(0, hashIdx)
        }
        val qIdx = body.indexOf('?')
        if (qIdx != -1) body = body.substring(0, qIdx)

        val methodPass: String
        val hostPort: String
        val atIdx = body.lastIndexOf('@')
        if (atIdx != -1) {
            val userPart = body.substring(0, atIdx)
            hostPort = body.substring(atIdx + 1)
            val dec = runCatching { decodeBase64(userPart) }.getOrNull().orEmpty()
            methodPass = if (dec.contains(':')) dec else userPart
        } else {
            val dec = decodeBase64(body)
            val decAt = dec.lastIndexOf('@')
            require(decAt != -1) { "Invalid ss:// link" }
            methodPass = dec.substring(0, decAt)
            hostPort = dec.substring(decAt + 1)
        }
        val uri = URI("ss://$hostPort")
        val host = uri.host
        require(!host.isNullOrBlank()) { "Missing Shadowsocks host" }
        val port = if (uri.port > 0) uri.port else 8388
        return ServerNode(
            id = shortHash(raw),
            name = name.ifBlank { "SS $host:$port" },
            protocol = "Shadowsocks",
            host = host,
            port = port,
            uuid = methodPass,
            security = methodPass.substringBefore(':', ""),
            network = "tcp",
            rawLink = raw
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { part ->
            val kv = part.split("=", limit = 2)
            if (kv.size == 2) {
                decodeUriComponent(kv[0]) to decodeUriComponent(kv[1])
            } else null
        }.toMap()
    }

    private fun decodeUriComponent(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value).trim()
    }

    private fun decodeBase64(input: String): String {
        val normalized = input.trim().replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
