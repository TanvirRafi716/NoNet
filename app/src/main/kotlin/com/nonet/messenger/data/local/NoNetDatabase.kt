package com.nonet.messenger.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        UserEntity::class,
        DeviceEntity::class,
        MessageEntity::class,
        PeerEntity::class,
        ConversationEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NoNetDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun deviceDao(): DeviceDao
    abstract fun peerDao(): PeerDao
    abstract fun messageDao(): MessageDao
    abstract fun conversationDao(): ConversationDao

    companion object {
        private const val DB_NAME = "nonet_encrypted_mesh.db"

        fun build(context: Context): NoNetDatabase =
            Room.databaseBuilder(context.applicationContext, NoNetDatabase::class.java, DB_NAME)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
