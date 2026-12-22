package tz.deadparrot.control

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * Decodes the service's live audio stream: an 8-byte "DPAUD001" header followed by packets of
 * [sampleRate:int32 LE][length:int32 LE][length bytes of signed 16-bit LE mono PCM].
 */
object LiveAudioStream {
    private val SIGNATURE = "DPAUD001".toByteArray(Charsets.US_ASCII)
    private const val MAX_PAYLOAD = 1_048_576

    /** Blocks reading [input], calling [onPacket] for each packet, until EOF or an exception. */
    fun read(input: InputStream, onPacket: (sampleRate: Int, pcm: ByteArray) -> Unit) {
        val header = ByteArray(SIGNATURE.size)
        readFully(input, header)
        if (!header.contentEquals(SIGNATURE)) throw IOException("Unrecognized live audio stream.")

        val packetHeader = ByteArray(8)
        while (true) {
            if (!readFully(input, packetHeader, allowCleanEof = true)) return
            val sampleRate = littleEndianInt(packetHeader, 0)
            val length = littleEndianInt(packetHeader, 4)
            if (sampleRate < 1 || length < 0 || length > MAX_PAYLOAD || length % 2 != 0) {
                throw IOException("Invalid live audio packet.")
            }
            val pcm = ByteArray(length)
            readFully(input, pcm)
            onPacket(sampleRate, pcm)
        }
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    /** Returns false only when [allowCleanEof] is set and the stream ended before the first byte. */
    private fun readFully(input: InputStream, buffer: ByteArray, allowCleanEof: Boolean = false): Boolean {
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) {
                if (allowCleanEof && read == 0) return false
                throw EOFException("Live audio stream ended unexpectedly.")
            }
            read += n
        }
        return true
    }
}
