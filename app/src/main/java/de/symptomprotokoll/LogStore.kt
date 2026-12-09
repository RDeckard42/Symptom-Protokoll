package de.symptomprotokoll

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class Symptom(val id: Long, val name: String)
data class LogEntry(val symptom: String, val severity: Int, val time: LocalDateTime)

val severityLabels = listOf("Sehr leicht", "Leicht", "Mittel", "Stark", "Sehr stark")

class LogStore(context: Context) : SQLiteOpenHelper(context, "symptom-log.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE symptoms (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL(
            """CREATE TABLE entries (
                id INTEGER PRIMARY KEY,
                symptom TEXT NOT NULL,
                severity INTEGER NOT NULL CHECK(severity BETWEEN 1 AND 5),
                recorded_at TEXT NOT NULL
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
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
        "entries", arrayOf("symptom", "severity", "recorded_at"),
        null, null, null, null, "recorded_at DESC, id DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(LogEntry(cursor.getString(0), cursor.getInt(1), LocalDateTime.parse(cursor.getString(2))))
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

    fun addEntry(symptom: Symptom, severity: Int, time: LocalDateTime) {
        insertEntry(writableDatabase, LogEntry(symptom.name, severity, time))
    }

    fun importEntries(imported: List<LogEntry>): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = entries().groupingBy { it }.eachCount().toMutableMap()
            val names = symptoms().mapTo(mutableSetOf()) { it.name }
            var added = 0
            // Exports are newest first. Insert oldest first to preserve order within a minute.
            for (entry in imported.asReversed()) {
                val matches = existing[entry] ?: 0
                if (matches > 0) {
                    existing[entry] = matches - 1
                    continue
                }
                if (names.add(entry.symptom)) saveSymptom(null, entry.symptom)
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
        db.insertOrThrow("entries", null, ContentValues().apply {
            put("symptom", entry.symptom)
            put("severity", entry.severity)
            put("recorded_at", entry.time.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
    }
}
