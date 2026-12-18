package com.openstation.launcher.music

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AesCtrProxyServer {
    companion object {
        private const val TAG = "YmAesProxy"
        private const val CHUNK_SIZE = 16384
        private const val READ_AHEAD_CHUNKS = 64 // ~1 MB read-ahead buffer
        private const val MAX_MIDSTREAM_RETRIES = 3
        private val EOF_DATA = ByteArray(0)
    }

    data class StreamTarget(
        val id: String,
        val upstreamUrl: String,
        val keyHex: String,
        val codec: String,
        val createdAt: Long = System.currentTimeMillis()
    )

    private class StreamChunk(val data: ByteArray, val len: Int) {
        val isEof: Boolean get() = len < 0
    }

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    @Volatile
    var port: Int = 0
        private set

    private val targets = ConcurrentHashMap<String, StreamTarget>()
    private val acceptExec: ExecutorService = Executors.newSingleThreadExecutor()
    private val clientExec: ExecutorService = Executors.newCachedThreadPool()

    @Synchronized
    fun start(): Int {
        if (running && port > 0) return port
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        port = ss.localPort
        running = true
        acceptExec.submit {
            while (running) {
                try {
                    val sock = ss.accept()
                    clientExec.submit { handleClient(sock) }
                } catch (t: Throwable) {
                    if (running) Log.w(TAG, "Accept error: ${t.message}")
                }
            }
        }
        Log.i(TAG, "Loopback stream proxy started on 127.0.0.1:$port")
        return port
    }

    @Synchronized
    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        port = 0
        targets.clear()
        acceptExec.shutdownNow()
        clientExec.shutdownNow()
    }

    fun registerStream(upstreamUrl: String, keyHex: String, codec: String): String {
        val p = start()
        if (targets.size > 10) {
            val oldest = targets.entries.sortedBy { it.value.createdAt }.take(targets.size - 6)
            for (e in oldest) targets.remove(e.key)
        }
        val id = UUID.randomUUID().toString().replace("-", "")
        targets[id] = StreamTarget(id, upstreamUrl, keyHex.trim(), codec.lowercase())
        val ext = when {
            codec.contains("flac-mp4") || codec.contains("-mp4") -> "mp4"
            codec.contains("flac") -> "flac"
            codec.contains("aac") -> "aac"
            else -> "mp3"
        }
        return "http://127.0.0.1:$p/stream/$id.$ext"
    }

    private fun mimeForCodec(codec: String): String = when {
        codec == "flac" -> "audio/flac"
        codec.contains("-mp4") -> "audio/mp4"
        codec.contains("aac") -> "audio/aac"
        else -> "audio/mpeg"
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        val len = clean.length / 2
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun buildCtrIv(blockIndex: Long): ByteArray {
        val iv = ByteArray(16)
        var v = blockIndex
        for (i in 15 downTo 0) {
            iv[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return iv
    }

    private fun openUpstreamConnection(
        upstreamUrl: String,
        method: String,
        rangeStart: Long?,
        rangeEnd: Long?
    ): HttpURLConnection {
        return (URL(upstreamUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (rangeStart != null) {
                val rangeStr = if (rangeEnd != null) "bytes=$rangeStart-$rangeEnd" else "bytes=$rangeStart-"
                setRequestProperty("Range", rangeStr)
            }
        }
    }

    private fun createCtrCipher(keyBytes: ByteArray?, blockIndex: Long): Cipher? {
        if (keyBytes == null) return null
        val iv = buildCtrIv(blockIndex)
        return Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        }
    }

    private fun handleClient(sock: Socket) {
        sock.soTimeout = 25_000
        val aborted = AtomicBoolean(false)
        val activeConn = AtomicReference<HttpURLConnection?>(null)
        try {
            val ins = BufferedInputStream(sock.getInputStream())
            val out = BufferedOutputStream(sock.getOutputStream(), CHUNK_SIZE)
            val reqLine = readAsciiLine(ins) ?: return
            val parts = reqLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore("?")

            var rangeHeader: String? = null
            while (true) {
                val line = readAsciiLine(ins) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val k = line.substring(0, colon).trim().lowercase()
                    val v = line.substring(colon + 1).trim()
                    if (k == "range") rangeHeader = v
                }
            }

            if (method != "GET" && method != "HEAD") {
                out.write("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val token = rawPath.substringAfterLast("/").substringBefore(".")
            val target = targets[token]
            if (target == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            var reqStart = 0L
            var reqEnd: Long? = null
            var hasRange = false
            if (!rangeHeader.isNullOrBlank() && rangeHeader.lowercase().startsWith("bytes=")) {
                val spec = rangeHeader.substringAfter("=").substringBefore(",").trim()
                val dash = spec.indexOf('-')
                if (dash > 0) {
                    reqStart = spec.substring(0, dash).toLongOrNull() ?: 0L
                    reqEnd = spec.substring(dash + 1).toLongOrNull()
                    hasRange = true
                }
            }
            if (hasRange && reqEnd != null && reqEnd < reqStart) {
                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val skipWithinBlock = (reqStart % 16L).toInt()
            val alignedStart = reqStart - skipWithinBlock

            val initialRangeStart = if (hasRange || alignedStart > 0L) alignedStart else null
            val initialConn = openUpstreamConnection(target.upstreamUrl, method, initialRangeStart, reqEnd)
            activeConn.set(initialConn)

            val code = initialConn.responseCode
            if (code >= 400) {
                out.write("HTTP/1.1 $code Upstream Error\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val upLen = initialConn.contentLengthLong
            val upRange = initialConn.getHeaderField("Content-Range")
            var totalSize: Long = -1L
            if (!upRange.isNullOrBlank() && upRange.contains("/")) {
                totalSize = upRange.substringAfter("/").trim().toLongOrNull() ?: -1L
            } else if (code == 200 && upLen > 0L) {
                totalSize = upLen
            }

            if (hasRange && code == 206) {
                val actualStart = upRange?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()
                if (actualStart != alignedStart) {
                    out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    out.flush()
                    return
                }
            }
            if (hasRange && code == 200 && totalSize <= 0L) {
                out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }
            if (hasRange && totalSize > 0L && reqStart >= totalSize) {
                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\nContent-Length: 0\r\n\r\n".toByteArray())
                out.flush()
                return
            }

            val responseLen: Long = when {
                hasRange && code == 200 && totalSize > 0L ->
                    ((reqEnd ?: (totalSize - 1L)).coerceAtMost(totalSize - 1L) - reqStart + 1L).coerceAtLeast(0L)
                upLen > 0L -> (upLen - skipWithinBlock).coerceAtLeast(0L)
                totalSize > 0L && hasRange -> {
                    val endActual = reqEnd?.coerceAtMost(totalSize - 1L) ?: (totalSize - 1L)
                    (endActual - reqStart + 1L).coerceAtLeast(0L)
                }
                else -> -1L
            }

            val mime = mimeForCodec(target.codec)
            val hdr = StringBuilder()
            if (hasRange && (code == 206 || totalSize > 0L)) {
                hdr.append("HTTP/1.1 206 Partial Content\r\n")
                val endByte = when {
                    responseLen >= 0L -> reqStart + responseLen - 1L
                    reqEnd != null -> reqEnd
                    totalSize > 0L -> totalSize - 1L
                    upLen > 0L -> alignedStart + upLen - 1L
                    else -> -1L
                }
                if (endByte >= reqStart) {
                    val totalPart = if (totalSize > 0L) totalSize.toString() else "*"
                    hdr.append("Content-Range: bytes $reqStart-$endByte/$totalPart\r\n")
                }
            } else {
                hdr.append("HTTP/1.1 200 OK\r\n")
            }
            hdr.append("Content-Type: $mime\r\n")
            hdr.append("Accept-Ranges: bytes\r\n")
            if (responseLen >= 0L) {
                hdr.append("Content-Length: $responseLen\r\n")
            }
            hdr.append("Connection: close\r\n\r\n")
            out.write(hdr.toString().toByteArray(Charsets.US_ASCII))
            out.flush()

            if (method == "HEAD") return

            val keyBytes = if (target.keyHex.length == 32) hexToBytes(target.keyHex) else null
            val queue = LinkedBlockingQueue<StreamChunk>(READ_AHEAD_CHUNKS)
            val freePool = ArrayBlockingQueue<ByteArray>(READ_AHEAD_CHUNKS + 2)
            val eofChunk = StreamChunk(EOF_DATA, -1)

            fun enqueueChunk(src: ByteArray, offset: Int, len: Int): Boolean {
                if (len <= 0) return true
                val poolBuf = freePool.poll()?.takeIf { it.size >= len } ?: ByteArray(CHUNK_SIZE.coerceAtLeast(len))
                System.arraycopy(src, offset, poolBuf, 0, len)
                val chunk = StreamChunk(poolBuf, len)
                while (running && !aborted.get()) {
                    if (queue.offer(chunk, 200, TimeUnit.MILLISECONDS)) return true
                }
                return false
            }

            val producerFuture = clientExec.submit {
                val readBuf = ByteArray(CHUNK_SIZE)
                val decBuf = ByteArray(CHUNK_SIZE)
                var conn: HttpURLConnection? = initialConn
                var curCode = code
                var curAlignedStart = alignedStart
                var toDiscard = skipWithinBlock
                var delivered = 0L
                val expectedLen = if (responseLen >= 0L) responseLen else -1L
                var remaining = if (expectedLen >= 0L) expectedLen else Long.MAX_VALUE
                var retries = 0

                try {
                    while (running && !aborted.get() && remaining > 0L) {
                        val c = conn ?: break
                        val upStream = c.inputStream
                        val cipher = createCtrCipher(keyBytes, curAlignedStart / 16L)
                        var streamFinishedCleanly = false
                        var needRetry = false

                        try {
                            // Some servers ignore Range and return 200 with full object: discard encrypted prefix.
                            var encryptedPrefix = if (curCode == 200 && curAlignedStart > 0L) curAlignedStart else 0L
                            while (encryptedPrefix > 0L && running && !aborted.get()) {
                                val skipRead = upStream.read(readBuf, 0, minOf(readBuf.size.toLong(), encryptedPrefix).toInt())
                                if (skipRead <= 0) {
                                    throw IOException("Upstream EOF while skipping prefix")
                                }
                                encryptedPrefix -= skipRead
                            }

                            while (running && !aborted.get() && remaining > 0L) {
                                val n = upStream.read(readBuf)
                                if (n < 0) {
                                    if (expectedLen >= 0L) {
                                        throw IOException("Premature EOF ($remaining bytes left)")
                                    }
                                    streamFinishedCleanly = true
                                    break
                                }
                                if (n == 0) continue

                                val plainSrc: ByteArray
                                val plainLen: Int
                                if (cipher != null) {
                                    plainLen = cipher.update(readBuf, 0, n, decBuf, 0)
                                    plainSrc = decBuf
                                } else {
                                    plainSrc = readBuf
                                    plainLen = n
                                }

                                if (plainLen > 0) {
                                    if (toDiscard >= plainLen) {
                                        toDiscard -= plainLen
                                    } else {
                                        val startOff = toDiscard
                                        toDiscard = 0
                                        val avail = plainLen - startOff
                                        val take = minOf(avail.toLong(), remaining).toInt()
                                        if (!enqueueChunk(plainSrc, startOff, take)) break
                                        remaining -= take
                                        delivered += take
                                    }
                                }
                            }

                            if (running && !aborted.get() && cipher != null && remaining > 0L && streamFinishedCleanly) {
                                val fin = cipher.doFinal()
                                if (fin != null && fin.isNotEmpty()) {
                                    if (toDiscard < fin.size) {
                                        val take = minOf((fin.size - toDiscard).toLong(), remaining).toInt()
                                        if (enqueueChunk(fin, toDiscard, take)) {
                                            remaining -= take
                                            delivered += take
                                        }
                                    }
                                }
                            }

                            if (remaining <= 0L || streamFinishedCleanly) {
                                break
                            }
                        } catch (ioe: IOException) {
                            if (!running || aborted.get()) break
                            if (retries >= MAX_MIDSTREAM_RETRIES) {
                                Log.w(TAG, "Upstream stream failed after $retries retries: ${ioe.message}")
                                break
                            }
                            retries++
                            needRetry = true
                            Log.i(TAG, "Retrying upstream stream (attempt $retries/$MAX_MIDSTREAM_RETRIES at offset ${reqStart + delivered}): ${ioe.message}")
                        } finally {
                            try { upStream.close() } catch (_: Throwable) {}
                            try { c.disconnect() } catch (_: Throwable) {}
                            if (activeConn.get() === c) activeConn.compareAndSet(c, null)
                            conn = null
                        }

                        if (!needRetry || !running || aborted.get()) break
                        try {
                            Thread.sleep(150L * retries)
                        } catch (_: InterruptedException) {
                            break
                        }
                        if (!running || aborted.get()) break

                        val nextOffset = reqStart + delivered
                        val nextSkip = (nextOffset % 16L).toInt()
                        val nextAligned = nextOffset - nextSkip
                        val retryEnd = reqEnd ?: if (totalSize > 0L) totalSize - 1L else null
                        val nextConn = openUpstreamConnection(target.upstreamUrl, "GET", nextAligned, retryEnd)
                        activeConn.set(nextConn)
                        val nextCode = nextConn.responseCode
                        if (nextCode >= 400) {
                            try { nextConn.disconnect() } catch (_: Throwable) {}
                            activeConn.compareAndSet(nextConn, null)
                            Log.w(TAG, "Upstream retry HTTP $nextCode at offset $nextAligned")
                            break
                        }
                        if (nextCode == 206) {
                            val cr = nextConn.getHeaderField("Content-Range")
                            val actual = cr?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()
                            if (actual != nextAligned) {
                                try { nextConn.disconnect() } catch (_: Throwable) {}
                                activeConn.compareAndSet(nextConn, null)
                                break
                            }
                        }
                        conn = nextConn
                        curCode = nextCode
                        curAlignedStart = nextAligned
                        toDiscard = nextSkip
                    }
                } catch (t: Throwable) {
                    if (running && !aborted.get()) {
                        Log.w(TAG, "Proxy producer error: ${t.message}")
                    }
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) {}
                    activeConn.getAndSet(null)?.let {
                        try { it.disconnect() } catch (_: Throwable) {}
                    }
                    queue.offer(eofChunk)
                }
            }

            try {
                var firstChunk = true
                while (running && !aborted.get()) {
                    val chunk = queue.poll(25, TimeUnit.SECONDS) ?: break
                    if (chunk.isEof) break
                    out.write(chunk.data, 0, chunk.len)
                    if (chunk.data.size == CHUNK_SIZE) {
                        freePool.offer(chunk.data)
                    }
                    if (firstChunk || queue.isEmpty()) {
                        out.flush()
                        firstChunk = false
                    }
                }
                out.flush()
            } finally {
                aborted.set(true)
                queue.clear()
                activeConn.getAndSet(null)?.let {
                    try { it.disconnect() } catch (_: Throwable) {}
                }
                producerFuture.cancel(true)
            }
        } catch (_: Throwable) {
            // Client aborted or closed early (normal on seek/skip)
        } finally {
            aborted.set(true)
            activeConn.getAndSet(null)?.let {
                try { it.disconnect() } catch (_: Throwable) {}
            }
            try { sock.close() } catch (_: Throwable) {}
        }
    }

    private fun readAsciiLine(ins: InputStream): String? {
        val sb = StringBuilder()
        var b = ins.read()
        if (b < 0) return null
        while (b >= 0) {
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            b = ins.read()
        }
        return sb.toString()
    }
}
