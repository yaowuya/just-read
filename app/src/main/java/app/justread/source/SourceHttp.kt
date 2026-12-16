package app.justread.source

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/** Why one source request could not be completed. */
class SourceTransportException(
    val kind: Kind,
    message: String,
    val status: Int? = null,
) : IllegalStateException(message) {
    enum class Kind {
        INVALID_URL,
        ORIGIN_DENIED,
        TIMEOUT,
        CANCELLED,
        REDIRECT,
        HTTP_STATUS,
        TOO_LARGE,
        INVALID_ENCODING,
        NETWORK,
        OFFLINE,
        INVALID_REQUEST,
        UNSUPPORTED,
    }

    /** Whether trying the same request once more can reasonably succeed. */
    val transient: Boolean
        get() = kind == Kind.TIMEOUT || kind == Kind.NETWORK || kind == Kind.OFFLINE
}

/** One completed source response, with the address it finally came from. */
data class SourceResponse(
    val requestUrl: String,
    val finalUrl: String,
    val method: String,
    val status: Int,
    val contentType: String,
    val mediaType: String,
    val bytes: ByteArray,
    val text: String,
    val elapsedMs: Long,
    val redirects: List<String> = emptyList(),
)

/**
 * Bounded HTTP client for one declared book-source origin.
 *
 * Every hop, including redirects, must stay on the source's own origin and on a public
 * address. TLS is validated by the platform defaults; cookies are neither stored nor replayed.
 * Timeouts, cancellation and the size cap cover the response body, not only the headers.
 */
class SourceHttp(
    private val timeoutMs: Int = 15_000,
    private val maxBytes: Int = 2 * 1024 * 1024,
    private val maxRedirects: Int = 4,
    private val allowPrivateAddresses: Boolean = false,
) {
    private val nextAllowed = ConcurrentHashMap<String, Long>()

    fun get(url: String, sourceUrl: String, paceMs: Long = 0): String =
        execute(SourceRequest(url), sourceUrl, paceMs).text

    /**
     * 把响应体直接写入 [target]，供大书源包导入使用。来源、重定向、公网地址、
     * 总耗时和响应大小仍按同一套规则检查；失败时删除写了一半的文件。
     */
    fun download(
        url: String,
        sourceUrl: String,
        target: File,
        cancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
    ): Long {
        val origin = RuleEngine.origin(sourceUrl)
            ?: throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源地址无效。")
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var current = url
        var cancelledByCaller = false
        try {
            for (hop in 0..maxRedirects) {
                checkCancelled(cancelled)
                if (RuleEngine.origin(current) != origin) {
                    throw SourceTransportException(SourceTransportException.Kind.ORIGIN_DENIED, "请求离开了书源声明的站点，已拒绝。")
                }
                val host = RuleEngine.hostOf(current)
                    ?: throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源请求地址无效。")
                if (!allowPrivateAddresses && !NetworkAddressPolicy.isPublicHost(host)) {
                    throw SourceTransportException(SourceTransportException.Kind.ORIGIN_DENIED, "书源不能访问本机或私有网络地址。")
                }
                val opened = open(current, "GET", emptyMap(), null, deadline)
                try {
                    if (opened.status in REDIRECT_STATUSES) {
                        val location = opened.location
                        if (location.isNullOrBlank() || hop == maxRedirects) {
                            throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "书源重定向无效或次数过多。")
                        }
                        val next = RuleEngine.absUrl(current, location)
                            ?: throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "重定向地址无效。")
                        if (current.startsWith("https://", ignoreCase = true) && !next.startsWith("https://", ignoreCase = true)) {
                            throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "书源重定向不能从 HTTPS 降级到 HTTP。")
                        }
                        current = next
                        continue
                    }
                    if (opened.status !in 200..299) {
                        throw SourceTransportException(
                            SourceTransportException.Kind.HTTP_STATUS,
                            "书源返回 HTTP ${opened.status}。",
                            opened.status,
                        )
                    }
                    return writeBody(opened.connection, target, cancelled, deadline)
                } finally {
                    opened.connection.disconnect()
                }
            }
            throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "书源重定向无效或次数过多。")
        } catch (failure: SourceTransportException) {
            cancelledByCaller = failure.kind == SourceTransportException.Kind.CANCELLED
            throw failure
        } finally {
            if (cancelledByCaller && Thread.currentThread().isInterrupted) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun writeBody(
        connection: HttpURLConnection,
        target: File,
        cancelled: () -> Boolean,
        deadline: Long,
    ): Long {
        if (connection.contentLengthLong > maxBytes) {
            throw SourceTransportException(SourceTransportException.Kind.TOO_LARGE, tooLargeMessage())
        }
        var total = 0L
        try {
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { output ->
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled(cancelled)
                        if (System.nanoTime() > deadline) {
                            throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
                        }
                        val read = input.read(chunk)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            throw SourceTransportException(SourceTransportException.Kind.TOO_LARGE, tooLargeMessage())
                        }
                        output.write(chunk, 0, read)
                    }
                }
            }
            return total
        } catch (failure: SourceTransportException) {
            target.delete()
            throw failure
        } catch (_: SocketTimeoutException) {
            target.delete()
            throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
        } catch (_: InterruptedIOException) {
            target.delete()
            throw SourceTransportException(SourceTransportException.Kind.CANCELLED, "书源请求已取消。")
        } catch (_: IOException) {
            target.delete()
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "无法写入书源文件。")
        }
    }

    fun execute(
        request: SourceRequest,
        sourceUrl: String,
        paceMs: Long = 0,
        cancelled: () -> Boolean = { Thread.currentThread().isInterrupted },
        decodeText: Boolean = true,
    ): SourceResponse {
        val origin = RuleEngine.origin(sourceUrl)
            ?: throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源地址无效。")
        awaitTurn(origin, paceMs, cancelled)
        val started = System.nanoTime()
        val deadline = started + timeoutMs * 1_000_000L
        var current = request.url
        var method = request.method.uppercase()
        var headers = request.headers
        var body = request.body
        val redirects = mutableListOf<String>()
        var cancelledByCaller = false
        try {
            for (hop in 0..maxRedirects) {
                checkCancelled(cancelled)
                if (RuleEngine.origin(current) != origin) {
                    throw SourceTransportException(
                        SourceTransportException.Kind.ORIGIN_DENIED,
                        "请求离开了书源声明的站点，已拒绝。",
                    )
                }
                val host = RuleEngine.hostOf(current)
                    ?: throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源请求地址无效。")
                if (!allowPrivateAddresses && !NetworkAddressPolicy.isPublicHost(host)) {
                    throw SourceTransportException(
                        SourceTransportException.Kind.ORIGIN_DENIED,
                        "书源不能访问本机或私有网络地址。",
                    )
                }
                val opened = open(current, method, headers, body, deadline)
                try {
                    if (opened.status in REDIRECT_STATUSES) {
                        val location = opened.location
                        if (location.isNullOrBlank() || hop == maxRedirects) {
                            throw SourceTransportException(
                                SourceTransportException.Kind.REDIRECT,
                                "书源重定向无效或次数过多。",
                            )
                        }
                        val next = RuleEngine.absUrl(current, location)
                            ?: throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "重定向地址无效。")
                        if (current.startsWith("https://", ignoreCase = true) && !next.startsWith("https://", ignoreCase = true)) {
                            throw SourceTransportException(
                                SourceTransportException.Kind.REDIRECT,
                                "书源重定向不能从 HTTPS 降级到 HTTP。",
                            )
                        }
                        if (method != "GET" && method != "HEAD" && opened.status in setOf(301, 302, 303)) {
                            method = "GET"
                            body = null
                            headers = headers.filterKeys { it !in ENTITY_HEADERS }
                        }
                        redirects.add(next)
                        current = next
                        continue
                    }
                    if (opened.status !in 200..299) {
                        throw SourceTransportException(
                            SourceTransportException.Kind.HTTP_STATUS,
                            "书源返回 HTTP ${opened.status}。",
                            opened.status,
                        )
                    }
                    val bytes = readBody(opened.connection, cancelled, deadline)
                    val contentType = opened.contentType.orEmpty()
                    val text = if (decodeText) SourceCharset.decode(bytes, contentType) else ""
                    return SourceResponse(
                        requestUrl = request.url,
                        finalUrl = current,
                        method = request.method.uppercase(),
                        status = opened.status,
                        contentType = contentType,
                        mediaType = contentType.substringBefore(';').trim().lowercase(),
                        bytes = bytes,
                        text = text,
                        elapsedMs = (System.nanoTime() - started) / 1_000_000L,
                        redirects = redirects,
                    )
                } finally {
                    opened.connection.disconnect()
                }
            }
            throw SourceTransportException(SourceTransportException.Kind.REDIRECT, "书源重定向无效或次数过多。")
        } catch (error: SourceTransportException) {
            cancelledByCaller = error.kind == SourceTransportException.Kind.CANCELLED
            throw error
        } finally {
            if (cancelledByCaller && Thread.currentThread().isInterrupted) {
                // Keep the interrupt visible to the coroutine that owns this thread.
                Thread.currentThread().interrupt()
            }
        }
    }

    private class Opened(
        val connection: HttpURLConnection,
        val status: Int,
        val contentType: String?,
        val location: String?,
    )

    private fun open(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: ByteArray?,
        deadline: Long,
    ): Opened {
        val connection = try {
            URI(url).toURL().openConnection() as HttpURLConnection
        } catch (_: Exception) {
            throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源请求地址无效。")
        }
        var succeeded = false
        try {
            if (System.nanoTime() > deadline) {
                throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
            }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = method
            connection.setRequestProperty("Accept", DEFAULT_ACCEPT)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null && method != "GET" && method != "HEAD") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            succeeded = true
            return Opened(connection, status, connection.contentType, connection.getHeaderField("Location"))
        } catch (error: SocketTimeoutException) {
            throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
        } catch (error: InterruptedIOException) {
            throw SourceTransportException(SourceTransportException.Kind.CANCELLED, "书源请求已取消。")
        } catch (error: UnknownHostException) {
            throw SourceTransportException(SourceTransportException.Kind.OFFLINE, "当前网络无法到达书源。")
        } catch (error: ConnectException) {
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "无法连接书源。")
        } catch (error: NoRouteToHostException) {
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "无法连接书源。")
        } catch (error: SSLException) {
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "书源证书校验失败。")
        } catch (error: IOException) {
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "无法连接书源。")
        } finally {
            if (!succeeded) connection.disconnect()
        }
    }

    private fun readBody(connection: HttpURLConnection, cancelled: () -> Boolean, deadline: Long): ByteArray {
        if (connection.contentLengthLong > maxBytes) {
            throw SourceTransportException(SourceTransportException.Kind.TOO_LARGE, tooLargeMessage())
        }
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0
        try {
            val stream = connection.inputStream
            while (true) {
                checkCancelled(cancelled)
                if (System.nanoTime() > deadline) {
                    throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
                }
                val read = stream.read(chunk)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw SourceTransportException(SourceTransportException.Kind.TOO_LARGE, tooLargeMessage())
                }
                buffer.write(chunk, 0, read)
            }
        } catch (error: SourceTransportException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw SourceTransportException(SourceTransportException.Kind.TIMEOUT, "书源请求超时。")
        } catch (error: InterruptedIOException) {
            throw SourceTransportException(SourceTransportException.Kind.CANCELLED, "书源请求已取消。")
        } catch (error: IOException) {
            throw SourceTransportException(SourceTransportException.Kind.NETWORK, "读取书源响应失败。")
        }
        return buffer.toByteArray()
    }

    private fun tooLargeMessage(): String = "书源响应超过 ${maxBytes / (1024 * 1024)} MiB，已中止。"

    private fun checkCancelled(cancelled: () -> Boolean) {
        if (cancelled()) {
            throw SourceTransportException(SourceTransportException.Kind.CANCELLED, "书源请求已取消。")
        }
    }

    private fun awaitTurn(origin: String, paceMs: Long, cancelled: () -> Boolean) {
        if (paceMs <= 0) return
        val now = System.currentTimeMillis()
        val wait = synchronized(nextAllowed) {
            val due = nextAllowed[origin] ?: 0L
            nextAllowed[origin] = maxOf(now, due) + paceMs
            due - now
        }
        var remaining = wait.coerceAtMost(MAX_PACE_WAIT_MS)
        while (remaining > 0) {
            checkCancelled(cancelled)
            val slice = minOf(remaining, 100L)
            try {
                Thread.sleep(slice)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw SourceTransportException(SourceTransportException.Kind.CANCELLED, "书源请求已取消。")
            }
            remaining -= slice
        }
    }

    companion object {
        const val DEFAULT_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val MAX_PACE_WAIT_MS = 5_000L
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private val ENTITY_HEADERS = setOf("content-length", "content-type", "transfer-encoding")
    }
}
