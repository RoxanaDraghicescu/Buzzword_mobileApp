package com.example.buzzword.errorcorrection

// Any error correction method
interface Corrector {
    fun encode(bits: String): String   // add extra bits
    fun decode(bits: String): String   // repair with them
}