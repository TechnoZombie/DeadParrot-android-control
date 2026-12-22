package tz.deadparrot.control

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays the service's live monitor stream on this phone; reconnects until cancelled. */
class RemoteAudioPlayer(
    private val api: () -> ApiClient,
    private val volume: StateFlow<Int>,
    private val onStatus: (String?, Boolean) -> Unit,
) {
    suspend fun run() {
        while (currentCoroutineContext().isActive) {
            onStatus("Connecting remote audio…", false)
            try {
                playOnce()
                onStatus("Live audio stream ended. Reconnecting…", true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatus(e.message ?: "Live audio failed. Reconnecting…", true)
            }
            delay(3000)
        }
    }

    private suspend fun playOnce() = coroutineScope {
        val api = api()
        val call = api.openLiveAudio()
        val cancelOnStop = launch {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        var track: AudioTrack? = null
        var trackRate = 0
        try {
            withContext(Dispatchers.IO) {
                api.readLiveAudioBody(call).use { response ->
                    val stream = response.body?.byteStream() ?: throw ApiException("Live audio unavailable")
                    onStatus("Waiting for detected audio…", false)
                    LiveAudioStream.read(stream) { sampleRate, pcm ->
                        if (track == null || trackRate != sampleRate) {
                            track?.release()
                            track = createTrack(sampleRate).also {
                                it.setVolume(volume.value / 100f)
                                it.play()
                            }
                            trackRate = sampleRate
                        }
                        track!!.setVolume(volume.value / 100f)
                        track!!.write(pcm, 0, pcm.size)
                        onStatus("Monitoring on host and remote.", false)
                    }
                }
            }
        } finally {
            cancelOnStop.cancel()
            track?.let {
                runCatching { it.pause(); it.flush() }
                it.release()
            }
        }
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val buffer = maxOf(minBuffer, sampleRate) // about 0.5 s of 16-bit mono
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(buffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }
}
