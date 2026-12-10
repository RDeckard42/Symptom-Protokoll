package de.symptomprotokoll

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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

    fun includes(date: LocalDate): Boolean = (from == null || date >= from) && (to == null || date <= to)
}

internal data class LogFilter(val range: DateRange, val symptoms: Set<String>) {
    val active: Boolean get() = range.active || symptoms.isNotEmpty()

    fun filter(entries: List<LogEntry>): List<LogEntry> =
        if (!active) entries else entries.filter { entry ->
            range.includes(entry.time.toLocalDate()) && (symptoms.isEmpty() || entry.symptom in symptoms)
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
    onConnectDrive: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit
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
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(model.showNotes, role = Role.Switch, onValueChange = model::setNotesVisible),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Notizen im Verlauf anzeigen", modifier = Modifier.weight(1f))
            Switch(checked = model.showNotes, onCheckedChange = null)
        }
        HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CSV-Sicherung", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onExport, enabled = model.entries.isNotEmpty()) {
                Text("Gesamtes Protokoll exportieren")
            }
            OutlinedButton(onClick = onImport, enabled = !model.importing) {
                Text("CSV importieren")
            }
            if (model.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Der Import ergänzt die vorhandenen Einträge.", style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider()
        DriveSettings(onConnectDrive)

    }
}

@Composable
private fun DriveSettings(onConnect: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var status by remember(context) { mutableStateOf(DriveBackup.status(context)) }
    var connected by remember(context) { mutableStateOf(DriveBackup.enabled(context)) }
    DisposableEffect(context) {
        val preferences = DriveBackup.settings(context)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            status = DriveBackup.status(context)
            connected = DriveBackup.enabled(context)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Google Drive", style = MaterialTheme.typography.titleLarge)
        Text("Auf weiteren Geräten dieselbe Datei in Google Drive auswählen.")
        Text(status, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { onConnect(false) }) { Text("Vorhandene Drive-Datei verknüpfen") }
        OutlinedButton(onClick = { onConnect(true) }) { Text("Neue Drive-Datei anlegen") }
        if (connected) {
            TextButton(onClick = { DriveBackup.disconnect(context) }) { Text("Drive-Verbindung trennen") }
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
internal fun LogFilterDialog(
    filter: LogFilter,
    symptomOptions: List<String>,
    onDismiss: () -> Unit,
    onApply: (LogFilter) -> Unit
) {
    val context = rememberPickerContext()
    var from by rememberSaveable { mutableStateOf(filter.range.from) }
    var to by rememberSaveable { mutableStateOf(filter.range.to) }
    var selected by rememberSaveable { mutableStateOf(ArrayList(filter.symptoms)) }
    val selection = DateRange(from, to)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Protokoll filtern") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Zeitraum", style = MaterialTheme.typography.titleSmall)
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
                if (symptomOptions.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Symptome", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (selected.isEmpty()) "Alle Symptome" else "${selected.size} ausgewählt",
                        style = MaterialTheme.typography.bodySmall
                    )
                    symptomOptions.forEach { symptom ->
                        val checked = symptom in selected
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, role = Role.Checkbox) { include ->
                                    selected = ArrayList(if (include) selected + symptom else selected - symptom)
                                },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(symptom)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selection.valid, onClick = { onApply(LogFilter(selection, selected.toSet())) }) { Text("Anwenden") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
