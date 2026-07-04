package com.groovecast.sdk.storage.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.groovecast.sdk.storage.db.entities.HeartbeatEntity

// fallbackToDestructiveMigration() is intentional here.
// The database is a temporary delivery buffer, NOT persistent user data.
// Dropping it on an SDK upgrade means at-rest payloads are lost, but the
// next online session will record fresh events. This tradeoff eliminates
// the maintenance burden of writing manual Room migrations for a cache.
@Database(
    entities  = [HeartbeatEntity::class],
    version   = 1,
    exportSchema = true
)
internal abstract class GrooveCastDatabase : RoomDatabase() {

    internal abstract fun heartbeatDao(): HeartbeatDao

    internal companion object {

        @Volatile
        private var instance: GrooveCastDatabase? = null

        internal fun create(context: Context): GrooveCastDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GrooveCastDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }

        private const val DATABASE_NAME = "groovecast_offline_queue.db"
    }
}
