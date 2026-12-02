package com.example.buzzword

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.buzzword.data.AppDatabase
import com.example.buzzword.data.ReceivedMessage
import com.example.buzzword.data.ReceivedMessageDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Holds the history of received messages for the Receive screen. New ones are saved by TableManager. */
class ReceivedMessagesViewModel(private val dao: ReceivedMessageDao) : ViewModel() {

    val history: StateFlow<List<ReceivedMessage>> = dao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun delete(message: ReceivedMessage) {
        viewModelScope.launch { dao.delete(message) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                ReceivedMessagesViewModel(AppDatabase.getInstance(app).receivedMessageDao())
            }
        }
    }
}