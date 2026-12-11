package com.sphaira.browser.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI

/**
 * Lightweight loopback-only (127.0.0.1) HTTP & HTTPS CONNECT proxy for WebView ProxyController.
 * Preserves full end-to-end TLS encryption for HTTPS tunnels while resolving DNS via DoH
 * or forwarding traffic through an upstream HTTP/SOCKS5 proxy.
 */
class LocalProxyServer(
    @Volatile var connector: OutboundConnector,
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null

    val port: Int
        get() = serverSocket?.localPort ?: -1

    val isRunning: Boolean
        get() = serverSocket?.let { !it.isClosed } == true

    @Synchronized
    fun start(): Int {
        if (isRunning) return port
        val srv = ServerSocket(0, 64, InetAddress.getLoopbackAddress())
        serverSocket = srv
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        newScope.launch {
            while (isActive && !srv.isClosed) {
                val client = try {
                    srv.accept()
                } catch (_: Exception) {
                    break
                }
                launch { handleClient(client) }
            }
        }
        return srv.localPort
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope?.cancel()
        scope = null
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.tcpNoDelay = true
            sock.soTimeout = 15_000
            val inp = BufferedInputStream(sock.getInputStream(), 8192)
            val out = sock.getOutputStream()

            val requestLine = readLine(inp) ?: return
            if (requestLine.isBlank()) return
            val parts = requestLine.split(' ')
            if (parts.size < 3) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val version = parts[2]

            val headers = ArrayList<String>()
            while (true) {
                val line = readLine(inp) ?: break
                if (line.isEmpty()) break
                headers.add(line)
            }

            if (method == "CONNECT") {
                handleConnectTunnel(sock, inp, out, target)
            } else {
                handlePlainHttp(sock, inp, out, method, target, version, headers)
            }
        }
    }

    private fun handleConnectTunnel(
        clientSocket: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        authority: String,
    ) {
        val (host, targetPort) = parseHostPort(authority, 443)
        if (host.isEmpty()) {
            writeError(clientOut, "400 Bad Request")
            return
        }
        val upstream = try {
            connector.connect(host, targetPort)
        } catch (_: Exception) {
            writeError(clientOut, "502 Bad Gateway")
            return
        }

        upstream.use { remote ->
            clientSocket.soTimeout = 0
            remote.soTimeout = 0
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            clientOut.flush()
            relayBidirectional(clientIn, clientOut, remote.getInputStream(), remote.getOutputStream(), remote)
        }
    }

    private fun handlePlainHttp(
        clientSocket: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        method: String,
        target: String,
        version: String,
        headers: List<String>,
    ) {
        val uri = try {
            URI(target)
        } catch (_: Exception) {
            writeError(clientOut, "400 Bad Request")
            return
        }
        val host = uri.host ?: headers.firstOrNull { it.startsWith("Host:", true) }
            ?.substringAfter(':')?.trim()?.substringBefore(':') ?: ""
        val targetPort = if (uri.port > 0) uri.port else 80
        if (host.isEmpty()) {
            writeError(clientOut, "400 Bad Request")
            return
        }

        val pathAndQuery = buildString {
            append(uri.rawPath?.ifEmpty { "/" } ?: "/")
            if (!uri.rawQuery.isNullOrEmpty()) append('?').append(uri.rawQuery)
        }

        val upstream = try {
            connector.connect(host, targetPort)
        } catch (_: Exception) {
            writeError(clientOut, "502 Bad Gateway")
            return
        }

        upstream.use { remote ->
            clientSocket.soTimeout = 0
            remote.soTimeout = 0
            val remoteOut = remote.getOutputStream()
            val reqBuf = StringBuilder()
            reqBuf.append(method).append(' ').append(pathAndQuery).append(' ').append(version).append("\r\n")
            for (h in headers) {
                if (!h.startsWith("Proxy-Connection:", true)) {
                    reqBuf.append(h).append("\r\n")
                }
            }
            reqBuf.append("Connection: close\r\n\r\n")
            remoteOut.write(reqBuf.toString().toByteArray(Charsets.ISO_8859_1))
            remoteOut.flush()

            relayBidirectional(clientIn, clientOut, remote.getInputStream(), remoteOut, remote)
        }
    }

    private fun relayBidirectional(
        clientIn: InputStream,
        clientOut: OutputStream,
        remoteIn: InputStream,
        remoteOut: OutputStream,
        remoteSocket: Socket,
    ) {
        val scopeRef = scope ?: return
        val uploadJob = scopeRef.launch {
            copyStream(clientIn, remoteOut)
            runCatching { remoteSocket.shutdownOutput() }
        }
        copyStream(remoteIn, clientOut)
        uploadJob.cancel()
    }

    private fun copyStream(src: InputStream, dst: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = src.read(buf)
                if (n <= 0) break
                dst.write(buf, 0, n)
                dst.flush()
            }
        } catch (_: Exception) {
            // Normal connection teardown
        }
    }

    private fun writeError(out: OutputStream, status: String) {
        runCatching {
            out.write("HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
    }

    private fun readLine(inp: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var gotAny = false
        while (true) {
            val b = inp.read()
            if (b == -1) return if (gotAny) baos.toString("ISO-8859-1") else null
            gotAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 16_384) break
        }
        return baos.toString("ISO-8859-1")
    }

    private fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int> {
        val trimmed = authority.trim()
        if (trimmed.startsWith("[")) {
            val endBracket = trimmed.indexOf(']')
            if (endBracket > 0) {
                val host = trimmed.substring(1, endBracket)
                val port = trimmed.substring(endBracket + 1).removePrefix(":").toIntOrNull() ?: defaultPort
                return host to port
            }
        }
        val colon = trimmed.lastIndexOf(':')
        return if (colon > 0) {
            trimmed.substring(0, colon) to (trimmed.substring(colon + 1).toIntOrNull() ?: defaultPort)
        } else {
            trimmed to defaultPort
        }
    }
}
