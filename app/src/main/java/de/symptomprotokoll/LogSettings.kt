package de.symptomprotokoll

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate

enum class ThemeMode(val label: String) {
    SYSTEM("Systemeinstellung"), LIGHT("Hell"), DARK("Dunkel")
}

enum class LogDensity(val label: String) {
    COMPACT("Kompakt"), DETAILED("Ausführlich")
}

internal data class DateRange(val from: LocalDate?, val to: LocalDate?) {
    val active: Boolean get() = from != null || to != null
    val valid: Boolean get() = from == null || to == null || from <= to
    val label: String
        get() = when {
            from != null && to != null -> "${from.format(dateFormat)} bis ${to.format(dateFormat)}"
            from != null -> "Ab ${from.format(dateFormat)}"
            to != null -> "Bis ${to.format(dateFormat)}"
            else -> "Alle Zeiträume"
        }

    fun filter(entries: List<LogEntry>): List<LogEntry> =
        if (!active) entries else entries.filter { entry ->
            val date = entry.time.toLocalDate()
            (from == null || date >= from) && (to == null || date <= to)
        }
}

internal fun entryCount(count: Int): String = when (count) {
    0 -> "Keine Einträge"
    1 -> "1 Eintrag"
    else -> "$count Einträge"
}

@Composable
internal fun LogSettings(
    modifier: Modifier,
    model: LogModel,
    range: DateRange,
    visibleCount: Int,
    onExport: (filtered: Boolean) -> Unit
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.selectableGroup()) {
            Text("Farbschema", style = MaterialTheme.typography.titleLarge)
            ThemeMode.entries.forEach { option ->
                SettingChoice(option.label, option == model.theme) { model.setThemeMode(option) }
            }
        }
        HorizontalDivider()
        Column(Modifier.selectableGroup()) {
            Text("Listendichte", style = MaterialTheme.typography.titleLarge)
            LogDensity.entries.forEach { option ->
                SettingChoice(option.label, option == model.density) { model.setLogDensity(option) }
            }
        }
        HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CSV-Export", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { onExport(false) }, enabled = model.entries.isNotEmpty()) {
                Text("Gesamtes Protokoll exportieren")
            }
            OutlinedButton(onClick = { onExport(true) }, enabled = range.active && visibleCount > 0) {
                Text("Gefilterte Einträge exportieren")
            }
            Text(
                if (range.active) "${range.label} · ${entryCount(visibleCount)}"
                else "Wähle im Protokoll einen Zeitraum für den gefilterten Export.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun SettingChoice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}

@Composable
internal fun DateRangeDialog(
    range: DateRange,
    onDismiss: () -> Unit,
    onApply: (DateRange) -> Unit
) {
    val context = rememberPickerContext()
    var from by rememberSaveable { mutableStateOf(range.from) }
    var to by rememberSaveable { mutableStateOf(range.to) }
    val selection = DateRange(from, to)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zeitraum filtern") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { pickDate(context, from ?: to ?: LocalDate.now()) { from = it } }) {
                    Text("Von · ${from?.format(dateFormat) ?: "Offen"}")
                }
                if (from != null) TextButton(onClick = { from = null }) { Text("Startdatum entfernen") }
                OutlinedButton(onClick = { pickDate(context, to ?: from ?: LocalDate.now()) { to = it } }) {
                    Text("Bis · ${to?.format(dateFormat) ?: "Offen"}")
                }
                if (to != null) TextButton(onClick = { to = null }) { Text("Enddatum entfernen") }
                if (!selection.valid) {
                    Text("Das Enddatum muss am oder nach dem Startdatum liegen.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selection.valid, onClick = { onApply(selection) }) { Text("Anwenden") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
