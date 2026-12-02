package com.example.buzzword.vibration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderTest {

    private val data = "0001001011011101"
    private val ms = Decoder.BIT_LENGTH_MILLIS

    // Fake recording: 100 samples per second, motor on for 70% of every 1-bit
    private fun recording(bits: String, buzzStartMillis: Long, totalMillis: Long = 8000): List<AccelerometerSample> =
        (0..totalMillis step 10).map { t ->
            val index = (t - buzzStartMillis) / ms
            val inside = (t - buzzStartMillis) % ms
            val on = t >= buzzStartMillis && index < bits.length &&
                    bits[index.toInt()] == '1' && inside < ms * 7 / 10
            AccelerometerSample(t * 1_000_000, 0f, 0f, 0f, if (on) 0.2f else 0.005f)
        }

    @Test
    fun readsTheStartPatternAndTheData() {
        val sent = Decoder.START_PATTERN + data
        assertEquals(sent, Decoder().decode(recording(sent, 1200), data.length))
    }

    @Test
    fun worksWhenTheBuzzStartsLate() {
        val sent = Decoder.START_PATTERN + data
        assertEquals(sent, Decoder().decode(recording(sent, 1735), data.length))
    }

    @Test
    fun silence_givesNull() {
        assertNull(Decoder().decode(recording("", 0), data.length))
    }

    @Test
    fun anyOtherStart_givesNull() {
        val sent = "11110000" + data
        assertNull(Decoder().decode(recording(sent, 1200), data.length))
    }

    // Whole message: header, text and CRC (120 bits = 24 s, so the fake recording is longer)
    @Test
    fun readsAWholeMessage() {
        val frame = Encoder().encode("HELLO", from = 1, to = 2)
        val message = Decoder().decodeMessage(recording(frame, 1200, 30000))
        assertEquals(
            ReceivedMessage(type = Encoder.TYPE_DATA, from = 1, to = 2, text = "HELLO", isIntact = true, fixedErrors = 0),
            message
        )
    }

    // A confirmation (ACK) has its own type, so the table can tell it from a message
    @Test
    fun readsTheFrameType() {
        val ack = Encoder().encode("", from = 2, to = 1, type = 2)
        val message = Decoder().decodeMessage(recording(ack, 1200, 30000))
        assertEquals(2, message?.type)
        assertEquals(2, message?.from)
        assertEquals(1, message?.to)
    }

    // One wrong bit in the text: Hamming fixes it and the CRC still says intact
    @Test
    fun fixesOneWrongBitInAMessage() {
        val frame = Encoder().encode("HELLO", from = 1, to = 2)
        val wrong = if (frame[60] == '1') '0' else '1'
        val damaged = frame.substring(0, 60) + wrong + frame.substring(61)
        val message = Decoder().decodeMessage(recording(damaged, 1200, 30000))
        assertEquals("HELLO", message?.text)
        assertTrue(message!!.isIntact)
        assertEquals(1, message.fixedErrors)
    }

    // Real recordings: the first pulses are 4x louder than the rest (levels from a real S25 recording)
    @Test
    fun readsAMessageWhoseStartIsMuchLouder() {
        val frame = Encoder().encode("HELLO", from = 1, to = 2)
        val loudStart = listOf(0.211, 0.057, 0.134, 0.036, 0.087, 0.044, 0.026, 0.011)   // for 1 0 1 0 1 1 0 0
        val levels = frame.mapIndexed { i, bit -> if (i < 8) loudStart[i] else if (bit == '1') 0.05 else 0.012 }
        val samples = (0L..30000L step 10).map { t ->
            val index = (t - 2400) / ms
            val level = if (t >= 2400 && index < levels.size) levels[index.toInt()] else 0.0
            AccelerometerSample(t * 1_000_000, 0f, 0f, 0f, level.toFloat())
        }
        val message = Decoder().decodeMessage(samples)
        assertEquals("HELLO", message?.text)
        assertTrue(message!!.isIntact)
    }

    // Pressing Start bumps the phone before the message: it must not be taken for the start
    @Test
    fun aBumpBeforeTheMessageIsSkipped() {
        val frame = Encoder().encode("HELLO", from = 1, to = 2)
        val samples = recording(frame, 2400, 30000).map {
            if (it.timeNanos < 150_000_000L) it.copy(buzzStrength = 0.2f) else it
        }
        val message = Decoder().decodeMessage(samples)
        assertEquals("HELLO", message?.text)
        assertTrue(message!!.isIntact)
    }

    // A weak sender: the buzz is only about 3x the noise, like the S25 felt by the J330F
    @Test
    fun aFaintBuzzIsStillRead() {
        val sent = Decoder.START_PATTERN + data
        val samples = recording(sent, 1200).map { it.copy(buzzStrength = if (it.buzzStrength > 0.1f) 0.018f else 0.006f) }
        assertEquals(sent, Decoder().decode(samples, data.length))
    }

    // A hard tap at the end (pressing Stop) is louder than the buzz, and must not break the reading
    @Test
    fun aLoudTapAtTheEnd_doesNotBreakIt() {
        val frame = Encoder().encode("HELLO", from = 1, to = 2)
        val samples = recording(frame, 1200, 14000).map {
            if (it.timeNanos in 13_000_000_000L..13_030_000_000L) it.copy(buzzStrength = 1.0f) else it
        }
        assertEquals(frame.take(24), Decoder().decode(samples, 16))
    }

    // Levels from a real recording, with a look-alike ("00101100") of the start pattern later on
    @Test
    fun readsTheRealStartWhenALookAlikeFollows() {
        val real = listOf(0.15, 0.05, 0.15, 0.07, 0.20, 0.19, 0.06, 0.00)
        val lookAlike = listOf(0.00, 0.01, 0.18, 0.06, 0.22, 0.23, 0.04, 0.01)
        val levels = real + List(20) { 0.0 } + lookAlike + List(20) { 0.0 }
        val samples = (0L..14000L step 10).map { t ->
            val index = (t - 1200) / ms
            val level = if (t >= 1200 && index < levels.size) levels[index.toInt()] else 0.0
            AccelerometerSample(t * 1_000_000, 0f, 0f, 0f, level.toFloat())
        }
        val bits = Decoder().decode(samples, 16)
        assertEquals(Decoder.START_PATTERN + "00000000" + "00000000", bits)
    }
}
