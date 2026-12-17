package com.example.buzzword.errorcorrection

// Does nothing: bits go out and come back as they are, so nothing is ever fixed
class NoCorrection : Corrector {
    override val fixedErrors = 0

    override fun encode(bits: String) = bits

    override fun decode(bits: String) = bits
}
