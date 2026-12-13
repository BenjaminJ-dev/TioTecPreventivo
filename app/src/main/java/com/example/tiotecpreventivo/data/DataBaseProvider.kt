package com.example.tiotecpreventivo.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseProvider {

    private val migracionChecklist = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE acciones_preventivas ADD COLUMN pendienteDeSincronizar INTEGER NOT NULL DEFAULT 1"
            )
        }
    }

    fun abrir(context: Context, cuenta: String): AppDatabase =
        Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "tiotec_${java.util.UUID.fromString(cuenta)}"
        ).addMigrations(migracionChecklist).build()
}
