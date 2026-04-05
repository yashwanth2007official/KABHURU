package com.yourname.yash.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.yourname.yash.data.local.dao.*
import com.yourname.yash.data.local.entities.*

@Database(
    entities = [UserLocal::class, ContactLocal::class, MessageLocal::class, MeshPacketLocal::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun contactDao(): ContactDao
    abstract fun messageDao(): MessageDao
    abstract fun meshPacketDao(): MeshPacketDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "kabhuru_database"
                )
                .fallbackToDestructiveMigration()
                .build()
            INSTANCE = instance
            instance
            }
        }
    }
}
