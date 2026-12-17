package com.example.buzzword.vibration

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.sqrt

// Hears the motor. Every 10 ms it reports how loud the buzz sound is (0..1). Nothing is stored: only this number is kept.
class Microphone(private val onLevel: (Float) -> Unit) {

    private var recorder: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false

    val isRunning get() = running

    // false if the phone has no microphone or the permission is missing
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return false
        val bufferBytes = maxOf(minBuffer, FRAME_SAMPLES * 2 * 4)
        // UNPROCESSED = no automatic gain or noise removal, which would flatten a steady buzz. Not every phone has it.
        val record = listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC).firstNotNullOfOrNull { source ->
            try {
                AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
                    .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            } catch (e: Exception) {
                null
            }
        } ?: return false
        record.startRecording()
        recorder = record
        running = true
        thread = Thread { listen(record) }.also { it.start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        recorder?.release()
        recorder = null
    }

    private fun listen(record: AudioRecord) {
        val frame = ShortArray(FRAME_SAMPLES)
        // high-pass at 100 Hz: drops the slow rumble (handling noise, wind), keeps the buzz
        val rc = 1f / (2f * Math.PI.toFloat() * 100f)
        val alpha = rc / (rc + 1f / SAMPLE_RATE)
        var previousInput = 0f
        var previousOutput = 0f
        while (running) {
            val read = record.read(frame, 0, frame.size)
            if (read <= 0) continue
            var sumOfSquares = 0f
            for (i in 0 until read) {
                val input = frame[i] / 32768f
                val output = alpha * (previousOutput + input - previousInput)
                previousInput = input
                previousOutput = output
                sumOfSquares += output * output
            }
            onLevel(sqrt(sumOfSquares / read))   // loudness of this 10 ms (RMS)
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 160   // 10 ms
    }
}
