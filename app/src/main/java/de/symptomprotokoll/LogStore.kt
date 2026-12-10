package de.symptomprotokoll

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class Symptom(val id: Long, val name: String)
data class LogEntry(val symptom: String, val severity: Int, val time: LocalDateTime, val note: String = "", val id: Long = 0)

val severityLabels = listOf("Sehr leicht", "Leicht", "Mittel", "Stark", "Sehr stark")

class LogStore(context: Context) : SQLiteOpenHelper(context, "symptom-log.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE symptoms (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL(
            """CREATE TABLE entries (
                id INTEGER PRIMARY KEY,
                symptom TEXT NOT NULL,
                severity INTEGER NOT NULL CHECK(severity BETWEEN 1 AND 5),
                recorded_at TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT ''
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 1 && newVersion == 2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN note TEXT NOT NULL DEFAULT ''")
            return
        }
        error("Keine Migration von Version $oldVersion auf $newVersion vorhanden.")
    }

    fun symptoms(): List<Symptom> = readableDatabase.query(
        "symptoms", arrayOf("id", "name"), null, null, null, null, "name COLLATE NOCASE, id"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Symptom(cursor.getLong(0), cursor.getString(1)))
        }
    }

    fun entries(): List<LogEntry> = readableDatabase.query(
        "entries", arrayOf("symptom", "severity", "recorded_at", "note", "id"),
        null, null, null, null, "recorded_at DESC, id DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(LogEntry(cursor.getString(0), cursor.getInt(1), LocalDateTime.parse(cursor.getString(2)), cursor.getString(3), cursor.getLong(4)))
            }
        }
    }

    fun saveSymptom(id: Long?, name: String) {
        val values = ContentValues().apply { put("name", name) }
        if (id == null) {
            writableDatabase.insertOrThrow("symptoms", null, values)
        } else {
            check(writableDatabase.update("symptoms", values, "id = ?", arrayOf(id.toString())) == 1)
        }
    }

    fun deleteSymptom(id: Long) {
        writableDatabase.delete("symptoms", "id = ?", arrayOf(id.toString()))
    }

    fun addEntry(entry: LogEntry) {
        insertEntry(writableDatabase, entry)
    }

    fun editEntry(id: Long, entry: LogEntry) {
        check(writableDatabase.update("entries", values(entry), "id = ?", arrayOf(id.toString())) == 1)
    }

    fun deleteEntry(id: Long) {
        writableDatabase.delete("entries", "id = ?", arrayOf(id.toString()))
    }

    internal fun backup(): LogBackup {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val snapshot = LogBackup(entries(), symptoms().map { it.name })
            db.setTransactionSuccessful()
            return snapshot
        } finally {
            db.endTransaction()
        }
    }

    internal fun replaceFromDrive(backup: LogBackup, matches: (LogBackup) -> Boolean): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = LogBackup(entries(), symptoms().map { it.name })
            if (!matches(current)) return false
            // Use fresh local IDs so an open editor cannot refer to a different record after a pull.
            var id = maxOf(System.currentTimeMillis(), current.entries.maxOfOrNull { it.id } ?: 0,
                symptoms().maxOfOrNull { it.id } ?: 0) + 1
            db.delete("symptoms", null, null)
            db.delete("entries", null, null)
            backup.catalog.orEmpty().forEach { name ->
                db.insertOrThrow("symptoms", null, ContentValues().apply {
                    put("id", id++)
                    put("name", name)
                })
            }
            backup.entries.asReversed().forEach { entry ->
                db.insertOrThrow("entries", null, values(entry).apply { put("id", id++) })
            }
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    internal fun importEntries(imported: LogBackup): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = entries().groupingBy { it.copy(id = 0) }.eachCount().toMutableMap()
            val names = symptoms().mapTo(mutableSetOf()) { it.name }
            imported.catalog?.forEach { name ->
                if (names.add(name)) saveSymptom(null, name)
            }
            var added = 0
            // Exports are newest first. Insert oldest first to preserve order within a minute.
            for (entry in imported.entries.asReversed()) {
                val matches = existing[entry] ?: 0
                if (matches > 0) {
                    existing[entry] = matches - 1
                    continue
                }
                if (imported.catalog == null && names.add(entry.symptom)) saveSymptom(null, entry.symptom)
                insertEntry(db, entry)
                added++
            }
            db.setTransactionSuccessful()
            return added
        } finally {
            db.endTransaction()
        }
    }

    private fun insertEntry(db: SQLiteDatabase, entry: LogEntry) {
        db.insertOrThrow("entries", null, values(entry))
    }

    private fun values(entry: LogEntry) = ContentValues().apply {
        put("symptom", entry.symptom)
        put("severity", entry.severity)
        put("note", entry.note)
        put("recorded_at", entry.time.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
    }
}
