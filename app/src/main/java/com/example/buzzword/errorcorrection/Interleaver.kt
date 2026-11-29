package com.example.buzzword.errorcorrection

// Spreads a bump over many blocks
class Interleaver(private val blockSize: Int = 7) {

    // Rows in, columns out
    fun mix(bits: String): String {
        if (bits.isEmpty()) return ""
        val rows = bits.chunked(blockSize)
        val result = StringBuilder()
        for (column in 0 until blockSize) {
            for (row in rows) result.append(row[column])
        }
        return result.toString()
    }

    // Columns back to rows
    fun unmix(bits: String): String {
        if (bits.isEmpty()) return ""
        val columns = bits.chunked(bits.length / blockSize)
        val result = StringBuilder()
        for (row in 0 until columns[0].length) {
            for (column in columns) result.append(column[row])
        }
        return result.toString()
    }
}