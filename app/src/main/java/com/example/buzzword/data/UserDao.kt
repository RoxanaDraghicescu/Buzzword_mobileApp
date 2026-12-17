package com.example.buzzword.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

/** The operations on the "users" table. (new) */
@Dao
interface UserDao {

    /** Sign up: adds an account and returns its id. */
    @Insert
    suspend fun add(user: User): Long

    /** Sign in: finds the account for this email (null = no such account). */
    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun findByEmail(email: String): User?

    /** On start: finds the account that stayed signed in. */
    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): User?
}