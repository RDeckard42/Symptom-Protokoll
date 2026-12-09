package de.symptomprotokoll

import android.app.Application
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[LogModel::class.java]
        setContent {
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Color(0xFF80D5C7), primaryContainer = Color(0xFF005048))
            } else {
                lightColorScheme(primary = Color(0xFF006A60), primaryContainer = Color(0xFF9EF2E2))
            }
            MaterialTheme(colorScheme = colors) { LogApp(model) }
        }
    }
}

class LogModel(application: Application) : AndroidViewModel(application) {
    private val store = LogStore(application)
    var symptoms by mutableStateOf(store.symptoms())
        private set
    var entries by mutableStateOf(store.entries())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun saveSymptom(id: Long?, name: String) = change {
        store.saveSymptom(id, name)
        symptoms = store.symptoms()
    }

    fun deleteSymptom(id: Long) = change {
        store.deleteSymptom(id)
        symptoms = store.symptoms()
    }

    fun addEntry(symptom: Symptom, severity: Int, time: LocalDateTime) = change {
        store.addEntry(symptom, severity, time)
        entries = store.entries()
        message = "Eintrag gespeichert."
    }

    private fun change(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (_: android.database.SQLException) {
        message = "Die Änderung konnte nicht gespeichert werden."
        false
    }

    fun export(uri: Uri) {
        val snapshot = entries
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.bufferedWriter(Charsets.UTF_8).use { it.writeCsv(snapshot) }
                }
                "CSV-Datei gespeichert."
            } catch (_: IOException) {
                "Die CSV-Datei konnte nicht gespeichert werden."
            } catch (_: SecurityException) {
                "Der ausgewählte Speicherort ist nicht zugänglich."
            }
        }
    }

    fun clearMessage() {
        message = null
    }

    override fun onCleared() {
        store.close()
        super.onCleared()
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogApp(model: LogModel) {
    var symptomTab by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        if (it != null) model.export(it)
    }
    val message = model.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            model.clearMessage()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Symptom-Protokoll") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = !symptomTab, onClick = { symptomTab = false },
                    icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    label = { Text("Protokoll") }
                )
                NavigationBarItem(
                    selected = symptomTab, onClick = { symptomTab = true },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                    label = { Text("Symptome") }
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    if (symptomTab || model.symptoms.isEmpty()) {
                        symptomTab = true
                        editingId = 0L
                    } else {
                        showEntry = true
                    }
                },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(if (symptomTab || model.symptoms.isEmpty()) "Symptom hinzufügen" else "Eintrag hinzufügen") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (symptomTab) {
                item { Text("Symptome", style = MaterialTheme.typography.headlineSmall) }
                if (model.symptoms.isEmpty()) {
                    item { Text("Füge ein Symptom hinzu, um es im Protokoll auszuwählen.") }
                }
                items(model.symptoms, key = { it.id }) { symptom ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(symptom.name) },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { editingId = symptom.id }) {
                                        Icon(Icons.Default.Edit, contentDescription = "${symptom.name} bearbeiten")
                                    }
                                    IconButton(onClick = { deletingId = symptom.id }) {
                                        Icon(Icons.Default.Delete, contentDescription = "${symptom.name} entfernen")
                                    }
                                }
                            }
                        )
                    }
                }
            } else {
                item {
                    Text("Verlauf", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        when (model.entries.size) {
                            0 -> "Keine Einträge"
                            1 -> "1 Eintrag"
                            else -> "${model.entries.size} Einträge"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        enabled = model.entries.isNotEmpty(),
                        onClick = { export.launch("symptom-protokoll-${LocalDate.now()}.csv") }
                    ) { Text("Als CSV exportieren") }
                }
                if (model.entries.isEmpty()) {
                    item {
                        Text(if (model.symptoms.isEmpty()) {
                            "Lege zuerst ein Symptom für deinen ersten Eintrag an."
                        } else {
                            "Erfasse deinen ersten Eintrag mit einem Schweregrad."
                        })
                    }
                }
                items(model.entries) { entry ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.symptom, style = MaterialTheme.typography.titleMedium)
                            Text("${entry.time.format(dateFormat)} · ${entry.time.format(timeFormat)} Uhr")
                            Text(
                                "${entry.severity} von 5 · ${severityLabels[entry.severity - 1]}",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    editingId?.let { id ->
        val symptom = model.symptoms.find { it.id == id }
        SymptomDialog(symptom, { editingId = null }) { name ->
            if (model.saveSymptom(symptom?.id, name)) editingId = null
        }
    }

    model.symptoms.find { it.id == deletingId }?.let { symptom ->
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text("Symptom entfernen?") },
            text = { Text("„${symptom.name}“ wird aus der Auswahl entfernt. Frühere Einträge bleiben erhalten.") },
            confirmButton = {
                TextButton(onClick = { if (model.deleteSymptom(symptom.id)) deletingId = null }) {
                    Text("Entfernen")
                }
            },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text("Abbrechen") } }
        )
    }

    if (showEntry) {
        EntryDialog(model.symptoms, { showEntry = false }) { symptom, severity, time ->
            if (model.addEntry(symptom, severity, time)) showEntry = false
        }
    }
}

@Composable
private fun SymptomDialog(symptom: Symptom?, dismiss: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(symptom?.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (symptom == null) "Symptom hinzufügen" else "Symptom bearbeiten") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text("Name des Symptoms") }
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { save(name.trim()) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Abbrechen") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryDialog(
    symptoms: List<Symptom>,
    dismiss: () -> Unit,
    save: (Symptom, Int, LocalDateTime) -> Unit
) {
    val context = LocalContext.current
    var selectedId by rememberSaveable { mutableStateOf(symptoms.singleOrNull()?.id) }
    var severity by rememberSaveable { mutableIntStateOf(0) }
    var timestamp by rememberSaveable {
        mutableStateOf(LocalDateTime.now().withSecond(0).withNano(0).toString())
    }
    var expanded by remember { mutableStateOf(false) }
    val time = LocalDateTime.parse(timestamp)
    val symptom = symptoms.find { it.id == selectedId }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Neuer Eintrag") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = symptom?.name.orEmpty(), onValueChange = {},
                        readOnly = true, singleLine = true,
                        label = { Text("Symptom") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        symptoms.forEach { option ->
                            DropdownMenuItem(text = { Text(option.name) }, onClick = {
                                selectedId = option.id
                                expanded = false
                            })
                        }
                    }
                }
                OutlinedButton(onClick = {
                    DatePickerDialog(
                        germanContext(context),
                        { _, year, month, day ->
                            timestamp = LocalDateTime.of(LocalDate.of(year, month + 1, day), time.toLocalTime()).toString()
                        }, time.year, time.monthValue - 1, time.dayOfMonth
                    ).show()
                }) { Text("Datum · ${time.format(dateFormat)}") }
                OutlinedButton(onClick = {
                    TimePickerDialog(
                        germanContext(context),
                        { _, hour, minute ->
                            timestamp = LocalDateTime.of(time.toLocalDate(), LocalTime.of(hour, minute)).toString()
                        }, time.hour, time.minute, true
                    ).show()
                }) { Text("Uhrzeit · ${time.format(timeFormat)}") }
                Text("Schweregrad", style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    severityLabels.forEachIndexed { index, label ->
                        val level = index + 1
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(severity == level, role = Role.RadioButton, onClick = { severity = level }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(selected = severity == level, onClick = null)
                            Text("$level · $label")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = symptom != null && severity > 0, onClick = {
                if (symptom != null) save(symptom, severity, time)
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Abbrechen") } }
    )
}

private fun germanContext(context: Context): Context {
    val configuration = Configuration(context.resources.configuration)
    configuration.setLocale(Locale.GERMANY)
    return ContextThemeWrapper(context, 0).apply {
        applyOverrideConfiguration(configuration)
    }
}
