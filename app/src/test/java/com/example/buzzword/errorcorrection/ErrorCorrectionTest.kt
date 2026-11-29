package com.example.buzzword.errorcorrection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// Flip bits on purpose, check they get fixed or caught
class ErrorCorrectionTest {
    private val random = Random(42)

    // Random message
    private fun randomBits(count: Int) = (1..count).map { if (random.nextBoolean()) '1' else '0' }.joinToString("")

    // Break one bit
    private fun flip(bits: String, position: Int) =
        bits.substring(0, position) + (if (bits[position] == '1') '0' else '1') + bits.substring(position + 1)

    @Test
    fun crcPassesAGoodMessage() {
        val crc = Crc16()
        assertTrue(crc.check(crc.add(randomBits(40))))
    }

    @Test
    fun crcSpotsAnyOneWrongBit() {
        val crc = Crc16()
        val sent = crc.add(randomBits(40))
        for (position in sent.indices) assertFalse(crc.check(flip(sent, position)))
    }

    @Test
    fun interleaverUndoesItself() {
        val bits = randomBits(70)
        assertEquals(bits, Interleaver().unmix(Interleaver().mix(bits)))
    }

    @Test
    fun hammingFixesOneWrongBitAnywhere() {
        val hamming = Hamming74()
        repeat(200) {
            val data = randomBits(40)
            val sent = hamming.encode(data)
            val received = flip(sent, random.nextInt(sent.length))
            assertEquals(data, hamming.decode(received).take(data.length))
            assertEquals(1, hamming.fixedErrors)
        }
    }

    @Test
    fun interleavingFixesABumpOf7BitsInARow() {
        val hamming = Hamming74()
        val data = randomBits(40)
        var received = hamming.encode(data)
        val bumpStart = random.nextInt(received.length - 7)
        for (position in bumpStart until bumpStart + 7) received = flip(received, position)
        assertEquals(data, hamming.decode(received).take(data.length))
    }

    @Test
    fun crcSpotsAMessageHammingCouldNotFix() {
        val hamming = Hamming74()
        val crc = Crc16()
        val data = crc.add(randomBits(40))
        var received = hamming.encode(data)
        val rows = received.length / 7
        received = flip(received, 0)      // 2 errors
        received = flip(received, rows)   // in the same block
        val repaired = hamming.decode(received).take(data.length)
        assertFalse(crc.check(repaired))  // caught -> resend
    }
}