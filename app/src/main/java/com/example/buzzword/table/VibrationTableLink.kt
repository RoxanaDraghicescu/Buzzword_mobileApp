package com.example.buzzword.table

import android.content.Context
import android.util.Log
import com.example.buzzword.vibration.AccelerometerSample
import com.example.buzzword.vibration.Decoder
import com.example.buzzword.vibration.Encoder
import com.example.buzzword.vibration.ReceivedMessage
import com.example.buzzword.vibration.SensorHub
import com.example.buzzword.vibration.VibrationMotor
import kotlin.math.max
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
    private var noise = 0.0 // this phone's average buzz strength when nothing buzzes (0 = not measured yet)
    @Volatile private var transmitting = false
    @Volatile private var quietNow = true // Person 2 (week 4): nobody is buzzing right now
    private val sendLock = Mutex()

    private val incoming = MutableSharedFlow<Frame>(extraBufferCapacity = 16)
    override val frames: Flow<Frame> = incoming

    /**
     * An ACK is a 1-letter frame (78 bits = 15.6 s at 200 ms). After our message has finished we wait for:
     * the other phone to notice the end (QUIET_MS), its ACK buzz, and us to notice the end of that (QUIET_MS).
     */
    override val ackTimeoutMillis = bitsFor(letters = 1) * bitLengthMillis + 2 * QUIET_MS + 5_000L

    // Shortest frame (1 letter): a message lasts at least this long. Longest (32 letters, plus a margin): never wait longer for a buzz to end
    private val minFrameMillis = bitsFor(letters = 1) * bitLengthMillis
    private val maxFrameMillis = bitsFor(letters = 32) * bitLengthMillis + 10_000L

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
            Log.d(TAG, "sending %s from seat %d to seat %d (%.1f s)".format(frame.type, frame.from, frame.to, bits.length * bitLengthMillis / 1000.0))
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
        val lastNanos = snapshot.last().timeNanos
        if (lastNanos - snapshot.first().timeNanos < QUIET_MS * 1_000_000) return // too little to judge yet

        // 0) This phone's own noise: the average level when nothing buzzes (a phone's sensor can be much noisier than another's).
        // Measured on the last QUIET_MS: it follows the level down at once, and up very slowly while it is quiet
        // (not faster: a faint buzz must not be taken for noise).
        val recent = snapshot.filter { it.timeNanos > lastNanos - QUIET_MS * 1_000_000 }
        val recentMean = recent.map { it.buzzStrength }.average()
        noise = when {
            noise == 0.0 -> recentMean // first look: assumes the table is quiet when the app starts
            recentMean < noise -> 0.8 * noise + 0.2 * recentMean
            recentMean < QUIET_FACTOR * noise -> 0.995 * noise + 0.005 * recentMean
            else -> noise
        }
        val buzzLevel = max(BUZZ_FACTOR * noise, MIN_LEVEL)
        val quietLevel = max(QUIET_FACTOR * noise, MIN_LEVEL)
        val recentQuiet = recentMean < quietLevel

        // 1) Is there a buzz in the buffer? (a few seconds clearly above the noise: one tap is not enough)
        val seconds = secondMeans(snapshot)
        val loudSeconds = seconds.filter { it.second >= buzzLevel }
        logLevels(noise, seconds.maxOf { it.second }, loudSeconds.size)
        if (loudSeconds.size < MIN_LOUD_SECONDS) {
            quietNow = recentQuiet // no message in the buffer: quiet if the last seconds are quiet
            trimToLast(IDLE_KEEP_MS) // keep only the last few seconds (the start of the next message)
            return
        }
        val loud = loudSeconds.maxOf { it.second }
        quietNow = false // a message is on the table (even during its silent bits) until it has been read

        // 2) Still buzzing? Wait for the end of the message (unless it has gone on far too long).
        // On a weak table the faint bits of a message look like silence, so the buzz is never judged over
        // before one whole (shortest) frame has gone by since it started.
        val firstBuzzNanos = loudSeconds.first().first
        val spanMillis = (lastNanos - firstBuzzNanos) / 1_000_000
        val isQuiet = recentQuiet
        if ((!isQuiet || spanMillis < minFrameMillis) && spanMillis < maxFrameMillis) return

        // 3) Read it (only what comes from the first buzz on). Either way this buzz is used up.
        val heard = snapshot.filter { it.timeNanos >= firstBuzzNanos - LEAD_MS * 1_000_000 }
        val message = decoder.decodeMessage(heard)
        synchronized(samples) { samples.clear() }
        Log.d(TAG, "buzz over: %.1f s heard, loud %.3f, noise %.4f -> %s".format(spanMillis / 1000.0, loud, noise, describe(message)))
        if (message == null) return
        val type = FrameType.fromCode(message.type) ?: return
        if (!message.isIntact) {
            // A damaged message is dropped, so the sender resends. An ACK carries no text, only "from me to you":
            // the header alone is enough (TableManager checks it is the ACK we wait for), so a damaged ACK still counts.
            if (type != FrameType.ACK) return
            Log.d(TAG, "ACK with a failed CRC: the header is used, the text is ignored")
        }
        incoming.emit(Frame(type, message.from, message.to, message.text.trimEnd()))
    }

    // For the log, at most every 2 s and only when something shakes the phone: how close is it to being heard as a buzz?
    private var lastLevelLogMillis = 0L

    private fun logLevels(noise: Double, loudestSecond: Double, loudSeconds: Int) {
        val now = System.currentTimeMillis()
        if (loudestSecond < 1.15 * noise || now - lastLevelLogMillis < 2_000) return
        lastLevelLogMillis = now
        Log.d(TAG, "level: noise %.4f, loudest second %.4f (%.2fx), %d s above the buzz line".format(noise, loudestSecond, loudestSecond / noise, loudSeconds))
    }

    // Average buzz strength of every second of the recording: (start time, average)
    private fun secondMeans(snapshot: List<AccelerometerSample>): List<Pair<Long, Double>> {
        val first = snapshot.first().timeNanos
        return snapshot.groupBy { (it.timeNanos - first) / 1_000_000_000L }
            .map { (second, group) -> (first + second * 1_000_000_000L) to group.map { it.buzzStrength }.average() }
    }

    // For the log: what the decoder made of the buzz
    private fun describe(message: ReceivedMessage?) = message?.let {
        "type ${it.type} from seat ${it.from} to seat ${it.to} \"${it.text}\", CRC ${if (it.isIntact) "OK" else "FAILED (dropped)"}, ${it.fixedErrors} bits fixed"
    } ?: "no message found"

    private fun trimToLast(millis: Long) {
        synchronized(samples) {
            val last = samples.lastOrNull() ?: return
            val cutoff = last.timeNanos - millis * 1_000_000
            samples.removeAll { it.timeNanos < cutoff }
        }
    }

    /** Bits in a frame of this many letters (start pattern, header and text + CRC with Hamming), as the Encoder builds it. */
    private fun bitsFor(letters: Int) = encoder.encode("A".repeat(letters.coerceAtLeast(1)), from = 0, to = 0).length

    /** Person 2 (week 4): "Table quiet?" before sending. */
    override fun isQuiet(): Boolean = quietNow && !transmitting

    /** Person 2 (week 4): how long this frame buzzes, for the progress bar. */
    override fun buzzMillis(frame: Frame): Long =
        encoder.encode(frame.text, frame.from, frame.to, frame.type.code).length * bitLengthMillis

    override fun close() = sensorHub.stop()

    companion object {
        private const val TAG = "TableLink"
        private const val CHECK_EVERY_MS = 500L
        private const val AFTER_BUZZ_MS = 300L
        private const val MIN_LEVEL = 0.008       // never count anything under this as a buzz (J330F noise 0.007, Note 8 0.013)
        private const val BUZZ_FACTOR = 1.3       // a second is a buzz when its average is 1.3x the noise (messages measured 1.4-2.7x, idle 0.8-1.2x)
        private const val QUIET_FACTOR = 1.25     // quiet = the last QUIET_MS average is under 1.25x the noise
        private const val MIN_LOUD_SECONDS = 3    // so many seconds above the noise = a buzz, not a tap
        private const val QUIET_MS = 4_000L       // this long without a buzz = the message has ended (a message has silent bits, up to ~1.5 s in a row)
        private const val LEAD_MS = 1_000L        // keep this much before the first buzz when decoding
        private const val IDLE_KEEP_MS = 6_000L   // while silent, keep this much (the start of the next message)
    }
}