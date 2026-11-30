package com.mlmvpn.scanner.engines.rstaspoof

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The supported, unprivileged strategies. These change application writes, not guaranteed TCP packets. */
enum class SniFrontStrategy(val id: String) {
    NONE("none"),
    FRAGMENT("fragment"),
    RECORD_FRAG("record_frag"),
    HALF("half"),
    SNI_SPLIT("sni_split"),
    COMBINED("combined");

    companion object {
        fun from(id: String?): SniFrontStrategy = entries.firstOrNull { it.id == id } ?: COMBINED
    }
}

data class ByteSpan(val start: Int, val endExclusive: Int) {
    val length: Int get() = endExclusive - start
}

/** One completely buffered initial TLS ClientHello flight, including every complete record read. */
data class ClientHelloFlight(
    val originalWire: ByteArray,
    /** Concatenated handshake-record payloads; these bytes contain the original handshake message. */
    val handshakePayload: ByteArray,
    val helloLength: Int,
    val sniHostname: ByteSpan?,
    val records: List<RecordSpan>,
) {
    data class RecordSpan(
        val wireStart: Int,
        val payloadStart: Int,
        val payloadLength: Int,
        val majorVersion: Int,
        val minorVersion: Int,
    )

    /** Map an offset in concatenated TLS record payloads back to its byte offset on the wire. */
    fun wireOffset(payloadOffset: Int): Int {
        val safe = payloadOffset.coerceIn(0, handshakePayload.size)
        var consumed = 0
        records.forEachIndexed { index, record ->
            val end = consumed + record.payloadLength
            if (safe < end) return record.payloadStart + (safe - consumed)
            if (safe == end) return records.getOrNull(index + 1)?.payloadStart ?: (record.payloadStart + record.payloadLength)
            consumed = end
        }
        return originalWire.size
    }
}

/** Reads only enough complete TLS records to identify the first ClientHello; consumed bytes are retained. */
object ClientHelloParser {
    const val MAX_RECORD_BYTES = 18_432
    const val MAX_FLIGHT_BYTES = 65_536
    private const val TLS_HANDSHAKE = 0x16
    private const val CLIENT_HELLO = 0x01
    private const val EXT_SERVER_NAME = 0x0000

    data class InitialRead(val consumedBytes: ByteArray, val flight: ClientHelloFlight?)

    /**
     * This function never loses bytes: on non-TLS, truncated, malformed, or overlarge input it
     * returns every byte it consumed with `flight == null`, so the caller can relay it unchanged.
     */
    fun readInitialFlight(input: InputStream, maxBytes: Int = MAX_FLIGHT_BYTES): InitialRead {
        val wire = ByteArrayOutputStream()
        val payload = ByteArrayOutputStream()
        val records = ArrayList<ClientHelloFlight.RecordSpan>()
        var targetHandshakeBytes: Int? = null
        val limit = maxBytes.coerceIn(5, MAX_FLIGHT_BYTES)

        while (wire.size() < limit) {
            val recordStart = wire.size()
            val headerRead = readUpTo(input, 5)
            wire.write(headerRead)
            if (headerRead.size < 5) return InitialRead(wire.toByteArray(), null)
            val contentType = headerRead[0].toInt() and 0xff
            val major = headerRead[1].toInt() and 0xff
            val minor = headerRead[2].toInt() and 0xff
            val recordLength = u16(headerRead, 3)
            if (contentType != TLS_HANDSHAKE || major != 3 || recordLength <= 0 || recordLength > MAX_RECORD_BYTES) {
                return InitialRead(wire.toByteArray(), null)
            }
            if (wire.size() + recordLength > limit) return InitialRead(wire.toByteArray(), null)
            val body = readUpTo(input, recordLength)
            wire.write(body)
            if (body.size != recordLength) return InitialRead(wire.toByteArray(), null)
            val payloadStart = recordStart + 5
            records += ClientHelloFlight.RecordSpan(recordStart, payloadStart, recordLength, major, minor)
            payload.write(body)

            val allPayload = payload.toByteArray()
            if (allPayload.isNotEmpty() && (allPayload[0].toInt() and 0xff) != CLIENT_HELLO) {
                return InitialRead(wire.toByteArray(), null)
            }
            if (allPayload.size >= 4 && targetHandshakeBytes == null) {
                val helloBodyLength = u24(allPayload, 1)
                if (helloBodyLength < 34 || helloBodyLength + 4 > limit) return InitialRead(wire.toByteArray(), null)
                targetHandshakeBytes = helloBodyLength + 4
            }
            if (targetHandshakeBytes != null && allPayload.size >= targetHandshakeBytes) {
                val hello = allPayload.copyOf(targetHandshakeBytes)
                val sni = parseSniHostname(hello)
                return InitialRead(
                    wire.toByteArray(),
                    ClientHelloFlight(wire.toByteArray(), allPayload, targetHandshakeBytes, sni, records.toList()),
                )
            }
        }
        return InitialRead(wire.toByteArray(), null)
    }

    /** Returns the hostname byte span in the handshake message (half-open), or null if absent/invalid. */
    fun parseSniHostname(handshake: ByteArray): ByteSpan? {
        return try {
            if (handshake.size < 4 || (handshake[0].toInt() and 0xff) != CLIENT_HELLO) return null
            val messageEnd = u24(handshake, 1) + 4
            if (messageEnd > handshake.size || messageEnd < 4 + 2 + 32 + 1) return null
            var p = 4
            p = checkedAdvance(p, 2 + 32, messageEnd)
            if (p >= messageEnd) return null
            val sessionLength = u8(handshake, p++)
            p = checkedAdvance(p, sessionLength, messageEnd)
            if (p + 2 > messageEnd) return null
            val cipherLength = u16(handshake, p); p += 2
            if (cipherLength < 2 || cipherLength % 2 != 0) return null
            p = checkedAdvance(p, cipherLength, messageEnd)
            if (p >= messageEnd) return null
            val compressionLength = u8(handshake, p++)
            if (compressionLength < 1) return null
            p = checkedAdvance(p, compressionLength, messageEnd)
            if (p + 2 > messageEnd) return null
            val extensionsLength = u16(handshake, p); p += 2
            val extensionsEnd = checkedAdvance(p, extensionsLength, messageEnd)
            while (p + 4 <= extensionsEnd) {
                val extensionType = u16(handshake, p)
                val extensionLength = u16(handshake, p + 2)
                p += 4
                val extensionEnd = checkedAdvance(p, extensionLength, extensionsEnd)
                if (extensionType == EXT_SERVER_NAME) {
                    if (p + 2 > extensionEnd) return null
                    val namesEnd = checkedAdvance(p + 2, u16(handshake, p), extensionEnd)
                    var n = p + 2
                    while (n + 3 <= namesEnd) {
                        val nameType = u8(handshake, n++)
                        val nameLength = u16(handshake, n); n += 2
                        val nameEnd = checkedAdvance(n, nameLength, namesEnd)
                        if (nameType == 0 && nameLength > 0) return ByteSpan(n, nameEnd)
                        n = nameEnd
                    }
                    return null
                }
                p = extensionEnd
            }
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun checkedAdvance(offset: Int, amount: Int, limit: Int): Int {
        require(amount >= 0 && offset >= 0 && offset <= limit && amount <= limit - offset) { "invalid ClientHello length" }
        return offset + amount
    }

    private fun u8(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xff
    private fun u16(bytes: ByteArray, offset: Int): Int = (u8(bytes, offset) shl 8) or u8(bytes, offset + 1)
    private fun u24(bytes: ByteArray, offset: Int): Int = (u8(bytes, offset) shl 16) or (u8(bytes, offset + 1) shl 8) or u8(bytes, offset + 2)

    private fun readUpTo(input: InputStream, count: Int): ByteArray {
        val out = ByteArrayOutputStream(count)
        val buffer = ByteArray(minOf(4096, count))
        try {
            while (out.size() < count) {
                val n = input.read(buffer, 0, minOf(buffer.size, count - out.size()))
                if (n < 0) break
                if (n == 0) continue
                out.write(buffer, 0, n)
            }
        } catch (_: IOException) {
            // Any partial data is returned to the relay path unchanged.
        }
        return out.toByteArray()
    }
}

/** Pure first-flight transforms. No root/raw-socket/TTL or fake-SNI behavior is attempted. */
object ClientHelloFragmenter {
    data class Settings(
        val firstChunkBytes: Int = 2,
        val chunkBytes: Int = 1200,
        val delayMs: Int = 5,
    ) {
        fun sanitized() = copy(
            firstChunkBytes = firstChunkBytes.coerceIn(1, 5),
            chunkBytes = chunkBytes.coerceIn(64, 4096),
            delayMs = delayMs.coerceIn(0, 20),
        )
    }

    /** Bytes to send for the initial read. Wire output is unchanged except TLS-record rewrapping. */
    fun wireBytes(flight: ClientHelloFlight, strategy: SniFrontStrategy): ByteArray = when (strategy) {
        SniFrontStrategy.RECORD_FRAG, SniFrontStrategy.COMBINED -> rewrapRecords(flight)
        else -> flight.originalWire
    }

    /** Reassemble TLS handshake record payloads; null means malformed or non-handshake framing. */
    fun reassembleRecords(wire: ByteArray): ByteArray? {
        val output = ByteArrayOutputStream()
        var p = 0
        while (p < wire.size) {
            if (p + 5 > wire.size || (wire[p].toInt() and 0xff) != 0x16 || (wire[p + 1].toInt() and 0xff) != 3) return null
            val length = ((wire[p + 3].toInt() and 0xff) shl 8) or (wire[p + 4].toInt() and 0xff)
            if (length <= 0 || length > ClientHelloParser.MAX_RECORD_BYTES || p + 5 + length > wire.size) return null
            output.write(wire, p + 5, length)
            p += 5 + length
        }
        return output.toByteArray()
    }

    /** Send a flight with the strategy's write boundaries and bounded inter-write pacing. */
    suspend fun writeFlight(
        output: OutputStream,
        flight: ClientHelloFlight,
        strategy: SniFrontStrategy,
        settings: Settings = Settings(),
        pause: suspend (Long) -> Unit,
    ) {
        val cfg = settings.sanitized()
        val wire = wireBytes(flight, strategy)
        when (strategy) {
            SniFrontStrategy.NONE -> writeOnce(output, wire)
            SniFrontStrategy.FRAGMENT -> writeChunked(output, wire, cfg, pause)
            SniFrontStrategy.HALF -> {
                val halfPayload = flight.helloLength / 2
                writeWithOneSplit(output, flight.originalWire, flight.wireOffset(halfPayload), cfg.delayMs, pause)
            }
            SniFrontStrategy.SNI_SPLIT -> {
                val span = flight.sniHostname
                if (span == null || span.length < 2) writeOnce(output, flight.originalWire)
                else writeWithOneSplit(output, flight.originalWire, flight.wireOffset(span.start + span.length / 2), cfg.delayMs, pause)
            }
            SniFrontStrategy.RECORD_FRAG -> writeRecords(output, wire, cfg.delayMs, pause)
            SniFrontStrategy.COMBINED -> writeChunked(output, wire, cfg, pause)
        }
    }

    private fun rewrapRecords(flight: ClientHelloFlight): ByteArray {
        val payload = flight.handshakePayload
        if (payload.isEmpty()) return flight.originalWire
        val first = flight.records.firstOrNull() ?: return flight.originalWire
        val boundary = flight.sniHostname
            ?.takeIf { it.length >= 2 && it.start > 0 && it.start < payload.size }
            ?.let { it.start + it.length / 2 }
            ?.coerceIn(1, payload.size - 1)
            ?: (payload.size / 2).coerceIn(1, payload.size - 1)
        val result = ByteArrayOutputStream(payload.size + 64)
        val sizes = ArrayList<Int>()
        var remainingBeforeSni = boundary
        while (remainingBeforeSni > ClientHelloParser.MAX_RECORD_BYTES) {
            sizes += ClientHelloParser.MAX_RECORD_BYTES
            remainingBeforeSni -= ClientHelloParser.MAX_RECORD_BYTES
        }
        sizes += remainingBeforeSni
        var remainingAfterSni = payload.size - boundary
        while (remainingAfterSni > 0) {
            val next = minOf(1200, remainingAfterSni)
            sizes += next
            remainingAfterSni -= next
        }
        var offset = 0
        for (size in sizes) {
            if (size <= 0) continue
            result.write(0x16)
            result.write(first.majorVersion)
            result.write(first.minorVersion)
            result.write((size ushr 8) and 0xff)
            result.write(size and 0xff)
            result.write(payload, offset, size)
            offset += size
        }
        return result.toByteArray()
    }

    private suspend fun writeRecords(output: OutputStream, bytes: ByteArray, delayMs: Int, pause: suspend (Long) -> Unit) {
        var p = 0
        while (p < bytes.size) {
            if (p + 5 > bytes.size || (bytes[p].toInt() and 0xff) != 0x16) {
                writeOnce(output, bytes.copyOfRange(p, bytes.size))
                return
            }
            val payloadLength = ((bytes[p + 3].toInt() and 0xff) shl 8) or (bytes[p + 4].toInt() and 0xff)
            val recordEnd = p + 5 + payloadLength
            if (payloadLength <= 0 || payloadLength > ClientHelloParser.MAX_RECORD_BYTES || recordEnd > bytes.size) {
                writeOnce(output, bytes.copyOfRange(p, bytes.size))
                return
            }
            writeOnce(output, bytes.copyOfRange(p, recordEnd))
            p = recordEnd
            if (p < bytes.size && delayMs > 0) pause(delayMs.toLong())
        }
    }

    private suspend fun writeChunked(output: OutputStream, bytes: ByteArray, settings: Settings, pause: suspend (Long) -> Unit) {
        if (bytes.isEmpty()) return
        var p = 0
        var size = minOf(settings.firstChunkBytes, bytes.size)
        while (p < bytes.size) {
            val n = minOf(size, bytes.size - p)
            writeOnce(output, bytes.copyOfRange(p, p + n))
            p += n
            size = settings.chunkBytes
            if (p < bytes.size && settings.delayMs > 0) pause(settings.delayMs.toLong())
        }
    }

    private suspend fun writeWithOneSplit(
        output: OutputStream,
        bytes: ByteArray,
        rawSplit: Int,
        delayMs: Int,
        pause: suspend (Long) -> Unit,
    ) {
        val split = rawSplit.coerceIn(1, bytes.size - 1)
        writeOnce(output, bytes.copyOfRange(0, split))
        if (delayMs > 0) pause(delayMs.toLong())
        writeOnce(output, bytes.copyOfRange(split, bytes.size))
    }

    private fun writeOnce(output: OutputStream, bytes: ByteArray) {
        if (bytes.isNotEmpty()) {
            output.write(bytes)
            output.flush()
        }
    }
}
