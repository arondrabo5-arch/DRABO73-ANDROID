package com.drabo73.vip.pronos.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.drabo73.vip.pronos.data.model.BankrollBet

@Database(entities = [BankrollBet::class], version = 1, exportSchema = false)
abstract class DraboDatabase : RoomDatabase() {

    abstract fun bankrollDao(): BankrollDao

    companion object {
        @Volatile
        private var INSTANCE: DraboDatabase? = null

        fun getDatabase(context: Context): DraboDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DraboDatabase::class.java,
                    "drabo73_database"
                ).fallbackToDestructiveMigration().build()
                INSTANCE = instance
                instance
            }
        }
    }
}
