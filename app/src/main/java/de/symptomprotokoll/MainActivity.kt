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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStreamReader
import java.text.Collator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[LogModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow { model.pdfToPrint }.collect { pdf ->
                    if (pdf != null) {
                        model.consumePrintRequest()
                        if (!pdf.open(this@MainActivity, "Symptom-Protokoll")) {
                            model.printUnavailable()
                        }
                    }
                }
            }
        }
        setContent {
            val dark = when (model.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val colors = if (dark) {
                darkColorScheme(primary = Color(0xFF80D5C7), primaryContainer = Color(0xFF005048))
            } else {
                lightColorScheme(primary = Color(0xFF006A60), primaryContainer = Color(0xFF9EF2E2))
            }
            MaterialTheme(colorScheme = colors) {
                CompositionLocalProvider(LocalDarkMode provides dark) { LogApp(model) }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        DriveBackup.request(this)
    }

}

class LogModel(application: Application) : AndroidViewModel(application) {
    private val store = LogStore(application)
    private val settings = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var theme by mutableStateOf(
        ThemeMode.entries.find { it.name == settings.getString("theme", null) } ?: ThemeMode.SYSTEM
    )
        private set
    var density by mutableStateOf(
        LogDensity.entries.find { it.name == settings.getString("density", null) } ?: LogDensity.COMPACT
    )
        private set

    var showNotes by mutableStateOf(settings.getBoolean("show_notes", true))
        private set

    fun setNotesVisible(value: Boolean) {
        settings.edit().putBoolean("show_notes", value).apply()
        showNotes = value
    }

    fun setThemeMode(value: ThemeMode) {
        settings.edit().putString("theme", value.name).apply()
        theme = value
    }

    fun setLogDensity(value: LogDensity) {
        settings.edit().putString("density", value.name).apply()
        density = value
    }

    var symptoms by mutableStateOf(store.symptoms())
        private set
    var entries by mutableStateOf(store.entries())
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private val driveListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "pulled") {
            symptoms = store.symptoms()
            entries = store.entries()
        }
    }

    init {
        DriveBackup.settings(application).registerOnSharedPreferenceChangeListener(driveListener)
    }

    fun saveSymptom(id: Long?, name: String) = change {
        store.saveSymptom(id, name)
        symptoms = store.symptoms()
    }

    fun deleteSymptom(id: Long) = change {
        store.deleteSymptom(id)
        symptoms = store.symptoms()
    }

    fun addEntry(entry: LogEntry) = change {
        store.addEntry(entry)
        entries = store.entries()
        message = "Eintrag gespeichert."
    }

    fun editEntry(id: Long, updated: LogEntry) = change {
        store.editEntry(id, updated)
        entries = store.entries()
    }

    fun deleteEntry(id: Long) = change {
        store.deleteEntry(id)
        entries = store.entries()
    }

    private fun change(action: () -> Unit): Boolean = try {
        action()
        DriveBackup.request(getApplication<Application>())
        true
    } catch (_: android.database.SQLException) {
        message = "Die Änderung konnte nicht gespeichert werden."
        false
    }

    var importing by mutableStateOf(false)
        private set

    fun importCsv(uri: Uri) {
        if (importing) return
        importing = true
        viewModelScope.launch {
            try {
                val added = withContext(Dispatchers.IO) {
                    val application = getApplication<Application>()
                    val input = application.contentResolver.openInputStream(uri) ?: throw IOException()
                    val imported = InputStreamReader(input, Charsets.UTF_8.newDecoder()).use {
                        DriveDocument.csvReader(it).readLogCsv()
                    }
                    LogStore(application).use { it.importEntries(imported) }
                }
                symptoms = store.symptoms()
                entries = store.entries()
                DriveBackup.request(getApplication<Application>())
                message = when (added) {
                    0 -> "Keine neuen Einträge in der CSV-Datei."
                    1 -> "1 Eintrag importiert."
                    else -> "$added Einträge importiert."
                }
            } catch (error: CsvFormatException) {
                message = error.message
            } catch (_: IOException) {
                message = "Die CSV-Datei konnte nicht gelesen werden."
            } catch (_: SecurityException) {
                message = "Die ausgewählte Datei ist nicht zugänglich."
            } catch (_: android.database.SQLException) {
                message = "Die Einträge konnten nicht gespeichert werden."
            } finally {
                importing = false
            }
        }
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

    private data class PdfSelection(
        val entries: List<LogEntry>,
        val filter: LogFilter,
        val includeNotes: Boolean
    )

    private var pendingPdf: PdfSelection? = null
    internal var pdfToPrint by mutableStateOf<PdfPrint?>(null)
        private set
    var exportingPdf by mutableStateOf(false)
        private set

    internal fun consumePrintRequest() {
        pdfToPrint = null
    }

    internal fun printUnavailable() {
        message = "PDF gespeichert. Der Druckdialog konnte nicht geöffnet werden."
    }

    internal fun preparePdf(visibleEntries: List<LogEntry>, filter: LogFilter) {
        pendingPdf = PdfSelection(visibleEntries, filter, showNotes)
    }

    internal fun finishPdf(uri: Uri?, visibleEntries: List<LogEntry>, currentFilter: LogFilter) {
        val (selectedEntries, filter, includeNotes) =
            pendingPdf ?: PdfSelection(visibleEntries, currentFilter, showNotes)
        pendingPdf = null
        if (uri == null) return
        val summary = buildList {
            add(entryCount(selectedEntries.size))
            if (filter.range.active) add(filter.range.label)
            if (filter.symptoms.isNotEmpty()) add("Symptome: " + filter.symptoms.joinToString(", "))
        }.joinToString("\n")
        exportingPdf = true
        viewModelScope.launch {
            try {
                val pages = withContext(Dispatchers.IO) {
                    val rows = selectedEntries.map { entry ->
                        buildString {
                            append(entry.time.format(dateFormat))
                            append(" · ")
                            append(entry.time.format(timeFormat))
                            append(" Uhr · ")
                            append(entry.symptom)
                            append("\nSchweregrad: ")
                            append(severityLabels[entry.severity - 1])
                            append(" (${entry.severity}/5)")
                            if (includeNotes && entry.note.isNotBlank()) append("\n" + entry.note)
                        }
                    }
                    val resolver = getApplication<Application>().contentResolver
                    val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.use { PdfList.write(it, "Symptom-Protokoll", summary, rows) }
                }
                pdfToPrint = PdfPrint(uri, pages)
            } catch (_: IOException) {
                message = "Die PDF-Datei konnte nicht gespeichert werden."
            } catch (_: SecurityException) {
                message = "Der ausgewählte Speicherort ist nicht zugänglich."
            } finally {
                exportingPdf = false
            }
        }
    }

    fun connectDrive(result: android.content.Intent) {
        DriveBackup.connect(getApplication<Application>(), result)?.let { message = it }
    }

    fun clearMessage() {
        message = null
    }

    override fun onCleared() {
        DriveBackup.settings(getApplication<Application>()).unregisterOnSharedPreferenceChangeListener(driveListener)
        store.close()
        super.onCleared()
    }
}

internal val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
internal val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)

private enum class LogTab { HISTORY, SYMPTOMS, SETTINGS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogApp(model: LogModel) {
    var tab by rememberSaveable { mutableStateOf(LogTab.HISTORY) }
    var fromDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var toDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var selectedSymptoms by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val filter = LogFilter(DateRange(fromDate, toDate), selectedSymptoms.toSet())
    val entries = model.entries
    val visibleEntries = remember(entries, filter) { filter.filter(entries) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showEntry by rememberSaveable { mutableStateOf(false) }
    var editingEntry by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingEntry by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        if (it != null) model.export(it)
    }
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        model.finishPdf(it, visibleEntries, filter)
    }
    val importCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.importCsv(it)
    }
    val drivePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) it.data?.let(model::connectDrive)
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
                    selected = tab == LogTab.HISTORY, onClick = { tab = LogTab.HISTORY },
                    icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    label = { Text("Protokoll") }
                )
                NavigationBarItem(
                    selected = tab == LogTab.SYMPTOMS, onClick = { tab = LogTab.SYMPTOMS },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                    label = { Text("Symptome") }
                )
                NavigationBarItem(
                    selected = tab == LogTab.SETTINGS, onClick = { tab = LogTab.SETTINGS },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Einstellungen") }
                )
            }
        },
        floatingActionButton = {
            if (tab != LogTab.SETTINGS) {
                val addSymptom = tab == LogTab.SYMPTOMS || model.symptoms.isEmpty()
                ExtendedFloatingActionButton(
                    onClick = {
                        if (addSymptom) {
                            tab = LogTab.SYMPTOMS
                            editingId = 0L
                        } else {
                            showEntry = true
                        }
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(if (addSymptom) "Symptom hinzufügen" else "Eintrag hinzufügen") }
                )
            }
        }
    ) { padding ->
        if (tab == LogTab.SETTINGS) {
            LogSettings(
                modifier = Modifier.fillMaxSize().padding(padding),
                model = model,
                onConnectDrive = { create ->
                    drivePicker.launch(if (create) DriveBackup.createDocument("Symptom-Protokoll")
                        else DriveBackup.openDocument())
                },
                onExport = { export.launch("symptom-protokoll-${LocalDate.now()}.csv") },
                onImport = { importCsv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }
            )
        } else {
            key(tab) {
                LogList(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    model = model,
                    symptomTab = tab == LogTab.SYMPTOMS,
                    filter = filter,
                    visibleEntries = visibleEntries,
                    onEdit = { editingId = it },
                    onDelete = { deletingId = it },
                    onEditEntry = { editingEntry = it },
                    onDeleteEntry = { deletingEntry = it },
                    onFilter = { showFilter = true },
                    onExportPdf = {
                        model.preparePdf(visibleEntries, filter)
                        exportPdf.launch("Symptom-Protokoll-${LocalDate.now()}.pdf")
                    },
                    onClearFilter = {
                        fromDate = null
                        toDate = null
                        selectedSymptoms = arrayListOf()
                    }
                )
            }
        }
    }

    if (showFilter) {
        val symptomOptions = remember(entries, model.symptoms) {
            (model.symptoms.map { it.name } + entries.map { it.symptom }).distinct()
                .sortedWith(Collator.getInstance(Locale.GERMANY))
        }
        LogFilterDialog(filter, symptomOptions, onDismiss = { showFilter = false }) {
            fromDate = it.range.from
            toDate = it.range.to
            selectedSymptoms = ArrayList(it.symptoms)
            showFilter = false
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
        EntryDialog(model.symptoms, null, { showEntry = false }) { entry ->
            if (model.addEntry(entry)) showEntry = false
        }
    }
    model.entries.find { it.id == editingEntry }?.let { original ->
        EntryDialog(model.symptoms, original, { editingEntry = null }) { entry ->
            if (model.editEntry(original.id, entry)) editingEntry = null
        }
    }
    model.entries.find { it.id == deletingEntry }?.let { entry ->
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            title = { Text("Eintrag entfernen?") },
            text = { Text("${entry.symptom} · ${entry.time.format(dateFormat)} · ${entry.time.format(timeFormat)} Uhr") },
            confirmButton = {
                TextButton(onClick = { if (model.deleteEntry(entry.id)) deletingEntry = null }) {
                    Text("Entfernen")
                }
            },
            dismissButton = { TextButton(onClick = { deletingEntry = null }) { Text("Abbrechen") } }
        )
    }

}

@Composable
private fun LogList(
    modifier: Modifier,
    model: LogModel,
    symptomTab: Boolean,
    filter: LogFilter,
    visibleEntries: List<LogEntry>,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onEditEntry: (Long) -> Unit,
    onDeleteEntry: (Long) -> Unit,
    onFilter: () -> Unit,
    onExportPdf: () -> Unit,
    onClearFilter: () -> Unit
) {
    val compact = !symptomTab && model.density == LogDensity.COMPACT
    val months = remember(visibleEntries) {
        visibleEntries.groupBy { YearMonth.from(it.time) }.mapValues { (_, entries) ->
            entries.groupBy { it.time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
        }
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 12.dp)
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
                                IconButton(onClick = { onEdit(symptom.id) }) {
                                    Icon(Icons.Default.Edit, contentDescription = "${symptom.name} bearbeiten")
                                }
                                IconButton(onClick = { onDelete(symptom.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "${symptom.name} entfernen")
                                }
                            }
                        }
                    )
                }
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Verlauf", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (filter.active) "${visibleEntries.size} von ${model.entries.size} Einträgen"
                        else entryCount(model.entries.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (filter.range.active) Text(filter.range.label)
                    if (filter.symptoms.isNotEmpty()) {
                        Text(filter.symptoms.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onFilter) { Text("Filtern") }
                        if (filter.active) {
                            TextButton(onClick = onClearFilter) { Text("Zurücksetzen") }
                        }
                    }
                    OutlinedButton(
                        onClick = onExportPdf,
                        enabled = visibleEntries.isNotEmpty() && !model.exportingPdf && model.pdfToPrint == null
                    ) {
                        Text("PDF speichern und drucken")
                    }
                }
            }
            if (visibleEntries.isEmpty()) {
                item {
                    Text(when {
                        filter.active -> "Keine Einträge für die gewählten Filter."
                        model.symptoms.isEmpty() -> "Lege zuerst ein Symptom für deinen ersten Eintrag an."
                        else -> "Erfasse deinen ersten Eintrag mit einem Schweregrad."
                    })
                }
            }
            months.forEach { (month, weeks) ->
                item(key = "month-$month") {
                    LogSection(month.format(monthFormat), prominent = true)
                }
                weeks.forEach { (week, entries) ->
                    item(key = "week-$month-$week") {
                        LogSection("KW $week", prominent = false)
                    }
                    items(entries, key = { it.id }) { entry ->
                        EntryRow(entry, compact, model.showNotes,
                            { onEditEntry(entry.id) }, { onDeleteEntry(entry.id) })
                    }
                }
            }
        }
    }
}

private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.GERMANY)

@Composable
private fun LogSection(label: String, prominent: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(top = if (prominent) 14.dp else 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = if (prominent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        HorizontalDivider(Modifier.weight(1f))
    }
}

@Composable
private fun EntryRow(entry: LogEntry, compact: Boolean, showNotes: Boolean, edit: () -> Unit, remove: () -> Unit) {
    var actions by remember { mutableStateOf(false) }
    val timestamp = "${entry.time.format(dateFormat)} · ${entry.time.format(timeFormat)} Uhr"
    if (compact) {
        Column(Modifier.fillMaxWidth().clickable { actions = true }.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(entry.symptom, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                SeverityDots(entry.severity)
            }
            Text(timestamp, style = MaterialTheme.typography.bodySmall)
            if (showNotes && entry.note.isNotBlank()) EntryNote(entry.note)
        }
        HorizontalDivider()
    } else {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.symptom, style = MaterialTheme.typography.titleMedium)
                Text(timestamp)
                SeverityDots(entry.severity)
                if (showNotes && entry.note.isNotBlank()) EntryNote(entry.note)
                Row {
                    TextButton(onClick = edit) { Text("Bearbeiten") }
                    TextButton(onClick = remove) { Text("Entfernen") }
                }
            }
        }
    }
    if (actions) {
        AlertDialog(
            onDismissRequest = { actions = false },
            title = { Text(entry.symptom) },
            text = { Text(timestamp) },
            confirmButton = { TextButton(onClick = { actions = false; edit() }) { Text("Bearbeiten") } },
            dismissButton = { TextButton(onClick = { actions = false; remove() }) { Text("Entfernen") } }
        )
    }
}

private val severityColors = listOf(
    Color(0xFF2E9C50), Color(0xFF80A631), Color(0xFFDAB019), Color(0xFFE87B24), Color(0xFFD83937)
)

@Composable
private fun SeverityDots(severity: Int) {
    val description = "Schweregrad $severity von ${severityColors.size} · ${severityLabels[severity - 1]}"
    Row(
        Modifier.semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        severityColors.forEachIndexed { index, color ->
            val fill = if (index + 1 == severity) {
                Modifier.background(color, CircleShape)
            } else {
                Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            }
            Box(Modifier.size(11.dp).then(fill))
        }
    }
}

@Composable
private fun EntryNote(note: String) {
    Text(
        note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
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
    original: LogEntry?,
    dismiss: () -> Unit,
    save: (LogEntry) -> Unit
) {
    val context = rememberPickerContext()
    val names = symptoms.map { it.name }.toMutableList()
    original?.symptom?.let { if (it !in names) names.add(0, it) }
    var symptom by rememberSaveable { mutableStateOf(original?.symptom ?: names.singleOrNull()) }
    var severity by rememberSaveable { mutableIntStateOf(original?.severity ?: 0) }
    var note by rememberSaveable { mutableStateOf(original?.note.orEmpty()) }
    var timestamp by rememberSaveable {
        mutableStateOf((original?.time ?: LocalDateTime.now().withSecond(0).withNano(0)).toString())
    }
    var expanded by remember { mutableStateOf(false) }
    val time = LocalDateTime.parse(timestamp)

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (original == null) "Neuer Eintrag" else "Eintrag bearbeiten") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = symptom.orEmpty(), onValueChange = {},
                        readOnly = true, singleLine = true,
                        label = { Text("Symptom") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        names.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = {
                                symptom = option
                                expanded = false
                            })
                        }
                    }
                }
                OutlinedButton(onClick = {
                    pickDate(context, time.toLocalDate()) {
                        timestamp = LocalDateTime.of(it, time.toLocalTime()).toString()
                    }
                }) { Text("Datum · ${time.format(dateFormat)}") }
                OutlinedButton(onClick = {
                    TimePickerDialog(
                        context,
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
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Notiz (optional)") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = symptom != null && severity > 0, onClick = {
                symptom?.let { save(LogEntry(it, severity, time, note.trim())) }
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Abbrechen") } }
    )
}

private val LocalDarkMode = compositionLocalOf { false }

@Composable
internal fun rememberPickerContext(): Context {
    val context = LocalContext.current
    val dark = LocalDarkMode.current
    return remember(context, dark) {
        val configuration = Configuration()
        configuration.setLocale(Locale.GERMANY)
        configuration.uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val theme = if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
        ContextThemeWrapper(context, theme).apply { applyOverrideConfiguration(configuration) }
    }
}

internal fun pickDate(context: Context, date: LocalDate, onSelect: (LocalDate) -> Unit) {
    DatePickerDialog(
        context,
        { _, year, month, day -> onSelect(LocalDate.of(year, month + 1, day)) },
        date.year, date.monthValue - 1, date.dayOfMonth
    ).show()
}
