package com.example.buzzword.errorcorrection

// Any error correction method
interface Corrector {
    fun encode(bits: String): String   // add extra bits
    fun decode(bits: String): String   // repair with them
    val fixedErrors: Int               // wrong bits repaired in the last decode (shown on the receiver)
}