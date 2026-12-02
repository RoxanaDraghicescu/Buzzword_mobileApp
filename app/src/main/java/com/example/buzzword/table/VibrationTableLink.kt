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
 * Receives by keeping what SensorHub feels in a buffer. When a buzz has started and then gone quiet,
 * Person 1's Decoder reads the whole buffer (Hamming repairs wrong bits, the CRC says if it is intact).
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

    /**
     * An ACK is a 1-letter frame (78 bits = 15.6 s at 200 ms). After our message has finished we wait for:
     * the other phone to notice the end (QUIET_MS), its ACK buzz, and us to notice the end of that (QUIET_MS).
     */
    override val ackTimeoutMillis = bitsFor(letters = 1) * bitLengthMillis + 2 * QUIET_MS + 5_000L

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
        val strengths = snapshot.map { it.buzzStrength }

        // 1) Is there a buzz in the buffer? If not, keep only the last few seconds.
        val loud = strengths.sorted()[(strengths.size * 0.95).toInt()]
        if (loud < MIN_BUZZ) {
            trimToLast(IDLE_KEEP_MS)
            return
        }

        // 2) Still buzzing? Wait for the end of the message (unless it has gone on far too long).
        val lastNanos = snapshot.last().timeNanos
        val spanMillis = (lastNanos - snapshot.first().timeNanos) / 1_000_000
        val recent = snapshot.filter { it.timeNanos > lastNanos - QUIET_MS * 1_000_000 }.map { it.buzzStrength }.average()
        if (recent > QUIET_FRACTION * loud && spanMillis < MAX_BURST_MS) return

        // 3) The buzz is over: read it. Either way this buzz is used up.
        val message = decoder.decodeMessage(snapshot)
        synchronized(samples) { samples.clear() }
        if (message == null || !message.isIntact) return // broken: say nothing, so the sender resends
        val type = FrameType.fromCode(message.type) ?: return
        incoming.emit(Frame(type, message.from, message.to, message.text.trimEnd()))
    }

    private fun trimToLast(millis: Long) {
        synchronized(samples) {
            val last = samples.lastOrNull() ?: return
            val cutoff = last.timeNanos - millis * 1_000_000
            samples.removeAll { it.timeNanos < cutoff }
        }
    }

    /** Bits in a frame of this many letters (start pattern, header and text + CRC with Hamming), as the Encoder builds it. */
    private fun bitsFor(letters: Int) = encoder.encode("A".repeat(letters.coerceAtLeast(1)), from = 0, to = 0).length

    override fun close() = sensorHub.stop()

    companion object {
        private const val CHECK_EVERY_MS = 500L
        private const val AFTER_BUZZ_MS = 300L
        private const val MIN_BUZZ = 0.015        // under this = silence (noise is about 0.006)
        private const val QUIET_MS = 1_500L       // this long without a buzz = the message has ended
        private const val QUIET_FRACTION = 0.25   // "quiet" = less than a quarter of the loud level
        private const val IDLE_KEEP_MS = 6_000L   // while silent, keep this much (the start of the next message)
        private const val MAX_BURST_MS = 120_000L // never wait longer than this for a buzz to end
    }
}
