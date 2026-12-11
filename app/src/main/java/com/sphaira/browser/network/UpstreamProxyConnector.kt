package com.sphaira.browser.network

import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64

/**
 * Opens outbound TCP sockets using Direct+DoH, Upstream HTTP CONNECT Proxy,
 * or Upstream SOCKS5 Proxy (RFC 1928 + RFC 1929 auth + ATYP=0x03 remote domain DNS).
 */
interface OutboundConnector {
    fun connect(targetHost: String, targetPort: Int, timeoutMs: Int = 10_000): Socket
}

class DohDirectConnector(
    private val resolver: (String) -> List<InetAddress>,
) : OutboundConnector {
    override fun connect(targetHost: String, targetPort: Int, timeoutMs: Int): Socket {
        val addrs = resolver(targetHost)
        var lastError: Exception? = null
        for (addr in addrs) {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(addr, targetPort), timeoutMs)
                return socket
            } catch (e: Exception) {
                runCatching { socket.close() }
                lastError = e
            }
        }
        throw lastError ?: IOException("Failed to connect to $targetHost:$targetPort")
    }
}

class HttpUpstreamConnector(
    private val proxyHost: String,
    private val proxyPort: Int,
    private val username: String = "",
    private val password: String = "",
) : OutboundConnector {
    override fun connect(targetHost: String, targetPort: Int, timeoutMs: Int): Socket {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
            socket.soTimeout = timeoutMs

            val sb = StringBuilder()
            sb.append("CONNECT ").append(targetHost).append(':').append(targetPort).append(" HTTP/1.1\r\n")
            sb.append("Host: ").append(targetHost).append(':').append(targetPort).append("\r\n")
            if (username.isNotEmpty()) {
                val creds = Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
                sb.append("Proxy-Authorization: Basic ").append(creds).append("\r\n")
            }
            sb.append("\r\n")

            val out = socket.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()

            val inp = BufferedInputStream(socket.getInputStream())
            val statusLine = readHeaderLine(inp)
            if (!statusLine.contains(" 200")) {
                throw IOException("HTTP proxy rejected CONNECT: $statusLine")
            }
            // Drain remaining response headers until blank line
            while (true) {
                val line = readHeaderLine(inp)
                if (line.isEmpty()) break
            }
            socket.soTimeout = 0
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    private fun readHeaderLine(inp: BufferedInputStream): String {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = inp.read()
            if (b == -1) break
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) sb.deleteCharAt(sb.length - 1)
                break
            }
            sb.append(b.toChar())
            prev = b
        }
        return sb.toString()
    }
}

class Socks5UpstreamConnector(
    private val proxyHost: String,
    private val proxyPort: Int,
    private val username: String = "",
    private val password: String = "",
) : OutboundConnector {
    override fun connect(targetHost: String, targetPort: Int, timeoutMs: Int): Socket {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
            socket.soTimeout = timeoutMs

            val inp = socket.getInputStream()
            val out = socket.getOutputStream()
            val useAuth = username.isNotEmpty()

            // 1. Greeting: VER=5, NMETHODS, METHODS
            if (useAuth) {
                out.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
            } else {
                out.write(byteArrayOf(0x05, 0x01, 0x00))
            }
            out.flush()

            val greetResp = readExact(inp, 2)
            if (greetResp[0].toInt() != 0x05) throw IOException("Invalid SOCKS5 response")
            when (greetResp[1].toInt() and 0xFF) {
                0x00 -> Unit // No auth
                0x02 -> {
                    if (!useAuth) throw IOException("SOCKS5 requires auth")
                    val uBytes = username.toByteArray(Charsets.UTF_8)
                    val pBytes = password.toByteArray(Charsets.UTF_8)
                    val authPacket = ByteArray(3 + uBytes.size + pBytes.size)
                    authPacket[0] = 0x01
                    authPacket[1] = uBytes.size.toByte()
                    System.arraycopy(uBytes, 0, authPacket, 2, uBytes.size)
                    authPacket[2 + uBytes.size] = pBytes.size.toByte()
                    System.arraycopy(pBytes, 0, authPacket, 3 + uBytes.size, pBytes.size)
                    out.write(authPacket)
                    out.flush()
                    val authResp = readExact(inp, 2)
                    if (authResp[1].toInt() != 0x00) throw IOException("SOCKS5 authentication failed")
                }
                else -> throw IOException("SOCKS5 no acceptable auth method")
            }

            // 2. CONNECT command using ATYP=0x03 (domain name resolved remotely -> zero DNS leak!)
            val hostBytes = targetHost.toByteArray(Charsets.US_ASCII)
            if (hostBytes.size > 255) throw IOException("Host too long for SOCKS5")
            val req = ByteArray(7 + hostBytes.size)
            req[0] = 0x05 // VER
            req[1] = 0x01 // CMD = CONNECT
            req[2] = 0x00 // RSV
            req[3] = 0x03 // ATYP = DOMAINNAME
            req[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
            req[5 + hostBytes.size] = ((targetPort shr 8) and 0xFF).toByte()
            req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            out.write(req)
            out.flush()

            val replyHead = readExact(inp, 4)
            if (replyHead[1].toInt() != 0x00) {
                throw IOException("SOCKS5 connect failed with code ${replyHead[1].toInt() and 0xFF}")
            }
            // Drain bound address + 2-byte port
            when (replyHead[3].toInt() and 0xFF) {
                0x01 -> readExact(inp, 4 + 2)
                0x03 -> {
                    val len = readExact(inp, 1)[0].toInt() and 0xFF
                    readExact(inp, len + 2)
                }
                0x04 -> readExact(inp, 16 + 2)
                else -> throw IOException("Unknown SOCKS5 ATYP")
            }

            socket.soTimeout = 0
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    private fun readExact(inp: java.io.InputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(buf, off, len - off)
            if (n < 0) throw IOException("Unexpected EOF in SOCKS5 handshake")
            off += n
        }
        return buf
    }
}
