package tz.deadparrot.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

class LiveAudioStreamTest {
    private fun le(value: Int) = byteArrayOf(
        value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte(),
    )

    private fun stream(vararg packets: Pair<Int, ByteArray>, header: String = "DPAUD001"): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(header.toByteArray())
        packets.forEach { (rate, pcm) -> out.write(le(rate)); out.write(le(pcm.size)); out.write(pcm) }
        return out.toByteArray()
    }

    @Test
    fun decodesPackets() {
        val received = mutableListOf<Pair<Int, Int>>()
        val data = stream(8000 to ByteArray(4), 48000 to ByteArray(6))
        LiveAudioStream.read(ByteArrayInputStream(data)) { rate, pcm -> received += rate to pcm.size }
        assertEquals(listOf(8000 to 4, 48000 to 6), received)
    }

    @Test
    fun rejectsBadSignature() {
        assertThrows(IOException::class.java) {
            LiveAudioStream.read(ByteArrayInputStream(stream(header = "NOTAUDIO"))) { _, _ -> }
        }
    }

    @Test
    fun rejectsOddPayloadLength() {
        assertThrows(IOException::class.java) {
            LiveAudioStream.read(ByteArrayInputStream(stream(8000 to ByteArray(3)))) { _, _ -> }
        }
    }

    @Test
    fun truncatedPacketIsAnError() {
        val full = stream(8000 to ByteArray(10))
        assertThrows(EOFException::class.java) {
            LiveAudioStream.read(ByteArrayInputStream(full.copyOf(full.size - 4))) { _, _ -> }
        }
    }
}
