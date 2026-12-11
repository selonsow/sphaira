package com.sphaira.browser.network

import java.io.ByteArrayOutputStream
import java.net.InetAddress

/**
 * Pure-Kotlin RFC 1035 / RFC 8484 DNS binary wire codec (A & AAAA queries and responses).
 * Zero external DNS library dependency.
 */
object DnsWireCodec {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    private const val CLASS_IN = 1

    data class DnsAnswer(
        val addresses: List<InetAddress>,
        val minTtlSeconds: Long,
    )

    fun encodeQuery(hostname: String, qType: Int = TYPE_A, txId: Int = 0): ByteArray {
        val clean = hostname.trim().trimEnd('.').lowercase()
        val out = ByteArrayOutputStream(64)
        // Header (12 bytes): ID, Flags (RD=1 -> 0x0100), QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=0
        out.write((txId shr 8) and 0xFF)
        out.write(txId and 0xFF)
        out.write(0x01) // RD = 1
        out.write(0x00)
        out.write(0x00); out.write(0x01) // QDCOUNT = 1
        out.write(0x00); out.write(0x00) // ANCOUNT = 0
        out.write(0x00); out.write(0x00) // NSCOUNT = 0
        out.write(0x00); out.write(0x00) // ARCOUNT = 0

        // Question QNAME
        for (label in clean.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            if (bytes.isEmpty() || bytes.size > 63) continue
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00) // Root terminator
        // QTYPE & QCLASS
        out.write((qType shr 8) and 0xFF); out.write(qType and 0xFF)
        out.write((CLASS_IN shr 8) and 0xFF); out.write(CLASS_IN and 0xFF)
        return out.toByteArray()
    }

    fun decodeResponse(packet: ByteArray): DnsAnswer {
        if (packet.size < 12) return DnsAnswer(emptyList(), 60L)
        val rcode = packet[3].toInt() and 0x0F
        if (rcode != 0) return DnsAnswer(emptyList(), 30L)

        val qdCount = readU16(packet, 4)
        val anCount = readU16(packet, 6)
        var offset = 12

        // Skip questions
        repeat(qdCount) {
            offset = skipName(packet, offset)
            if (offset + 4 > packet.size) return DnsAnswer(emptyList(), 60L)
            offset += 4
        }

        val addresses = ArrayList<InetAddress>(anCount)
        var minTtl = 300L

        repeat(anCount) {
            offset = skipName(packet, offset)
            if (offset + 10 > packet.size) return DnsAnswer(addresses, minTtl)
            val rType = readU16(packet, offset)
            val rClass = readU16(packet, offset + 2)
            val ttl = readU32(packet, offset + 4)
            val rdLength = readU16(packet, offset + 8)
            offset += 10
            if (offset + rdLength > packet.size) return DnsAnswer(addresses, minTtl)

            if (rClass == CLASS_IN && ((rType == TYPE_A && rdLength == 4) || (rType == TYPE_AAAA && rdLength == 16))) {
                val rawAddr = packet.copyOfRange(offset, offset + rdLength)
                runCatching { InetAddress.getByAddress(rawAddr) }.getOrNull()?.let { addr ->
                    addresses.add(addr)
                    if (ttl in 10..86400 && ttl < minTtl) {
                        minTtl = ttl
                    }
                }
            }
            offset += rdLength
        }

        return DnsAnswer(addresses, minTtl.coerceIn(30L, 3600L))
    }

    private fun skipName(packet: ByteArray, startOffset: Int): Int {
        var offset = startOffset
        var jumps = 0
        while (offset < packet.size && jumps < 64) {
            val len = packet[offset].toInt() and 0xFF
            if (len == 0) return offset + 1
            if ((len and 0xC0) == 0xC0) {
                // Compression pointer (2 bytes)
                return offset + 2
            }
            offset += 1 + len
            jumps++
        }
        return packet.size
    }

    private fun readU16(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readU32(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFF) shl 24) or
            ((buf[off + 1].toLong() and 0xFF) shl 16) or
            ((buf[off + 2].toLong() and 0xFF) shl 8) or
            (buf[off + 3].toLong() and 0xFF)
}
