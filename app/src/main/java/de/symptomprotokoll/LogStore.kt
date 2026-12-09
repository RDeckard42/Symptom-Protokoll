package de.symptomprotokoll

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Writer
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
        writableDatabase.insertOrThrow("entries", null, ContentValues().apply {
            put("symptom", symptom.name)
            put("severity", severity)
            put("recorded_at", time.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
    }
}

fun Writer.writeCsv(entries: List<LogEntry>) {
    write("\uFEFFDatum;Uhrzeit;Symptom;Schweregrad;Bezeichnung\r\n")
    for (entry in entries) {
        write(listOf(
            entry.time.toLocalDate().toString(),
            entry.time.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
            csvText(entry.symptom),
            entry.severity.toString(),
            csvText(severityLabels[entry.severity - 1])
        ).joinToString(";"))
        write("\r\n")
    }
}

private fun csvText(value: String): String {
    val first = value.trimStart().firstOrNull()
    val safe = if (first != null && first in "=+-@") "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}
