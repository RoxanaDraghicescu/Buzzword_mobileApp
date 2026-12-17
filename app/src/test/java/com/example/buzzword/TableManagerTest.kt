package com.example.buzzword

import com.example.buzzword.data.ReceivedMessage
import com.example.buzzword.data.ReceivedMessageDao
import com.example.buzzword.table.Frame
import com.example.buzzword.table.FrameType
import com.example.buzzword.table.TableLink
import com.example.buzzword.table.TableManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs on the computer. "Virtual time" makes the 3 s waits instant. */
class TableManagerTest {

    private val ana = Phone(1, "Ana")
    private val bob = Phone(2, "Bob")
    private val phones = listOf(ana, bob)

    /** A test table: remembers what was sent; can confirm automatically. */
    private class TestLink(private val autoAck: Boolean = false) : TableLink {
        override val ackTimeoutMillis = 3_000L
        var quiet = true // is anyone else buzzing on the test table?
        override fun isQuiet() = quiet
        val sent = mutableListOf<Frame>()
        val incoming = MutableSharedFlow<Frame>(extraBufferCapacity = 16)
        override val frames: Flow<Frame> = incoming

        override suspend fun send(frame: Frame) {
            sent += frame
            if (autoAck && frame.type == FrameType.DATA) {
                incoming.emit(Frame(FrameType.ACK, from = frame.to, to = frame.from))
            }
        }
    }

    /** A fake database table (the DAO is just an interface, so we can write our own). */
    private class FakeDao : ReceivedMessageDao {
        val saved = mutableListOf<ReceivedMessage>()
        override suspend fun add(message: ReceivedMessage): Long {
            saved += message
            return saved.size.toLong()
        }
        override fun getAll(): Flow<List<ReceivedMessage>> = flowOf(saved)
        override suspend fun delete(message: ReceivedMessage) {
            saved -= message
        }
    }

    @Test
    fun delivered_whenTheOtherPhoneConfirms() = runTest {
        val link = TestLink(autoAck = true)
        val manager = TableManager(link, FakeDao(), backgroundScope, ana, phones)
        runCurrent() // start listening to the table

        val delivered = manager.send(Message(ana, bob, "HI", Mode.OPEN, 0))

        assertTrue(delivered)
        assertEquals(1, link.sent.size)
        assertEquals(TableManager.SendState.Delivered(bob), manager.sendState.value)
    }

    @Test
    fun resends3Times_thenNotDelivered() = runTest {
        val link = TestLink(autoAck = false) // nobody answers
        val manager = TableManager(link, FakeDao(), backgroundScope, ana, phones)
        runCurrent()

        val delivered = manager.send(Message(ana, bob, "HI", Mode.OPEN, 0))

        assertFalse(delivered)
        assertEquals(TableManager.MAX_ATTEMPTS, link.sent.size)
        assertEquals(TableManager.SendState.NotDelivered(bob), manager.sendState.value)
    }

    @Test
    fun messageForAnotherPhone_isIgnored() = runTest {
        val link = TestLink()
        val dao = FakeDao()
        TableManager(link, dao, backgroundScope, ana, phones)
        runCurrent()

        link.incoming.emit(Frame(FrameType.DATA, from = 2, to = 3, text = "NOT FOR ANA"))
        runCurrent()

        assertTrue(dao.saved.isEmpty())
        assertTrue(link.sent.isEmpty()) // no ACK either
    }

    @Test
    fun messageForMe_isConfirmedAndSavedOnce() = runTest {
        val link = TestLink()
        val dao = FakeDao()
        TableManager(link, dao, backgroundScope, ana, phones)
        runCurrent()

        val frame = Frame(FrameType.DATA, from = 2, to = 1, text = "HELLO")
        link.incoming.emit(frame)
        link.incoming.emit(frame) // Bob resends (he missed our first ACK)
        runCurrent()

        assertEquals(1, dao.saved.size)
        assertEquals("Bob", dao.saved[0].sender)
        assertEquals(2, link.sent.count { it.type == FrameType.ACK }) // confirmed both times
    }

    @Test
    fun waitsForAQuietTable_beforeBuzzing() = runTest {
        val link = TestLink(autoAck = true).apply { quiet = false } // someone else is buzzing
        val manager = TableManager(link, FakeDao(), backgroundScope, ana, phones)
        runCurrent()

        val sending = launch { manager.send(Message(ana, bob, "HI", Mode.OPEN, 0)) }
        advanceTimeBy(10_000) // 10 s of (virtual) waiting

        assertTrue(link.sent.isEmpty()) // nothing buzzed while the table was busy
        assertTrue(manager.sendState.value is TableManager.SendState.WaitingForQuiet)

        link.quiet = true // the other phone has finished
        sending.join()

        assertEquals(1, link.sent.size)
        assertEquals(TableManager.SendState.Delivered(bob), manager.sendState.value)
    }
}