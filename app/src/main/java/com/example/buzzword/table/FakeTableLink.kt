package com.example.buzzword.table

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.random.Random

/**
 * A pretend table, for testing on ONE phone (or the emulator) without vibrations.
 * Every message you send is "received" by the other phone, which confirms after ~1.5 s.
 * Sometimes the confirmation gets lost (ackLossChance), so you can see the resend and "Not delivered".
 */
class FakeTableLink(private val ackLossChance: Float = 0.3f) : TableLink {

    override val ackTimeoutMillis = 3_000L

    private val incoming = MutableSharedFlow<Frame>(extraBufferCapacity = 16)
    override val frames: Flow<Frame> = incoming

    /** Until this time, the pretend table is "busy" (someone else is buzzing). */
    @Volatile private var busyUntil = 0L

    override fun isQuiet(): Boolean = System.currentTimeMillis() >= busyUntil

    override fun buzzMillis(frame: Frame): Long = BUZZ_MS

    override suspend fun send(frame: Frame) {
        delay(BUZZ_MS) // pretend the buzzing takes time
        if (frame.type == FrameType.DATA && Random.nextFloat() >= ackLossChance) {
            delay(500)
            incoming.emit(Frame(FrameType.ACK, from = frame.to, to = frame.from))
        }
    }

    /** Pretends another phone sends us a message: the table is busy for 3 s, then the message arrives. */
    suspend fun simulateIncoming(from: Int, to: Int, text: String) {
        busyUntil = System.currentTimeMillis() + INCOMING_BUZZ_MS
        delay(INCOMING_BUZZ_MS)
        incoming.emit(Frame(FrameType.DATA, from, to, text))
    }

    companion object {
        private const val BUZZ_MS = 2_000L
        private const val INCOMING_BUZZ_MS = 3_000L
    }
}