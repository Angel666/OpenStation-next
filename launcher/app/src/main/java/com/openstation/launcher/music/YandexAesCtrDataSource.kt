package com.openstation.launcher.music

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * In-process Media3 [DataSource] that streams Yandex Music audio over HTTP(S),
 * decrypting AES-128-CTR (`encraw`) on-the-fly without a loopback TCP proxy hop.
 * Supports arbitrary byte-range seeking (16-byte AES block alignment) and
 * mid-stream HTTP Range reconnects.
 */
@OptIn(UnstableApi::class)
class YandexAesCtrDataSource(
    keyHex: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
    private val maxMidstreamRetries: Int = 3
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val keyHex: String,
        private val connectTimeoutMs: Int = 10_000,
        private val readTimeoutMs: Int = 20_000,
        private val maxMidstreamRetries: Int = 3
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            YandexAesCtrDataSource(keyHex, connectTimeoutMs, readTimeoutMs, maxMidstreamRetries)
    }

    companion object {
        private const val TAG = "YmAesDataSource"
        private const val CHUNK_SIZE = 16 * 1024
        private const val SLOW_READ_WARN_MS = 450L

        internal fun hexToBytes(hex: String): ByteArray? {
            val clean = hex.trim()
            if (clean.length != 32) return null
            val out = ByteArray(16)
            for (i in 0 until 16) {
                out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }

        internal fun buildCtrIv(blockIndex: Long): ByteArray {
            val iv = ByteArray(16)
            var v = blockIndex
            for (i in 15 downTo 0) {
                iv[i] = (v and 0xFFL).toByte()
                v = v ushr 8
            }
            return iv
        }
    }

    private val keyBytes: ByteArray? = hexToBytes(keyHex)
    private var currentUri: Uri? = null
    private var currentUrl: String? = null
    private var conn: HttpURLConnection? = null
    private var inputStream: InputStream? = null
    private var cipher: Cipher? = null
    private var opened = false
    private var notifyTransferListeners = false

    private var reqStart = 0L
    private var reqEnd: Long? = null
    private var totalSize = -1L
    private var expectedLen = -1L
    private var bytesRemaining = Long.MAX_VALUE
    private var bytesDelivered = 0L
    private var toDiscard = 0
    private var retries = 0

    private val readScratch = ByteArray(CHUNK_SIZE)
    private var plainScratch = ByteArray(CHUNK_SIZE + 32)
    private var plainPos = 0
    private var plainEnd = 0
    private var upstreamEof = false

    override fun getUri(): Uri? = currentUri

    override fun open(dataSpec: DataSpec): Long {
        currentUri = dataSpec.uri
        notifyTransferListeners = true
        transferInitializing(dataSpec)
        val len = openUrlInternal(dataSpec.uri.toString(), dataSpec.position, dataSpec.length)
        transferStarted(dataSpec)
        return len
    }

    @VisibleForTesting
    internal fun openUrl(
        url: String,
        position: Long = 0L,
        length: Long = C.LENGTH_UNSET.toLong()
    ): Long {
        currentUri = null
        notifyTransferListeners = false
        return openUrlInternal(url, position, length)
    }

    private fun openUrlInternal(url: String, position: Long, length: Long): Long {
        currentUrl = url
        reqStart = position.coerceAtLeast(0L)
        reqEnd = if (length != C.LENGTH_UNSET.toLong() && length > 0L) {
            reqStart + length - 1L
        } else {
            null
        }
        val hasRange = reqStart > 0L || reqEnd != null
        val skipWithinBlock = (reqStart % 16L).toInt()
        val alignedStart = reqStart - skipWithinBlock

        retries = 0
        bytesDelivered = 0L
        plainPos = 0
        plainEnd = 0
        upstreamEof = false

        val initialRangeStart = if (hasRange || alignedStart > 0L) alignedStart else null
        val initialConn = openConnection(url, initialRangeStart, reqEnd)
        conn = initialConn

        val code: Int
        try {
            code = initialConn.responseCode
        } catch (ioe: IOException) {
            closeConnectionQuietly()
            throw ioe
        }
        if (code >= 400) {
            closeConnectionQuietly()
            throw IOException("Upstream HTTP $code for ${URL(url).host}")
        }

        val upLen = initialConn.contentLengthLong
        val upRange = initialConn.getHeaderField("Content-Range")
        totalSize = -1L
        if (!upRange.isNullOrBlank() && upRange.contains("/")) {
            totalSize = upRange.substringAfter("/").trim().toLongOrNull() ?: -1L
        } else if (code == 200 && upLen > 0L) {
            totalSize = upLen
        }

        if (hasRange && code == 206) {
            val actualStart = upRange?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()
            if (actualStart != alignedStart) {
                closeConnectionQuietly()
                throw IOException("Unexpected Content-Range start $actualStart (expected $alignedStart)")
            }
        }
        if (hasRange && totalSize > 0L && reqStart >= totalSize) {
            closeConnectionQuietly()
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        if (hasRange && code == 200 && totalSize <= 0L) {
            closeConnectionQuietly()
            throw IOException("Upstream ignored Range without Content-Length")
        }

        val computedLen: Long = when {
            length != C.LENGTH_UNSET.toLong() -> {
                if (totalSize > 0L) minOf(length, (totalSize - reqStart).coerceAtLeast(0L))
                else length
            }
            totalSize > 0L -> (totalSize - reqStart).coerceAtLeast(0L)
            upLen > 0L -> (upLen - skipWithinBlock).coerceAtLeast(0L)
            else -> -1L
        }

        expectedLen = computedLen
        bytesRemaining = if (computedLen >= 0L) computedLen else Long.MAX_VALUE
        toDiscard = skipWithinBlock

        try {
            val stream = initialConn.inputStream
            inputStream = stream
            if (code == 200 && alignedStart > 0L) {
                skipEncryptedPrefix(stream, alignedStart)
            }
            cipher = createCtrCipher(alignedStart / 16L)
        } catch (ioe: IOException) {
            closeConnectionQuietly()
            throw ioe
        }

        opened = true
        return if (computedLen >= 0L) computedLen else C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        while (plainPos >= plainEnd) {
            if (upstreamEof) {
                return C.RESULT_END_OF_INPUT
            }
            fillPlainBuffer()
        }

        val avail = plainEnd - plainPos
        val take = minOf(avail.toLong(), length.toLong(), bytesRemaining).toInt()
        System.arraycopy(plainScratch, plainPos, buffer, offset, take)
        plainPos += take
        if (bytesRemaining != Long.MAX_VALUE) {
            bytesRemaining -= take
        }
        bytesDelivered += take
        if (notifyTransferListeners) {
            bytesTransferred(take)
        }
        return take
    }

    override fun close() {
        currentUri = null
        currentUrl = null
        cipher = null
        plainPos = 0
        plainEnd = 0
        closeConnectionQuietly()
        if (opened) {
            opened = false
            if (notifyTransferListeners) {
                notifyTransferListeners = false
                transferEnded()
            }
        }
    }

    private fun fillPlainBuffer() {
        while (true) {
            val stream = inputStream ?: throw IOException("Stream closed")
            try {
                val readStartMs = SystemClock.elapsedRealtime()
                val n = stream.read(readScratch)
                val elapsed = SystemClock.elapsedRealtime() - readStartMs
                if (elapsed >= SLOW_READ_WARN_MS) {
                    Log.w(TAG, "Slow upstream read (${elapsed}ms) at offset ${reqStart + bytesDelivered}")
                }
                if (n < 0) {
                    if (expectedLen >= 0L && bytesRemaining > 0L) {
                        throw IOException("Premature EOF ($bytesRemaining bytes remaining)")
                    }
                    val c = cipher
                    if (c != null) {
                        val fin = c.doFinal()
                        if (fin != null && fin.isNotEmpty()) {
                            stagePlainBytes(fin, fin.size)
                            upstreamEof = true
                            if (plainPos < plainEnd) return
                        }
                    }
                    upstreamEof = true
                    return
                }
                if (n == 0) continue

                val c = cipher
                if (c != null) {
                    val needed = c.getOutputSize(n)
                    if (plainScratch.size < needed) {
                        plainScratch = ByteArray(needed)
                    }
                    val decLen = c.update(readScratch, 0, n, plainScratch, 0)
                    stageInPlace(decLen)
                } else {
                    stagePlainBytes(readScratch, n)
                }
                if (plainPos < plainEnd) return
            } catch (ioe: IOException) {
                if (retries >= maxMidstreamRetries) {
                    Log.w(TAG, "Upstream stream failed after $retries retries: ${ioe.message}")
                    throw ioe
                }
                retries++
                val nextOffset = reqStart + bytesDelivered
                Log.i(TAG, "Retrying upstream stream ($retries/$maxMidstreamRetries) at offset $nextOffset: ${ioe.message}")
                reconnectAt(nextOffset)
            }
        }
    }

    private fun stagePlainBytes(src: ByteArray, len: Int) {
        if (len <= 0) return
        if (toDiscard >= len) {
            toDiscard -= len
            plainPos = 0
            plainEnd = 0
            return
        }
        if (plainScratch.size < len) {
            plainScratch = ByteArray(len)
        }
        System.arraycopy(src, 0, plainScratch, 0, len)
        plainPos = toDiscard
        plainEnd = len
        toDiscard = 0
    }

    private fun stageInPlace(len: Int) {
        if (len <= 0) return
        if (toDiscard >= len) {
            toDiscard -= len
            plainPos = 0
            plainEnd = 0
            return
        }
        plainPos = toDiscard
        plainEnd = len
        toDiscard = 0
    }

    private fun reconnectAt(nextOffset: Long) {
        closeConnectionQuietly()
        try {
            Thread.sleep(150L * retries)
        } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted during retry backoff", ie)
        }

        val uriStr = currentUrl ?: throw IOException("Missing URI on retry")
        val nextSkip = (nextOffset % 16L).toInt()
        val nextAligned = nextOffset - nextSkip
        val retryEnd = reqEnd ?: if (totalSize > 0L) totalSize - 1L else null
        val nextConn = openConnection(uriStr, nextAligned, retryEnd)
        conn = nextConn
        val nextCode = nextConn.responseCode
        if (nextCode >= 400) {
            closeConnectionQuietly()
            throw IOException("Retry HTTP $nextCode at offset $nextAligned")
        }
        if (nextCode == 206) {
            val cr = nextConn.getHeaderField("Content-Range")
            val actual = cr?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()
            if (actual != nextAligned) {
                closeConnectionQuietly()
                throw IOException("Retry Content-Range mismatch: $actual != $nextAligned")
            }
        }
        val stream = nextConn.inputStream
        inputStream = stream
        if (nextCode == 200 && nextAligned > 0L) {
            skipEncryptedPrefix(stream, nextAligned)
        }
        cipher = createCtrCipher(nextAligned / 16L)
        toDiscard = nextSkip
        plainPos = 0
        plainEnd = 0
    }

    private fun skipEncryptedPrefix(stream: InputStream, bytesToSkip: Long) {
        var left = bytesToSkip
        while (left > 0L) {
            val n = stream.read(readScratch, 0, minOf(readScratch.size.toLong(), left).toInt())
            if (n <= 0) throw IOException("Upstream EOF while skipping prefix ($left left)")
            left -= n
        }
    }

    private fun createCtrCipher(blockIndex: Long): Cipher? {
        val kb = keyBytes ?: return null
        return Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(kb, "AES"), IvParameterSpec(buildCtrIv(blockIndex)))
        }
    }

    private fun openConnection(url: String, rangeStart: Long?, rangeEnd: Long?): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (rangeStart != null) {
                val rangeStr = if (rangeEnd != null) "bytes=$rangeStart-$rangeEnd" else "bytes=$rangeStart-"
                setRequestProperty("Range", rangeStr)
            }
        }
    }

    private fun closeConnectionQuietly() {
        try { inputStream?.close() } catch (_: Throwable) {}
        inputStream = null
        try { conn?.disconnect() } catch (_: Throwable) {}
        conn = null
    }
}
