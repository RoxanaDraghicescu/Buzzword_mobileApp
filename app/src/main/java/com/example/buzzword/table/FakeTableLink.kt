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

    override suspend fun send(frame: Frame) {
        delay(1_000) // pretend the buzzing takes time
        if (frame.type == FrameType.DATA && Random.nextFloat() >= ackLossChance) {
            delay(500)
            incoming.emit(Frame(FrameType.ACK, from = frame.to, to = frame.from))
        }
    }

    /** Pretends another phone sent us a message. */
    suspend fun simulateIncoming(from: Int, to: Int, text: String) {
        incoming.emit(Frame(FrameType.DATA, from, to, text))
    }
}