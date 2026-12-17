package com.example.buzzword.vibration

import com.example.buzzword.errorcorrection.Crc16
import com.example.buzzword.errorcorrection.Hamming74
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

// What the receiver got
data class ReceivedMessage(
    val type: Int,   // Encoder.TYPE_DATA, 2 = ACK, ...
    val from: Int,
    val to: Int,
    val text: String,
    val isIntact: Boolean,
    val fixedErrors: Int,
)

// What the receiver listens with: both (normal), or one of them alone (to compare them on a recording)
enum class Use { BOTH, FEEL, HEAR }

// Receiver (class diagram): buzz strength -> bits. Feels the buzz (accelerometer) and hears it (microphone)
class Decoder(
    private val bitLengthMillis: Long = BIT_LENGTH_MILLIS,
    private val use: Use = Use.BOTH,
) {

    companion object {
        const val START_PATTERN = "10101100"
        const val BIT_LENGTH_MILLIS = 200L   // chosen from tests (spec suggests 100)
        private const val MAX_START_ERRORS = 2   // start bits allowed to be wrong (the first pulse is often much louder)
        private val OFFSETS = (-120..120 step 5).sortedBy { abs(it) }   // nearest first
        private const val MIN_FEEL_SCORE = 0.003   // 1s vs 0s of the start pattern: under this = no buzz felt
        private const val MIN_HEAR_SCORE = 0.002   // same for the sound (its numbers are smaller)
    }

    // One recording: times and strengths, with quick averages of any time window
    // (running totals, because phones give 100-460 samples per second)
    private class Signal(samples: List<AccelerometerSample>, value: (AccelerometerSample) -> Float) {
        val times = samples.map { (it.timeNanos - samples.first().timeNanos) / 1e6 }   // ms
        private val totals = DoubleArray(samples.size + 1)

        init {
            for (i in samples.indices) totals[i + 1] = totals[i] + value(samples[i])
        }

        private fun indexAt(ms: Double) = times.binarySearch(ms).let { if (it >= 0) it else -it - 1 }

        fun average(from: Double, to: Double): Double {
            val a = indexAt(from)
            val b = indexAt(to)
            return if (b > a) (totals[b] - totals[a]) / (b - a) else 0.0
        }
    }

    // One way of sensing the buzz: the felt one or the heard one
    private class Channel(val signal: Signal, val minScore: Double)

    // The channels to read. The sound is used only if the microphone gave something (it needs the permission)
    private fun channelsOf(samples: List<AccelerometerSample>): List<Channel> {
        val channels = ArrayList<Channel>()
        if (use != Use.HEAR) channels.add(Channel(Signal(samples) { it.buzzStrength }, MIN_FEEL_SCORE))
        if (use != Use.FEEL && samples.any { it.soundStrength > 0f }) {
            channels.add(Channel(Signal(samples) { it.soundStrength }, MIN_HEAR_SCORE))
        }
        return channels
    }

    // Average buzz in the middle 60% of one bit
    private fun bitStrength(signal: Signal, start: Double, bitIndex: Int) =
        signal.average(start + (bitIndex + 0.2) * bitLengthMillis, start + (bitIndex + 0.8) * bitLengthMillis)

    // Average strength of the start pattern's 1s (or 0s)
    private fun averageOf(signal: Signal, start: Double, bit: Char) =
        START_PATTERN.indices.filter { START_PATTERN[it] == bit }.map { bitStrength(signal, start, it) }.average()

    // Line between 1 and 0 on a log scale (a start 10x louder than the rest doesn't pull it up)
    private fun logThreshold(levels: List<Double>): Double {
        val logs = levels.map { ln(max(it, 1e-6)) }
        var line = (logs.max() + logs.min()) / 2
        repeat(10) {
            val high = logs.filter { it >= line }
            val low = logs.filter { it < line }
            if (high.isEmpty() || low.isEmpty()) return exp(line)
            line = (high.average() + low.average()) / 2
        }
        return exp(line)
    }

    // One bit from what each channel measured: (level, line between 1 and 0).
    // Both say the same = that is the bit. They disagree = the one furthest from its line wins (on a log scale,
    // so the two different units do not matter)
    private fun vote(measures: List<Pair<Double, Double>>): Char {
        val says = measures.map { (level, line) -> level >= line }
        if (says.all { it == says[0] }) return if (says[0]) '1' else '0'
        val strongest = measures.maxBy { (level, line) -> abs(ln(max(level, 1e-6) / max(line, 1e-6))) }
        return if (strongest.first >= strongest.second) '1' else '0'
    }

    // Start pattern + bitCount bits, read from this start.
    // Line between 1 and 0 = halfway between the pattern's 1s and 0s, or (logScale) the middle of all the bits on a log scale
    private fun readBits(channels: List<Channel>, start: Double, bitCount: Int, logScale: Boolean = false): String {
        val total = START_PATTERN.length + bitCount
        val readings = channels.map { channel ->
            val levels = (0 until total).map { bitStrength(channel.signal, start, it) }
            val line = if (logScale) logThreshold(levels)
            else (averageOf(channel.signal, start, '1') + averageOf(channel.signal, start, '0')) / 2
            levels to line
        }
        return (0 until total).map { bit -> vote(readings.map { (levels, line) -> levels[bit] to line }) }.joinToString("")
    }

    // Possible starts from all channels, earliest first (two channels often find the same start: keep one)
    private fun peakStarts(channels: List<Channel>, bitCount: Int): List<Double> {
        val merged = ArrayList<Double>()
        for (peak in channels.flatMap { peakStarts(it, bitCount) }.sorted()) {
            if (merged.isEmpty() || peak - merged.last() > 100) merged.add(peak)
        }
        return merged
    }

    // Peaks of the start score (at least 40% of the best), earliest first. Empty if there is no buzz
    private fun peakStarts(channel: Channel, bitCount: Int): List<Double> {
        val signal = channel.signal
        // Score every start (every 5 ms): 1s much stronger than 0s = good
        val lastStart = signal.times.last() - (START_PATTERN.length + bitCount) * bitLengthMillis
        val starts = generateSequence(0.0) { it + 5 }.takeWhile { it <= lastStart }.toList()
        val scores = starts.map { averageOf(signal, it, '1') - averageOf(signal, it, '0') }
        val bestScore = scores.maxOrNull() ?: return emptyList()
        if (bestScore < channel.minScore) return emptyList()   // no buzz
        val peaks = ArrayList<Double>()
        var i = 0
        while (i < scores.size) {
            if (scores[i] < 0.4 * bestScore) {
                i++
                continue
            }
            var end = i
            while (end + 1 < scores.size && scores[end + 1] >= 0.4 * bestScore) end++
            peaks.add(starts[(i..end).maxBy { scores[it] }])
            i = end + 1
        }
        return peaks
    }

    // Returns start pattern + bitCount bits, or null if no start pattern
    fun decode(samples: List<AccelerometerSample>, bitCount: Int): String? {
        if (samples.isEmpty()) return null
        val channels = channelsOf(samples)
        if (channels.isEmpty()) return null
        // First peak that really reads 1010 1100: skips bumps (pressing Start) and look-alikes in the text
        val start = peakStarts(channels, bitCount).firstOrNull { readBits(channels, it, 0) == START_PATTERN } ?: return null
        return readBits(channels, start, bitCount)
    }

    // Reads a whole message at this start (header, then text + CRC). Null if it can't be a message
    private fun readMessage(channels: List<Channel>, start: Double, logScale: Boolean): ReceivedMessage? {
        val hamming = Hamming74()
        val startLength = START_PATTERN.length
        // 1) Header
        val headerSent = readBits(channels, start, Encoder.HEADER_SENT_BITS, logScale)
        if (START_PATTERN.indices.count { headerSent[it] != START_PATTERN[it] } > MAX_START_ERRORS) return null
        val header = hamming.decode(headerSent.drop(startLength)).take(Encoder.HEADER_BITS)
        var fixedErrors = hamming.fixedErrors
        val letterCount = header.substring(11, 16).toInt(2) + 1
        // 2) Body = text + CRC
        val bodyBits = 6 * letterCount + 16
        val bodySent = (bodyBits + 3) / 4 * 7   // after Hamming
        val frameBits = startLength + Encoder.HEADER_SENT_BITS + bodySent
        if (start + frameBits * bitLengthMillis > channels[0].signal.times.last()) return null   // recording too short
        val frame = readBits(channels, start, Encoder.HEADER_SENT_BITS + bodySent, logScale)
        val body = hamming.decode(frame.drop(startLength + Encoder.HEADER_SENT_BITS)).take(bodyBits)
        fixedErrors += hamming.fixedErrors
        // 3) CRC over header + body says if it's intact
        return ReceivedMessage(
            type = header.substring(0, 3).toInt(2),
            from = header.substring(3, 7).toInt(2),
            to = header.substring(7, 11).toInt(2),
            text = Encoder.bitsToText(body.dropLast(16)),
            isIntact = Crc16().check(header + body),
            fixedErrors = fixedErrors
        )
    }

    // Whole message. The start can be off by a bit and the first pulse much louder than the rest,
    // so try starts around each peak and two ways of setting the line between 1 and 0: the CRC decides
    fun decodeMessage(samples: List<AccelerometerSample>): ReceivedMessage? {
        if (samples.isEmpty()) return null
        val channels = channelsOf(samples)
        if (channels.isEmpty()) return null
        var damaged: ReceivedMessage? = null   // best guess if no start gives a message with a good CRC
        for (peak in peakStarts(channels, Encoder.HEADER_SENT_BITS)) {
            for (offset in OFFSETS) {
                for (logScale in listOf(false, true)) {
                    val message = readMessage(channels, peak + offset, logScale) ?: continue
                    if (message.isIntact) return message
                    if (damaged == null) damaged = message
                }
            }
        }
        return damaged
    }
}
