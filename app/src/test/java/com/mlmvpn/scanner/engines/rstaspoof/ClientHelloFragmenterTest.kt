package com.mlmvpn.scanner.engines.rstaspoof

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientHelloFragmenterTest {
    @Test fun parsesSniAcrossVariableExtensionOffsets() {
        for (padding in listOf(0, 7, 29)) {
            val hello = clientHello("worker.example", padding)
            val read = ClientHelloParser.readInitialFlight(ByteArrayInputStream(tlsRecord(hello)))
            val flight = read.flight
            assertNotNull(flight)
            val span = flight!!.sniHostname
            assertNotNull(span)
            assertEquals("worker.example", String(flight.handshakePayload, span!!.start, span.length, Charsets.US_ASCII))
            assertEquals(hello.size, flight.helloLength)
        }
    }

    @Test fun malformedAndNonTlsInputIsReturnedWithoutLoss() {
        val empty = ClientHelloParser.readInitialFlight(ByteArrayInputStream(byteArrayOf()))
        assertNull(empty.flight)
        assertArrayEquals(byteArrayOf(), empty.consumedBytes)

        val notTls = byteArrayOf(0x47, 0x45, 0x54, 0x20, 0x2f)
        val nonTls = ClientHelloParser.readInitialFlight(ByteArrayInputStream(notTls))
        assertNull(nonTls.flight)
        assertArrayEquals(notTls, nonTls.consumedBytes)

        val truncated = byteArrayOf(0x16, 0x03, 0x01, 0x00, 0x20, 0x01, 0x00)
        val short = ClientHelloParser.readInitialFlight(ByteArrayInputStream(truncated))
        assertNull(short.flight)
        assertArrayEquals(truncated, short.consumedBytes)

        val invalid = byteArrayOf(0x16, 0x03, 0x01, 0x7f, 0xff.toByte())
        val malformed = ClientHelloParser.readInitialFlight(ByteArrayInputStream(invalid))
        assertNull(malformed.flight)
        assertArrayEquals(invalid, malformed.consumedBytes)
    }

    @Test fun firstHandshakeMessageMaySpanTlsRecords() {
        val hello = clientHello("split.example", 12)
        val cut = 18
        val wire = tlsRecord(hello.copyOfRange(0, cut)) + tlsRecord(hello.copyOfRange(cut, hello.size))
        val flight = ClientHelloParser.readInitialFlight(ByteArrayInputStream(wire)).flight
        assertNotNull(flight)
        assertArrayEquals(wire, flight!!.originalWire)
        assertEquals("split.example", String(flight.handshakePayload, flight.sniHostname!!.start, flight.sniHostname!!.length, Charsets.US_ASCII))
    }

    @Test fun everyStrategyPreservesWireBytesExceptRecordFragmentation() = runBlocking {
        val hello = clientHello("reassemble.example", 4)
        val flight = ClientHelloParser.readInitialFlight(ByteArrayInputStream(tlsRecord(hello))).flight!!
        for (strategy in SniFrontStrategy.entries) {
            val output = RecordingOutputStream()
            ClientHelloFragmenter.writeFlight(output, flight, strategy, ClientHelloFragmenter.Settings(2, 128, 0)) { }
            val concatenatedWrites = output.toByteArray()
            if (strategy == SniFrontStrategy.RECORD_FRAG) {
                val reassembled = ClientHelloFragmenter.reassembleRecords(concatenatedWrites)
                assertNotNull("record_frag must emit valid TLS handshake records", reassembled)
                assertArrayEquals(flight.handshakePayload, reassembled)
                val firstRecordLength = ((concatenatedWrites[3].toInt() and 0xff) shl 8) or (concatenatedWrites[4].toInt() and 0xff)
                assertEquals(flight.sniHostname!!.start + flight.sniHostname!!.length / 2, firstRecordLength)
            } else {
                assertArrayEquals("$strategy must preserve concatenated ClientHello wire bytes", flight.originalWire, concatenatedWrites)
            }
            if (strategy in setOf(SniFrontStrategy.FRAGMENT, SniFrontStrategy.HALF, SniFrontStrategy.SNI_SPLIT, SniFrontStrategy.RECORD_FRAG, SniFrontStrategy.COMBINED)) {
                assertTrue("$strategy must make distinct writes", output.writes.size > 1)
            }
        }
    }

    @Test fun listenerReadinessTracksBindAndStop() {
        val engine = SniFrontEngine("127.0.0.1", 9, SniFrontStrategy.NONE, listenPort = 0, protectUpstream = { true })
        assertTrue(engine.start())
        assertTrue(engine.isReady)
        assertTrue(engine.boundPort > 0)
        engine.close()
        assertTrue(!engine.isReady)
    }

    @Test fun rejectsHostnamesAndInvalidUpstreamPorts() {
        assertTrue(runCatching {
            SniFrontEngine("upstream.example", 443, SniFrontStrategy.NONE, listenPort = 0, protectUpstream = { true })
        }.isFailure)
        assertTrue(runCatching {
            SniFrontEngine("127.0.0.1", 65_536, SniFrontStrategy.NONE, listenPort = 0, protectUpstream = { true })
        }.isFailure)
        assertTrue(runCatching {
            SniFrontEngine("256.0.0.1", 443, SniFrontStrategy.NONE, listenPort = 0, protectUpstream = { true })
        }.isFailure)
    }

    @Test fun occupiedPortIsAStartFailure() {
        ServerSocket(0).use { occupied ->
            val engine = SniFrontEngine("127.0.0.1", 9, SniFrontStrategy.NONE, listenPort = occupied.localPort, protectUpstream = { true })
            assertTrue(!engine.start())
            assertTrue(!engine.isReady)
            assertTrue(engine.failureReason.orEmpty().contains("already in use", ignoreCase = true))
            engine.close()
        }
    }

    @Test fun refusesUpstreamWhenVpnProtectionFails() = runBlocking {
        ServerSocket(0).use { upstream ->
            upstream.soTimeout = 400
            val front = SniFrontEngine(
                routeIp = "127.0.0.1",
                routePort = upstream.localPort,
                strategy = SniFrontStrategy.NONE,
                listenPort = 0,
                protectUpstream = { false },
            )
            assertTrue(front.start())
            try {
                Socket("127.0.0.1", front.boundPort).use { client ->
                    client.soTimeout = 2_000
                    assertEquals(-1, client.getInputStream().read())
                }
                try {
                    upstream.accept().close()
                    throw AssertionError("unprotected upstream socket must never connect")
                } catch (_: java.net.SocketTimeoutException) {
                    // Expected: the relay must fail closed before connect().
                }
            } finally {
                front.close()
            }
        }
    }

    @Test fun loopbackRelayForwardsDataAndTransformsFirstFlight() = runBlocking {
        val upstream = ServerSocket(0)
        val observed = AtomicReference<ByteArray>()
        val response = "relay-ok".toByteArray()
        val serverThread = Thread {
            upstream.accept().use { peer ->
                val received = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val n = peer.getInputStream().read(buffer)
                    if (n < 0) break
                    received.write(buffer, 0, n)
                }
                observed.set(received.toByteArray())
                peer.getOutputStream().write(response)
                peer.getOutputStream().flush()
            }
        }.apply { isDaemon = true; start() }

        val front = SniFrontEngine(
            routeIp = "127.0.0.1",
            routePort = upstream.localPort,
            strategy = SniFrontStrategy.RECORD_FRAG,
            settings = ClientHelloFragmenter.Settings(delayMs = 0),
            listenPort = 0,
            protectUpstream = { true },
        )
        assertTrue(front.start())
        val sourceHello = clientHello("integration.example", 0)
        val sourceWire = tlsRecord(sourceHello)
        val fromServer = withTimeout(5_000) {
            Socket("127.0.0.1", front.boundPort).use { client ->
                client.getOutputStream().write(sourceWire)
                client.shutdownOutput()
                client.getInputStream().readBytes()
            }
        }
        assertArrayEquals(response, fromServer)
        serverThread.join(2_000)
        assertTrue("upstream must receive the complete ClientHello", observed.get() != null)
        val upstreamWire = observed.get()!!
        assertArrayEquals(sourceHello, reassembleTlsRecords(upstreamWire))
        val transformedFirstRecordLength = ((upstreamWire[3].toInt() and 0xff) shl 8) or (upstreamWire[4].toInt() and 0xff)
        val parsedSource = ClientHelloParser.readInitialFlight(ByteArrayInputStream(sourceWire)).flight!!
        assertEquals(parsedSource.sniHostname!!.start + parsedSource.sniHostname!!.length / 2, transformedFirstRecordLength)
        assertTrue("record-fragment strategy must create more than one TLS record", upstreamWire.size > sourceWire.size)
        front.close()
        upstream.close()
        assertTrue(!front.isReady)
    }

    private class RecordingOutputStream : ByteArrayOutputStream() {
        val writes = mutableListOf<Int>()
        override fun write(b: ByteArray, off: Int, len: Int) {
            writes += len
            super.write(b, off, len)
        }
        override fun write(b: Int) {
            writes += 1
            super.write(b)
        }
    }

    private fun clientHello(host: String, padding: Int): ByteArray {
        val name = host.toByteArray(Charsets.US_ASCII)
        val sniNames = byteArrayOf(0, (name.size ushr 8).toByte(), name.size.toByte()) + name
        val sniList = byteArrayOf((sniNames.size ushr 8).toByte(), sniNames.size.toByte()) + sniNames
        val sniExt = byteArrayOf(0, 0, (sniList.size ushr 8).toByte(), sniList.size.toByte()) + sniList
        val padBody = ByteArray(padding) { 0x5a }
        val padExt = if (padding == 0) byteArrayOf() else byteArrayOf(0, 21, (padding ushr 8).toByte(), padding.toByte()) + padBody
        val extensions = padExt + sniExt
        val body = byteArrayOf(3, 3) + ByteArray(32) { it.toByte() } + byteArrayOf(0, 0, 2, 0x13, 1, 1, 0) +
            byteArrayOf((extensions.size ushr 8).toByte(), extensions.size.toByte()) + extensions
        return byteArrayOf(1, (body.size ushr 16).toByte(), (body.size ushr 8).toByte(), body.size.toByte()) + body
    }

    private fun tlsRecord(payload: ByteArray): ByteArray = byteArrayOf(
        0x16, 0x03, 0x03, (payload.size ushr 8).toByte(), payload.size.toByte(),
    ) + payload

    private fun reassembleTlsRecords(wire: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        var p = 0
        while (p < wire.size) {
            if (p + 5 > wire.size || (wire[p].toInt() and 0xff) != 0x16 || (wire[p + 1].toInt() and 0xff) != 3) return null
            val length = ((wire[p + 3].toInt() and 0xff) shl 8) or (wire[p + 4].toInt() and 0xff)
            if (p + 5 + length > wire.size) return null
            out.write(wire, p + 5, length)
            p += 5 + length
        }
        return out.toByteArray()
    }
}
