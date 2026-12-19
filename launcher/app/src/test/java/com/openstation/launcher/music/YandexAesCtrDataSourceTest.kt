package com.openstation.launcher.music

import androidx.media3.common.C
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class YandexAesCtrDataSourceTest {
    private val key = ByteArray(16) { it.toByte() }
    private val keyHex = key.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private val plain = ByteArray(4096) { (it % 251).toByte() }

    private fun encryptPlain(): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16)))
        return cipher.doFinal(plain)
    }

    private fun readAll(
        ds: YandexAesCtrDataSource,
        url: String,
        position: Long = 0L,
        length: Long = C.LENGTH_UNSET.toLong()
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(513) // deliberately odd chunk size
        ds.openUrl(url, position, length)
        try {
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
        } finally {
            ds.close()
        }
        return out.toByteArray()
    }

    private fun testRange(upstreamSupportsRange: Boolean) {
        val encrypted = encryptPlain()
        val upstream = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            val socket = upstream.accept()
            val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            var range: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
            }
            val output = socket.getOutputStream()
            if (range != null && upstreamSupportsRange) {
                val bits = range.removePrefix("bytes=").split("-")
                val start = bits[0].toInt()
                val end = bits.getOrNull(1)?.toIntOrNull()?.coerceAtMost(encrypted.lastIndex) ?: encrypted.lastIndex
                val bytes = encrypted.copyOfRange(start, end + 1)
                output.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$end/${encrypted.size}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                output.write(bytes)
            } else {
                output.write("HTTP/1.1 200 OK\r\nContent-Length: ${encrypted.size}\r\nConnection: close\r\n\r\n".toByteArray())
                output.write(encrypted)
            }
            output.flush()
            socket.close()
        }
        val ds = YandexAesCtrDataSource(keyHex, connectTimeoutMs = 3000, readTimeoutMs = 3000)
        try {
            val actual = readAll(ds, "http://127.0.0.1:${upstream.localPort}/audio", 37L, 63L)
            assertArrayEquals(plain.copyOfRange(37, 100), actual)
        } finally {
            upstream.close()
            serverThread.join(3000)
        }
    }

    @Test fun decryptsUnalignedRangeWhenUpstreamHonorsRange() = testRange(true)
    @Test fun decryptsUnalignedRangeWhenUpstreamIgnoresRange() = testRange(false)

    @Test fun recoversFromMidstreamDropUsingRangeRetry() {
        val encrypted = encryptPlain()
        val upstream = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            upstream.accept().use { s1 ->
                val r1 = s1.getInputStream().bufferedReader(Charsets.US_ASCII)
                while (true) {
                    val line = r1.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val o1 = s1.getOutputStream()
                o1.write("HTTP/1.1 200 OK\r\nContent-Length: ${encrypted.size}\r\nConnection: close\r\n\r\n".toByteArray())
                o1.write(encrypted, 0, 1500)
                o1.flush()
            }
            upstream.accept().use { s2 ->
                val r2 = s2.getInputStream().bufferedReader(Charsets.US_ASCII)
                var range: String? = null
                while (true) {
                    val line = r2.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
                }
                val bits = range!!.removePrefix("bytes=").split("-")
                val start = bits[0].toInt()
                val end = bits.getOrNull(1)?.toIntOrNull()?.coerceAtMost(encrypted.lastIndex) ?: encrypted.lastIndex
                val bytes = encrypted.copyOfRange(start, end + 1)
                val o2 = s2.getOutputStream()
                o2.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$end/${encrypted.size}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                o2.write(bytes)
                o2.flush()
            }
        }
        val ds = YandexAesCtrDataSource(keyHex, connectTimeoutMs = 3000, readTimeoutMs = 3000)
        try {
            val actual = readAll(ds, "http://127.0.0.1:${upstream.localPort}/audio")
            assertArrayEquals(plain, actual)
        } finally {
            upstream.close()
            serverThread.join(5000)
        }
    }

    @Test fun passesThroughUnencryptedStreamWhenKeyIsBlank() {
        val upstream = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            upstream.accept().use { s ->
                val r = s.getInputStream().bufferedReader(Charsets.US_ASCII)
                while (true) {
                    val line = r.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val o = s.getOutputStream()
                o.write("HTTP/1.1 200 OK\r\nContent-Length: ${plain.size}\r\nConnection: close\r\n\r\n".toByteArray())
                o.write(plain)
                o.flush()
            }
        }
        val ds = YandexAesCtrDataSource("", connectTimeoutMs = 3000, readTimeoutMs = 3000)
        try {
            assertEquals(plain.size, readAll(ds, "http://127.0.0.1:${upstream.localPort}/audio").size)
        } finally {
            upstream.close()
            serverThread.join(3000)
        }
    }
}
