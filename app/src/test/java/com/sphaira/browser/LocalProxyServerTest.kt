package com.sphaira.browser

import com.sphaira.browser.network.DohDirectConnector
import com.sphaira.browser.network.LocalProxyServer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class LocalProxyServerTest {

    @Test
    fun forwardsHttpAndConnectTunnelsThroughCustomResolver() {
        // Local mock origin server returning a crisp HTTP response
        val origin = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        val originPort = origin.localPort
        val originThread = thread(isDaemon = true) {
            repeat(2) {
                runCatching {
                    origin.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val line = reader.readLine().orEmpty()
                        while (true) {
                            val h = reader.readLine()
                            if (h.isNullOrEmpty()) break
                        }
                        val body = "OK:$line"
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        sock.getOutputStream().write(resp.toByteArray(Charsets.ISO_8859_1))
                        sock.getOutputStream().flush()
                    }
                }
            }
        }

        // Resolver maps fake domain "sphaira.test" -> 127.0.0.1 (simulating DoH resolution)
        val connector = DohDirectConnector { listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) }
        val proxy = LocalProxyServer(connector)
        val proxyPort = proxy.start()
        org.junit.Assert.assertEquals("127.0.0.1", proxy.boundAddress?.hostAddress)

        try {
            // 1. Plain HTTP forward through LocalProxyServer
            Socket("127.0.0.1", proxyPort).use { client ->
                client.soTimeout = 5_000
                val out = client.getOutputStream()
                out.write("GET http://sphaira.test:$originPort/hello HTTP/1.1\r\nHost: sphaira.test:$originPort\r\n\r\n".toByteArray())
                out.flush()
                val text = client.getInputStream().bufferedReader().readText()
                assertTrue("Expected forwarded response, got: $text", text.contains("OK:GET /hello HTTP/1.1"))
            }

            // 2. HTTPS-style CONNECT tunnel through LocalProxyServer
            Socket("127.0.0.1", proxyPort).use { client ->
                client.soTimeout = 5_000
                val out = client.getOutputStream()
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                out.write("CONNECT sphaira.test:$originPort HTTP/1.1\r\nHost: sphaira.test:$originPort\r\n\r\n".toByteArray())
                out.flush()
                val status = reader.readLine().orEmpty()
                assertTrue("Expected 200 Connection Established, got: $status", status.contains("200"))
                reader.readLine() // blank line

                out.write("GET /tunneled HTTP/1.1\r\nHost: sphaira.test\r\n\r\n".toByteArray())
                out.flush()
                val body = reader.readText()
                assertTrue("Expected tunneled response, got: $body", body.contains("OK:GET /tunneled HTTP/1.1"))
            }
        } finally {
            proxy.stop()
            runCatching { origin.close() }
            originThread.join(1000)
        }
    }
}
