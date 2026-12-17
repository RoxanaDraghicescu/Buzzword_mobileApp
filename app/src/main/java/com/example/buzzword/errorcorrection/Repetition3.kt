package com.example.buzzword.errorcorrection

// Every bit is sent 3 times, the majority wins: 1 -> 111, and 101 is read as 1. Fixes 1 wrong bit per group of 3
class Repetition3 : Corrector {
    override var fixedErrors = 0   // groups where one copy was outvoted, in the last decode
        private set

    override fun encode(bits: String) = bits.map { "$it$it$it" }.joinToString("")

    override fun decode(bits: String): String {
        fixedErrors = 0
        return bits.chunked(3).filter { it.length == 3 }.map { group ->
            val ones = group.count { it == '1' }
            if (ones == 1 || ones == 2) fixedErrors++   // the copies disagree: one was wrong
            if (ones >= 2) '1' else '0'
        }.joinToString("")
    }
}
