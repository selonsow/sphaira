package com.sphaira.browser

import com.sphaira.browser.network.DnsWireCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsWireCodecTest {

    @Test
    fun encodesStandardDnsQuery() {
        val pkt = DnsWireCodec.encodeQuery("example.com", DnsWireCodec.TYPE_A, txId = 0x1234)
        assertEquals(0x12, pkt[0].toInt() and 0xFF)
        assertEquals(0x34, pkt[1].toInt() and 0xFF)
        // RD = 1
        assertEquals(0x01, pkt[2].toInt() and 0xFF)
        // QDCOUNT = 1
        assertEquals(1, pkt[5].toInt() and 0xFF)
        // First label length = 7 ("example")
        assertEquals(7, pkt[12].toInt() and 0xFF)
        // Ends with QTYPE=1, QCLASS=1
        assertEquals(1, pkt[pkt.size - 3].toInt() and 0xFF)
        assertEquals(1, pkt[pkt.size - 1].toInt() and 0xFF)
    }

    @Test
    fun decodesCompressedDnsResponseWithIpv4AndIpv6() {
        val out = ByteArrayOutputStream()
        // Header: ID=0x1234, Flags=0x8180 (QR=1, RD=1, RA=1, RCODE=0), QD=1, AN=2, NS=0, AR=0
        out.write(byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00))
        // Question: example.com TYPE A CLASS IN
        out.write(byteArrayOf(7))
        out.write("example".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3))
        out.write("com".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0, 0, 1, 0, 1))

        // Answer 1: Compression pointer 0xC0 0x0C, TYPE A (1), CLASS IN (1), TTL=120, RDLEN=4, 93.184.216.34
        out.write(byteArrayOf(0xC0.toByte(), 0x0C, 0, 1, 0, 1, 0, 0, 0, 120, 0, 4, 93, 184.toByte(), 216.toByte(), 34))

        // Answer 2: Compression pointer 0xC0 0x0C, TYPE AAAA (28), CLASS IN (1), TTL=60, RDLEN=16, ::1
        out.write(byteArrayOf(0xC0.toByte(), 0x0C, 0, 28, 0, 1, 0, 0, 0, 60, 0, 16))
        out.write(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1))

        val ans = DnsWireCodec.decodeResponse(out.toByteArray())
        assertEquals(2, ans.addresses.size)
        assertEquals("93.184.216.34", ans.addresses[0].hostAddress)
        assertTrue(ans.addresses[1].hostAddress == "0:0:0:0:0:0:0:1" || ans.addresses[1].hostAddress == "::1")
        assertEquals(60L, ans.minTtlSeconds)
    }
}
