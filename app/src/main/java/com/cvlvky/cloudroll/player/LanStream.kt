package com.cvlvky.cloudroll.player

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.cvlvky.cloudroll.tg.TdDataSource
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.tdFileUri
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A tiny web server on the phone that hands one Telegram video to a TV on the same Wi-Fi (for
 * Cast). The TV asks for parts of the file; each part is read through TDLib while it downloads,
 * the same way the phone's own player streams. Only the video being cast is served, at an address
 * with a random secret in it, and the server stops when casting ends.
 */
@OptIn(UnstableApi::class)
object LanStream {
    private const val TAG = "LanStream"

    private data class Served(val token: String, val fileId: Int, val size: Long, val mime: String)

    @Volatile
    private var served: Served? = null
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null

    /** The address a TV can play [m] from, or null when the phone has no local network address. */
    @Synchronized
    fun serve(ctx: Context, m: TgMedia): String? {
        val ip = localAddress(ctx) ?: return null
        val s = server?.takeIf { !it.isClosed } ?: start() ?: return null
        val token = newToken()
        served = Served(token, m.file.id, m.size, castMime(m))
        val name = URLEncoder.encode(m.fileName.ifBlank { "video.mp4" }, "UTF-8").replace("+", "%20")
        return "http://$ip:${s.localPort}/$token/$name"
    }

    @Synchronized
    fun stop() {
        served = null
        runCatching { server?.close() }
        server = null
        pool?.shutdownNow()
        pool = null
    }

    private fun start(): ServerSocket? = try {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(0))
        server = s
        val p = Executors.newCachedThreadPool()
        pool = p
        p.execute { acceptLoop(s, p) }
        s
    } catch (e: IOException) {
        Log.w(TAG, "Could not start", e)
        null
    }

    private fun acceptLoop(s: ServerSocket, p: ExecutorService) {
        while (!s.isClosed) {
            val socket = try {
                s.accept()
            } catch (e: IOException) {
                break
            }
            try {
                p.execute { handle(socket) }
            } catch (e: Exception) {
                runCatching { socket.close() }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { sock ->
            try {
                sock.soTimeout = 30_000
                val input = sock.getInputStream()
                val requestLine = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val l = readLine(input) ?: break
                    if (l.isEmpty()) break
                    val colon = l.indexOf(':')
                    if (colon > 0) headers[l.substring(0, colon).trim().lowercase()] = l.substring(colon + 1).trim()
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0).orEmpty()
                val path = parts.getOrNull(1).orEmpty()
                val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
                val now = served
                val token = path.trimStart('/').substringBefore('/')
                if (now == null || token != now.token || (method != "GET" && method != "HEAD")) {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
                val size = now.size
                val range = parseRange(headers["range"], size)
                if (range == INVALID) {
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
                val from = range?.first ?: 0L
                val to = range?.last ?: (size - 1)
                val length = to - from + 1
                val head = buildString {
                    append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ${now.mime}\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: $length\r\n")
                    if (range != null) append("Content-Range: bytes $from-$to/$size\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(head.toByteArray())
                if (method == "HEAD") {
                    out.flush()
                    return
                }
                send(now.fileId, from, length, out)
                out.flush()
            } catch (e: IOException) {
                // The TV stopped reading (seeking, or casting ended).
            } catch (e: Exception) {
                Log.w(TAG, "Request failed", e)
            }
        }
    }

    /** Copies [length] bytes of the Telegram file from [from] to [out], downloading as it goes. */
    private fun send(fileId: Int, from: Long, length: Long, out: java.io.OutputStream) {
        val ds = TdDataSource()
        try {
            ds.open(DataSpec.Builder().setUri(tdFileUri(fileId)).setPosition(from).setLength(length).build())
            val buf = ByteArray(64 * 1024)
            var left = length
            while (left > 0) {
                val n = ds.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
                left -= n
            }
        } finally {
            runCatching { ds.close() }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8_192) return null
            sb.append(b.toChar())
        }
    }

    /** Marks a Range header that can't be answered (416). */
    val INVALID = LongRange(-1, -2)

    /**
     * The bytes a Range header asks for ("bytes=100-", "bytes=100-199", "bytes=-500"), within a file
     * of [size] bytes: null for the whole file, [INVALID] when it can't be served.
     */
    fun parseRange(header: String?, size: Long): LongRange? {
        if (header.isNullOrBlank()) return null
        val spec = header.trim()
        if (!spec.startsWith("bytes=", ignoreCase = true)) return null
        // Only the first range of a list is answered; TVs ask for one at a time.
        val first = spec.substring(6).split(',').first().trim()
        val dash = first.indexOf('-')
        if (dash < 0 || size <= 0) return INVALID
        val a = first.substring(0, dash).trim()
        val b = first.substring(dash + 1).trim()
        return when {
            a.isEmpty() -> {
                val suffix = b.toLongOrNull() ?: return INVALID
                if (suffix <= 0) INVALID else LongRange(maxOf(0L, size - suffix), size - 1)
            }
            else -> {
                val start = a.toLongOrNull() ?: return INVALID
                if (start >= size) return INVALID
                val end = if (b.isEmpty()) size - 1 else (b.toLongOrNull() ?: return INVALID).coerceAtMost(size - 1)
                if (end < start) INVALID else LongRange(start, end)
            }
        }
    }

    /** The type a TV understands best for this file. */
    fun castMime(m: TgMedia): String {
        val ext = m.fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext == "mkv" || m.mime == "video/x-matroska" -> "video/x-matroska"
            ext == "webm" || m.mime == "video/webm" -> "video/webm"
            m.mime.startsWith("video/") -> m.mime
            else -> "video/mp4"
        }
    }

    private fun newToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** The phone's address on its local network (Wi-Fi or Ethernet), IPv4. */
    private fun localAddress(ctx: Context): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val nets = listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()
        for (n in nets.distinct()) {
            val lp = cm.getLinkProperties(n) ?: continue
            val v4 = lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
            if (v4 != null) return v4.hostAddress
        }
        return null
    }
}
