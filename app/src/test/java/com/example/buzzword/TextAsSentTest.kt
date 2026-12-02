package com.example.buzzword

import com.example.buzzword.errorcorrection.Hamming74
import com.example.buzzword.vibration.Decoder
import com.example.buzzword.vibration.Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks that the Write screen shows the text the same way Person 1's Encoder will send it. */
class TextAsSentTest {

    @Test
    fun lowercaseBecomesCapitals() {
        assertEquals("SEE YOU AT 8", ChatViewModel.textAsSent("See you at 8"))
    }

    @Test
    fun unknownCharactersBecomeQuestionMarks() {
        assertEquals("M?R", ChatViewModel.textAsSent("măr"))
        assertEquals(listOf('Ă'), ChatViewModel.unsupportedCharacters("măr"))
    }

    @Test
    fun normalTextHasNoUnsupportedCharacters() {
        assertTrue(ChatViewModel.unsupportedCharacters("Door code 4471!").isEmpty())
    }

    @Test
    fun matchesWhatTheDecoderReadsBack() {
        // Encode, undo Hamming on header and body, drop the CRC, turn the bits back into text: same as the preview.
        val text = "Hi Ana, 42?"
        val bits = Encoder().encode(text, from = 1, to = 2)
        val hamming = Hamming74()
        val header = hamming.decode(bits.drop(Decoder.START_PATTERN.length).take(Encoder.HEADER_SENT_BITS))
        val letters = header.substring(11, 16).toInt(2) + 1
        val body = hamming.decode(bits.drop(Decoder.START_PATTERN.length + Encoder.HEADER_SENT_BITS)).take(6 * letters + 16)
        val received = Encoder.bitsToText(body.dropLast(16))
        assertEquals(ChatViewModel.textAsSent(text), received)
    }

    @Test
    fun sendTimeGrowsWithTheText() {
        // 8 start bits + 28 header bits + (6 bits per letter + 16 CRC bits, 4 -> 7 by Hamming), each bit 200 ms
        val bodyBits = 6 * 2 + 16
        assertEquals((8 + Encoder.HEADER_SENT_BITS + (bodyBits + 3) / 4 * 7) * Decoder.BIT_LENGTH_MILLIS,
            ChatViewModel.sendMillis("HI"))
    }
}
