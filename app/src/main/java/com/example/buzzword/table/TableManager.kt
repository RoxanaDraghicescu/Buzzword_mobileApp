package com.example.buzzword.table

import com.example.buzzword.Message
import com.example.buzzword.Phone
import com.example.buzzword.data.ReceivedMessage
import com.example.buzzword.data.ReceivedMessageDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Table manager" (component + class diagram). Sends a message and waits for the confirmation buzz,
 * resends if needed, answers messages meant for this phone and saves them in the history.
 */
class TableManager(
    private val link: TableLink,
    private val history: ReceivedMessageDao,
    scope: CoroutineScope,
    var me: Phone,
    private val phones: List<Phone>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** What the sender sees on screen. */
    sealed interface SendState {
        data object Idle : SendState
        data class Sending(val to: Phone, val attempt: Int) : SendState
        data class Delivered(val to: Phone) : SendState
        data class NotDelivered(val to: Phone) : SendState
    }

    private val _sendState = MutableStateFlow<SendState>(SendState.Idle)
    val sendState: StateFlow<SendState> = _sendState.asStateFlow()

    /** Each new message for this phone, as it arrives (for the live display on Receive). */
    private val _received = MutableSharedFlow<ReceivedMessage>(extraBufferCapacity = 8)
    val received: SharedFlow<ReceivedMessage> = _received.asSharedFlow()

    private val sendLock = Mutex() // one message at a time
    private var waitingFor: PendingAck? = null
    private var lastSaved: LastSaved? = null

    private class PendingAck(val from: Int) {
        val done = CompletableDeferred<Unit>()
    }

    private data class LastSaved(val from: Int, val text: String, val time: Long)

    init {
        // Listen to the table for as long as the app runs.
        scope.launch { link.frames.collect { onFrameReceived(it) } }
    }

    /** Sends a message, waits for the ACK, resends up to MAX_ATTEMPTS times. True = delivered. */
    suspend fun send(message: Message): Boolean = sendLock.withLock {
        val frame = Frame(FrameType.DATA, me.id, message.recipient.id, message.text)
        val pending = PendingAck(from = message.recipient.id)
        waitingFor = pending // set BEFORE sending, so an early ACK is not missed
        try {
            for (attempt in 1..MAX_ATTEMPTS) {
                _sendState.value = SendState.Sending(message.recipient, attempt)
                sendFrame(frame) // returns when the buzzing is finished
                val confirmed = withTimeoutOrNull(link.ackTimeoutMillis) { pending.done.await() } != null
                if (confirmed) {
                    _sendState.value = SendState.Delivered(message.recipient)
                    return@withLock true
                }
            }
            _sendState.value = SendState.NotDelivered(message.recipient)
            false
        } finally {
            waitingFor = null
        }
    }

    /** Class diagram: hands the frame to the table. */
    suspend fun sendFrame(frame: Frame) = link.send(frame)

    /** Class diagram: called for every frame felt through the table. */
    suspend fun onFrameReceived(frame: Frame) {
        if (frame.to != me.id) return // "For me?" (activity diagram): no, so ignore it

        when (frame.type) {
            FrameType.ACK -> {
                val pending = waitingFor
                if (pending != null && pending.from == frame.from) pending.done.complete(Unit)
            }
            FrameType.DATA -> {
                // The sender resends if it misses our ACK; don't save the same message twice.
                val previous = lastSaved
                val isRepeat = previous != null && previous.from == frame.from &&
                        previous.text == frame.text && now() - previous.time < DUPLICATE_WINDOW_MS
                if (!isRepeat) {
                    lastSaved = LastSaved(frame.from, frame.text, now())
                    val message = ReceivedMessage(sender = nameOf(frame.from), text = frame.text)
                    history.add(message) // save and show first...
                    _received.emit(message)
                }
                sendFrame(Frame(FrameType.ACK, me.id, frame.from)) // ...then buzz back (takes a few seconds)
            }
        }
    }

    private fun nameOf(id: Int): String = phones.find { it.id == id }?.name ?: "Phone $id"

    companion object {
        const val MAX_ATTEMPTS = 3
        const val DUPLICATE_WINDOW_MS = 60_000L
    }
}