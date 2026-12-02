package com.example.buzzword.table

/** Frame types, same numbers as Person 1's Encoder (0 HELLO, 1 DATA, 2 ACK, 3 NACK, 4 PAIR, 5 CONFIRM). */
enum class FrameType(val code: Int) {
    DATA(1),
    ACK(2);

    companion object {
        fun fromCode(code: Int): FrameType? = entries.find { it.code == code }
    }
}

/** One packet that travels through the table: what kind, from which seat, to which seat, the text. */
data class Frame(
    val type: FrameType,
    val from: Int,
    val to: Int,
    val text: String = "",
)