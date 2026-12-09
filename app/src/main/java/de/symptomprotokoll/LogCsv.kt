package de.symptomprotokoll

import java.io.Reader
import java.io.Writer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.DateTimeException
import java.time.format.DateTimeFormatter

private val legacyCsvHeader = listOf("Datum", "Uhrzeit", "Symptom", "Schweregrad", "Bezeichnung")
private val csvHeader = legacyCsvHeader + "Notiz"

fun Writer.writeCsv(entries: List<LogEntry>) {
    write("\uFEFF${csvHeader.joinToString(";")}\r\n")
    for (entry in entries) {
        write(listOf(
            entry.time.toLocalDate().toString(),
            entry.time.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
            csvText(entry.symptom),
            entry.severity.toString(),
            csvText(severityLabels[entry.severity - 1]),
            csvText(entry.note)
        ).joinToString(";"))
        write("\r\n")
    }
}

private fun csvText(value: String): String {
    val first = value.trimStart().firstOrNull()
    val safe = if (value.startsWith("'") || (first != null && first in "=+-@")) "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}

internal class CsvFormatException(message: String) : IllegalArgumentException(message)

internal fun Reader.readLogCsv(): List<LogEntry> {
    val csv = buffered()
    csv.mark(1)
    if (csv.read() != 0xFEFF) csv.reset()
    val columnCount = when (csv.readRecord()) {
        csvHeader -> csvHeader.size
        legacyCsvHeader -> legacyCsvHeader.size
        else -> throw CsvFormatException("Wähle eine CSV-Datei aus Symptom-Protokoll.")
    }

    return buildList {
        var record = 1
        while (true) {
            val row = csv.readRecord() ?: break
            record++
            if (row == listOf("")) continue
            if (row.size != columnCount) throw invalidEntry(record)
            val severity = row[3].toIntOrNull()?.takeIf { it in 1..5 } ?: throw invalidEntry(record)
            val name = row[2].fromCsvText()
            if (name.isBlank()) throw invalidEntry(record)
            val time = try {
                LocalDateTime.of(LocalDate.parse(row[0]), LocalTime.parse(row[1]))
            } catch (_: DateTimeException) {
                throw invalidEntry(record)
            }
            add(LogEntry(name, severity, time.withSecond(0).withNano(0), row.getOrNull(5).orEmpty().fromCsvText()))
        }
    }
}

private fun String.fromCsvText(): String {
    if (!startsWith("'")) return this
    val unescaped = drop(1)
    return if (unescaped.startsWith("'") || unescaped.trimStart().firstOrNull()?.let { it in "=+-@" } == true) {
        unescaped
    } else {
        this
    }
}

private fun invalidEntry(record: Int) = CsvFormatException("Ungültiger Eintrag in CSV-Datensatz $record.")

private fun java.io.BufferedReader.readRecord(): List<String>? {
    var next = read()
    if (next == -1) return null
    val fields = mutableListOf<String>()
    while (true) {
        val field = StringBuilder()
        if (next == '"'.code) {
            while (true) {
                next = read()
                if (next == -1) throw CsvFormatException("Ein CSV-Feld wurde nicht geschlossen.")
                if (next != '"'.code) {
                    field.append(next.toChar())
                    continue
                }
                next = read()
                if (next != '"'.code) break
                field.append('"')
            }
        } else {
            while (next != -1 && next.toChar() !in ";\r\n") {
                if (next == '"'.code) throw CsvFormatException("Ungültige Anführungszeichen in der CSV-Datei.")
                field.append(next.toChar())
                next = read()
            }
        }
        fields.add(field.toString())
        when (next) {
            ';'.code -> next = read()
            '\r'.code -> {
                mark(1)
                if (read() != '\n'.code) reset()
                return fields
            }
            '\n'.code, -1 -> return fields
            else -> throw CsvFormatException("Ungültiges Trennzeichen in der CSV-Datei.")
        }
    }
}
