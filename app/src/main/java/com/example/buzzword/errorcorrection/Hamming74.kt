package com.example.buzzword.errorcorrection

// 4 bits -> 7 bits, fixes 1 wrong bit per block
class Hamming74 : Corrector {
    private val interleaver = Interleaver(7)
    override var fixedErrors = 0   // repaired in last decode
        private set

    // d1 d2 d3 d4 -> p1 p2 d1 p3 d2 d3 d4
    private fun encodeBlock(data: String): String {
        val d1 = data[0] - '0'
        val d2 = data[1] - '0'
        val d3 = data[2] - '0'
        val d4 = data[3] - '0'
        val p1 = d1 xor d2 xor d4   // covers 1, 3, 5, 7
        val p2 = d1 xor d3 xor d4   // covers 2, 3, 6, 7
        val p3 = d2 xor d3 xor d4   // covers 4, 5, 6, 7
        return "$p1$p2$d1$p3$d2$d3$d4"
    }

    // Find the wrong bit, flip it, keep the data
    private fun decodeBlock(block: String): String {
        val bit = block.map { it - '0' }.toMutableList()
        val check1 = bit[0] xor bit[2] xor bit[4] xor bit[6]
        val check2 = bit[1] xor bit[2] xor bit[5] xor bit[6]
        val check3 = bit[3] xor bit[4] xor bit[5] xor bit[6]
        val wrongPosition = check1 + 2 * check2 + 4 * check3   // 0 = no error
        if (wrongPosition != 0) {
            bit[wrongPosition - 1] = 1 - bit[wrongPosition - 1]
            fixedErrors++
        }
        return "${bit[2]}${bit[4]}${bit[5]}${bit[6]}"
    }

    // Pad, protect, mix
    override fun encode(bits: String): String {
        val padded = bits.padEnd((bits.length + 3) / 4 * 4, '0')
        val blocks = padded.chunked(4).joinToString("") { encodeBlock(it) }
        return interleaver.mix(blocks)
    }

    // Unmix, repair
    override fun decode(bits: String): String {
        fixedErrors = 0
        return interleaver.unmix(bits).chunked(7).joinToString("") { decodeBlock(it) }
    }
}