package org.rhythmeta.chunithmd.profile

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [UserProfileEntity::class], version = 2, exportSchema = false)
abstract class ProfileDatabase : RoomDatabase() {
    companion object {
        val Migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_profiles ADD COLUMN gameVersion TEXT")
            }
        }
    }

    abstract fun profiles(): UserProfileDao
}
