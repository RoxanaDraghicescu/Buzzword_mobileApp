package com.example.buzzword

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.buzzword.data.AppDatabase
import com.example.buzzword.data.ReceivedMessage
import com.example.buzzword.table.FakeTableLink
import com.example.buzzword.table.TableLink
import com.example.buzzword.table.TableManager
import com.example.buzzword.table.VibrationTableLink
import com.example.buzzword.vibration.Decoder
import com.example.buzzword.vibration.Encoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Chat state from the class diagram, shared by all screens (created once in MainActivity). */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    // TODO week 6: replace with the phones that announce themselves on the table.
    // The id is the seat number in the frame (4 bits, so 0-15).
    val allPhones = listOf(Phone(1, "Ana"), Phone(2, "Bob"), Phone(3, "Cris"))

    // Which phone THIS one is. Saved, so it is remembered after closing the app.
    private val prefs = application.getSharedPreferences("buzzword", Context.MODE_PRIVATE)
    private val _me = MutableStateFlow(allPhones.find { it.id == prefs.getInt(KEY_ME, 1) } ?: allPhones.first())
    val me: StateFlow<Phone> = _me.asStateFlow()

    /** The OTHER phones at the table (the ones you can send to). */
    private val _phones = MutableStateFlow(allPhones.filter { it.id != _me.value.id })
    val phones: StateFlow<List<Phone>> = _phones.asStateFlow()

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    var mode: Mode = Mode.OPEN

    /** true = pretend table on one phone; false = real buzzes (needs two real phones). */
    val isSimulatedTable = USE_SIMULATED_TABLE

    private val link: TableLink =
        if (isSimulatedTable) FakeTableLink() else VibrationTableLink(application, viewModelScope)

    private val tableManager = TableManager(
        link = link,
        history = AppDatabase.getInstance(application).receivedMessageDao(),
        scope = viewModelScope,
        me = _me.value,
        phones = allPhones,
    )

    val sendState: StateFlow<TableManager.SendState> = tableManager.sendState
    val received: SharedFlow<ReceivedMessage> = tableManager.received

    fun send(text: String, recipient: Phone) {
        val message = Message(_me.value, recipient, text.trim(), mode, counter = System.currentTimeMillis())
        _messages.update { it + message }
        viewModelScope.launch { tableManager.send(message) }
    }

    fun setMe(phone: Phone) {
        prefs.edit().putInt(KEY_ME, phone.id).apply()
        _me.value = phone
        _phones.value = allPhones.filter { it.id != phone.id }
        tableManager.me = phone
    }

    /** TEST ONLY: pretends another phone sent us a message (only on the simulated table). */
    fun simulateIncoming() {
        val fake = link as? FakeTableLink ?: return
        val from = _phones.value.random()
        val text = listOf("WIFI: TABLE42", "SEE YOU AT 8", "PASS THE SALT", "DOOR CODE 4471").random()
        viewModelScope.launch { fake.simulateIncoming(from.id, _me.value.id, text) }
    }

    fun pair(code: String) {
        // TODO week 5: call Pairing.pair(code)
    }

    override fun onCleared() {
        link.close() // stop the accelerometer
    }

    companion object {
        private const val KEY_ME = "my_phone_id"

        /** true = test on one phone / emulator. Set to false for the real two-phone demo. */
        const val USE_SIMULATED_TABLE = true

        /** Letters Person 1's Encoder can't send (they arrive as '?'), e.g. "ă". */
        fun unsupportedCharacters(text: String): List<Char> =
            text.uppercase().filter { it !in Encoder.ALPHABET }.toList().distinct()

        /** What the other phone will read: capitals only, unknown letters become '?'. */
        fun textAsSent(text: String): String =
            text.uppercase().map { if (it in Encoder.ALPHABET) it else '?' }.joinToString("")

        /** How long the message buzzes: start pattern + header + 6 bits per letter. */
        fun sendMillis(text: String): Long {
            val letters = text.length.coerceIn(1, 32)
            val bits = Decoder.START_PATTERN.length + Encoder.HEADER_BITS + 6 * letters
            return bits * Decoder.BIT_LENGTH_MILLIS
        }
    }
}

/** A phone at the table (class diagram). */
data class Phone(val id: Int, val name: String)

/** Open = plain message, Secure = locked message (class diagram). */
enum class Mode { OPEN, SECURE }

/** One message sent across the table (class diagram). */
data class Message(
    val sender: Phone,
    val recipient: Phone,
    val text: String,
    val mode: Mode,
    val counter: Long,
)