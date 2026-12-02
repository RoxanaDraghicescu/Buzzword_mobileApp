package com.example.buzzword.table

import kotlinx.coroutines.flow.Flow

/**
 * The meeting point between the two halves of the app:
 * TableManager (Person 2) decides WHAT to send and what to do with what arrives;
 * the link turns frames into buzzes and back, using Person 1's Encoder, VibrationMotor, SensorHub, Decoder.
 */
interface TableLink {

    /** How long to wait for the confirmation after our message has finished buzzing. */
    val ackTimeoutMillis: Long

    /** Buzzes one frame through the table. Returns only when the buzzing is finished. */
    suspend fun send(frame: Frame)

    /** Every frame felt through the table. */
    val frames: Flow<Frame>

    /** Stop listening (the app is closing). */
    fun close() {}
}