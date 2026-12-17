package com.example.buzzword.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * An account, stored only on this phone (no internet).
 * The password itself is never stored: only its hash and the salt used to make it.
 * The unique index means the database itself refuses a second account with the same email.
 */
@Entity(tableName = "users", indices = [Index(value = ["email"], unique = true)])
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val email: String,
    val passwordHash: String,
    val salt: String,
)