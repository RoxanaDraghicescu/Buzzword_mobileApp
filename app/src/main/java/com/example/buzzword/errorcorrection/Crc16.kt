package com.example.buzzword.errorcorrection

import com.example.buzzword.vibration.Encoder

// Spots a broken message (can't fix it)
class Crc16 {

    // 16-bit check value
    private fun crcOf(bits: String): Int {
        var crc = 0xFFFF
        for (bit in bits) {
            val topBit = (crc shr 15) and 1
            crc = (crc shl 1) and 0xFFFF
            if (topBit != bit - '0') crc = crc xor 0x1021
        }
        return crc
    }

    // Append 16 check bits
    fun add(bits: String) = bits + Encoder.toBits(crcOf(bits), 16)

    // Last 16 bits still match
    fun check(bits: String): Boolean {
        if (bits.length < 16) return false
        return crcOf(bits.dropLast(16)) == bits.takeLast(16).toInt(2)
    }
}