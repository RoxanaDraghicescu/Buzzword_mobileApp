package com.example.buzzword.table

import android.content.Context
import com.example.buzzword.vibration.AccelerometerSample
import com.example.buzzword.vibration.Decoder
import com.example.buzzword.vibration.Encoder
import com.example.buzzword.vibration.SensorHub
import com.example.buzzword.vibration.VibrationMotor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The real table. Sends with Person 1's Encoder + VibrationMotor.
 * Receives by keeping what SensorHub feels in a buffer and trying Person 1's Decoder on it twice a second
 * (her Decoder reads a whole recording, so we give it "the last few seconds" again and again).
 */
class VibrationTableLink(
    context: Context,
    scope: CoroutineScope,
    private val bitLengthMillis: Long = Decoder.BIT_LENGTH_MILLIS,
) : TableLink {

    private val encoder = Encoder()
    private val decoder = Decoder(bitLengthMillis)
    private val motor = VibrationMotor(context)
    private val sensorHub = SensorHub(context)

    private val samples = ArrayList<AccelerometerSample>() // what the table felt recently
    @Volatile private var transmitting = false
    private val sendLock = Mutex()

    private val incoming = MutableSharedFlow<Frame>(extraBufferCapacity = 16)
    override val frames: Flow<Frame> = incoming

    /** If a frame had started, its header would be readable after this long. */
    private val headerWaitMillis = bitsFor(letters = 0) * bitLengthMillis + 2_000L

    /**
     * An ACK is a 1-letter frame (30 bits = 6 s at 200 ms). We wait for: the other phone to notice
     * our message, its ACK buzz, and us to notice the ACK.
     */
    override val ackTimeoutMillis = bitsFor(letters = 1) * bitLengthMillis + 5_000L

    init {
        sensorHub.onSample = { sample ->
            if (!transmitting) synchronized(samples) { samples.add(sample) }
        }
        sensorHub.start()
        scope.launch(Dispatchers.Default) { // decoding is math, so not on the main thread
            while (isActive) {
                delay(CHECK_EVERY_MS)
                tryDecode()
            }
        }
    }

    override suspend fun send(frame: Frame) {
        sendLock.withLock { // one buzz at a time (e.g. an ACK while a message is buzzing)
            val bits = encoder.encode(frame.text, frame.from, frame.to, frame.type.code)
            transmitting = true // don't record our own motor
            try {
                motor.playBits(bits, bitLengthMillis)
                delay(bits.length * bitLengthMillis + AFTER_BUZZ_MS) // playBits doesn't wait, so we do
            } finally {
                synchronized(samples) { samples.clear() }
                transmitting = false
            }
        }
    }

    private suspend fun tryDecode() {
        val snapshot = synchronized(samples) { samples.toList() }
        if (snapshot.size < 2) return
        val spanMillis = (snapshot.last().timeNanos - snapshot.first().timeNanos) / 1_000_000

        // 1) Header first (same steps as Person 1's CaptureActivity.decodeRecording)
        val header = decoder.decode(snapshot, Encoder.HEADER_BITS)?.drop(Decoder.START_PATTERN.length)
        if (header == null) {
            trimToLast(headerWaitMillis) // nothing started: keep only the last few seconds
            return
        }
        val letters = header.substring(11, 16).toInt(2) + 1

        // 2) Whole frame
        val full = decoder.decode(snapshot, Encoder.HEADER_BITS + 6 * letters)
        if (full != null) {
            synchronized(samples) { samples.clear() } // so the same frame isn't read twice
            parse(header, full)?.let { incoming.emit(it) }
            return
        }

        // 3) Header read but the rest never came right: the frame was broken, start over
        if (spanMillis > bitsFor(letters) * bitLengthMillis + headerWaitMillis + 2_000L) trimToLast(1_000L)
    }

    // Person 1: when Hamming74 + Crc16 are plugged into Encoder/Decoder, the bit positions change:
    // update tryDecode() and parse() (or give us a Decoder.decodeFrame(samples) and we call that).
    private fun parse(header: String, full: String): Frame? {
        val type = FrameType.fromCode(header.substring(0, 3).toInt(2)) ?: return null
        val from = header.substring(3, 7).toInt(2)
        val to = header.substring(7, 11).toInt(2)
        val text = Encoder.bitsToText(full.drop(Decoder.START_PATTERN.length + Encoder.HEADER_BITS)).trimEnd()
        return Frame(type, from, to, text)
    }

    private fun trimToLast(millis: Long) {
        synchronized(samples) {
            val last = samples.lastOrNull() ?: return
            val cutoff = last.timeNanos - millis * 1_000_000
            samples.removeAll { it.timeNanos < cutoff }
        }
    }

    /** Bits in a frame: start pattern + header + 6 per letter. */
    private fun bitsFor(letters: Int) = Decoder.START_PATTERN.length + Encoder.HEADER_BITS + 6 * letters

    override fun close() = sensorHub.stop()

    companion object {
        private const val CHECK_EVERY_MS = 500L
        private const val AFTER_BUZZ_MS = 300L
    }
}