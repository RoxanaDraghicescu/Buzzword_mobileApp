package com.example.buzzword.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The app's local database, the file "buzzword.db" on the phone.
 * Version 2 added received_messages, version 3 adds users (sign up / sign in).
 * Each migration adds the new table WITHOUT deleting the data already on the phone.
 */
@Database(
    entities = [SavedMessage::class, ReceivedMessage::class, User::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun savedMessageDao(): SavedMessageDao
    abstract fun receivedMessageDao(): ReceivedMessageDao
    abstract fun userDao(): UserDao

    companion object {
        /** From version 1 to 2: the history of received messages. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `received_messages` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`sender` TEXT NOT NULL, " +
                            "`text` TEXT NOT NULL, " +
                            "`receivedAt` INTEGER NOT NULL)"
                )
            }
        }

        /** From version 2 to 3: the accounts, with one account per email (unique index). */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `users` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`email` TEXT NOT NULL, " +
                            "`passwordHash` TEXT NOT NULL, " +
                            "`salt` TEXT NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_users_email` ON `users` (`email`)")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "buzzword.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
    }
}