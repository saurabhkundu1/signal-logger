package com.applify.signalatlas.ui

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat as AndroidDateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.applify.signalatlas.R
import com.applify.signalatlas.data.AppThemeMode
import com.applify.signalatlas.data.LocalSignalStore
import com.applify.signalatlas.data.NamedAreaSignalSummary
import com.applify.signalatlas.data.OperatorDateGroup
import com.applify.signalatlas.data.SignalReading
import com.applify.signalatlas.data.SignalStrengthTier
import com.applify.signalatlas.data.groupReadingsByDateAndOperator
import com.applify.signalatlas.data.signalSnapshot
import com.applify.signalatlas.service.SignalLoggerForegroundService
import com.applify.signalatlas.telephony.TelephonySignalManager
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private val LightColors = lightColorScheme(
    primary = Color(0xFF006874),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF9EEFFD),
    onPrimaryContainer = Color(0xFF001F24),
    secondary = Color(0xFF4A6267),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDE7EC),
    onSecondaryContainer = Color(0xFF051F23),
    tertiary = Color(0xFF525E7D),
    tertiaryContainer = Color(0xFFDAE2FF),
    onTertiaryContainer = Color(0xFF0E1B37),
    background = Color(0xFFF5FAFB),
    onBackground = Color(0xFF171D1E),
    surface = Color(0xFFF5FAFB),
    onSurface = Color(0xFF171D1E),
    surfaceVariant = Color(0xFFDBE4E6),
    onSurfaceVariant = Color(0xFF3F484A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEFF5F6),
    surfaceContainer = Color(0xFFE9EFF0),
    surfaceContainerHigh = Color(0xFFE3E9EA),
    surfaceContainerHighest = Color(0xFFDEE3E5),
    outline = Color(0xFF6F797A),
    outlineVariant = Color(0xFFBFC8CA),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF82D3E0),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFF9EEFFD),
    secondary = Color(0xFFB1CBD0),
    onSecondary = Color(0xFF1C3438),
    secondaryContainer = Color(0xFF334B4F),
    onSecondaryContainer = Color(0xFFCDE7EC),
    tertiary = Color(0xFFBAC6EA),
    tertiaryContainer = Color(0xFF3B4664),
    onTertiaryContainer = Color(0xFFDAE2FF),
    background = Color(0xFF0E1415),
    onBackground = Color(0xFFDEE3E5),
    surface = Color(0xFF0E1415),
    onSurface = Color(0xFFDEE3E5),
    surfaceVariant = Color(0xFF3F484A),
    onSurfaceVariant = Color(0xFFBFC8CA),
    surfaceContainerLowest = Color(0xFF090F10),
    surfaceContainerLow = Color(0xFF171D1E),
    surfaceContainer = Color(0xFF1B2122),
    surfaceContainerHigh = Color(0xFF252B2C),
    surfaceContainerHighest = Color(0xFF303637),
    outline = Color(0xFF899294),
    outlineVariant = Color(0xFF3F484A),
)

class MainActivity : ComponentActivity() {
    private lateinit var signalManager: TelephonySignalManager
    private val hasPermissions = mutableStateOf(false)
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermissions.value = hasRequiredPermissions()
        if (hasPermissions.value) signalManager.startListening()
    }
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        exportTextAsync(uri, { LocalSignalStore(this).toCsv() }, "Signal history exported")
    }
    private val geoJsonExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        exportTextAsync(uri, { LocalSignalStore(this).toGeoJson() }, "Signal map exported")
    }
    private val jsonExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        exportTextAsync(uri, { LocalSignalStore(this).toJson() }, "Signal history exported as JSON")
    }

    private fun exportTextAsync(
        uri: Uri,
        buildPayload: () -> String,
        successMessage: String
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val payload = buildPayload()
                val stream = contentResolver.openOutputStream(uri)
                    ?: error("Could not open the selected file")
                stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(payload)
                }
            }
            withContext(Dispatchers.Main) {
                val msg = if (result.isSuccess) {
                    successMessage
                } else {
                    "Export failed: ${result.exceptionOrNull()?.localizedMessage ?: "I/O error"}"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private var showSettings by mutableStateOf(false)
    private var dataVersion by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showSettings = savedInstanceState?.getBoolean(KEY_SHOW_SETTINGS) ?: false
        val store = LocalSignalStore(this)
        store.pruneExpiredReadings()
        signalManager = TelephonySignalManager(this)
        hasPermissions.value = hasRequiredPermissions()
        if (hasPermissions.value) signalManager.startListening()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showSettings) {
                    showSettings = false
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        setContent {
            var themeMode by remember { mutableStateOf(store.themeMode()) }
            val isDark = when (themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val logging by SignalLoggerForegroundService.isRunningFlow.collectAsState()

            val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val context = LocalContext.current
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (isDark) DarkColors else LightColors
            }
            MaterialTheme(colorScheme = colorScheme) {
                if (showSettings) {
                    SettingsScreen(
                        store = store,
                        granted = hasPermissions.value,
                        loggingActive = logging,
                        themeMode = themeMode,
                        onBack = { showSettings = false },
                        onRequestPermissions = ::requestMissingPermissions,
                        onThemeModeChange = {
                            themeMode = it
                            store.setThemeMode(it)
                        },
                        onExportCsv = { exportLauncher.launch("signal-atlas-readings.csv") },
                        onExportJson = { jsonExportLauncher.launch("signal-atlas-readings.json") },
                        onExportGeoJson = { geoJsonExportLauncher.launch("signal-atlas-readings.geojson") },
                        onDataChanged = { dataVersion++ },
                    )
                } else {
                    SignalAtlasScreen(
                        manager = signalManager,
                        granted = hasPermissions.value,
                        dataVersion = dataVersion,
                        requestPermissions = ::requestMissingPermissions,
                        onOpenSettings = { showSettings = true },
                        exportReadings = { exportLauncher.launch("signal-atlas-readings.csv") },
                        exportGeoJson = { geoJsonExportLauncher.launch("signal-atlas-readings.geojson") },
                        exportJson = { jsonExportLauncher.launch("signal-atlas-readings.json") },
                        onDataChanged = { dataVersion++ },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHOW_SETTINGS, showSettings)
    }

    override fun onResume() {
        super.onResume()
        if (::signalManager.isInitialized) {
            hasPermissions.value = hasRequiredPermissions()
            if (hasPermissions.value) signalManager.startListening() else signalManager.stopListening()
        }
    }

    override fun onPause() {
        if (::signalManager.isInitialized) signalManager.stopListening()
        super.onPause()
    }

    override fun onDestroy() {
        if (::signalManager.isInitialized) signalManager.stopListening()
        super.onDestroy()
    }

    companion object {
        private const val KEY_SHOW_SETTINGS = "show_settings"
    }

    private fun hasRequiredPermissions(): Boolean {
        val phoneGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val locationGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return phoneGranted && locationGranted
    }

    private fun requestMissingPermissions() {
        val required = listOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val missing = required.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }.toMutableList()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }
}

internal fun startLoggerServiceSafely(context: Context, intent: Intent): Boolean {
    return try {
        ContextCompat.startForegroundService(context, intent)
        true
    } catch (_: SecurityException) {
        Toast.makeText(context, "Location permission required to start logging", Toast.LENGTH_SHORT).show()
        false
    } catch (e: IllegalStateException) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            e is ForegroundServiceStartNotAllowedException
        ) {
            Toast.makeText(context, "Cannot start background logging right now", Toast.LENGTH_SHORT).show()
            false
        } else {
            throw e
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignalAtlasScreen(
    manager: TelephonySignalManager,
    granted: Boolean,
    dataVersion: Int,
    requestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    exportReadings: () -> Unit,
    exportGeoJson: () -> Unit,
    exportJson: () -> Unit,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { LocalSignalStore(context) }
    val metric by manager.currentMetric.collectAsState()
    val latest by SignalLoggerForegroundService.latestLoggedMetric.collectAsState()
    var readings by remember(dataVersion) { mutableStateOf(store.read().asReversed()) }
    var areaLabels by remember(dataVersion) { mutableStateOf(store.areaLabels()) }
    var editingArea by remember { mutableStateOf<String?>(null) }
    var areaLabelDraft by remember { mutableStateOf("") }
    var selectedOperator by remember { mutableStateOf("All") }
    val logging by SignalLoggerForegroundService.isRunningFlow.collectAsState()
    val namedAreaSummaries = remember(readings, areaLabels) { store.namedAreaSummaries() }
    LaunchedEffect(latest) { if (latest != null) readings = store.read().asReversed() }
    val operators = listOf("All") + readings.map { it.operatorName }.distinct()
    val filteredReadings = readings.filter { selectedOperator == "All" || it.operatorName == selectedOperator }
    val dateSections = remember(filteredReadings) { groupReadingsByDateAndOperator(filteredReadings) }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text("Signal Atlas", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text("PRIVATE NETWORK FIELD NOTES", fontSize = 9.sp, letterSpacing = 1.3.sp)
                }
            },
            actions = {
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings_rounded),
                        contentDescription = "Settings",
                        tint = Color.White
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF123B49), titleContentColor = Color.White)
        )
    }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(18.dp, 20.dp, 18.dp, 30.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("YOUR CONNECTION, IN CONTEXT", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                    Text("Know your signal.", color = MaterialTheme.colorScheme.onBackground, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                    Text("History stays on-device. Share a location-free snapshot when you choose.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
            }
            item {
                SignalCard(metric.operatorName, metric.signalStrengthDbm, metric.networkType, granted, requestPermissions) {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            signalSnapshot(metric.operatorName, metric.networkType, metric.signalStrengthDbm, metric.signalLevel),
                        )
                    }
                    context.startActivity(Intent.createChooser(share, "Share signal reading"))
                }
            }
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Coverage map", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text("Interactive OpenStreetMap view with live GPS and signal strength color-coding.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        CoverageMapCardContent(readings = readings, hasLocationPermission = granted)
                        if (readings.isNotEmpty()) {
                            Text("Name a familiar area", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(readings.map { it.areaCell }.distinct()) { area ->
                                    val label = areaLabels[area]
                                    FilterChip(
                                        selected = label != null,
                                        onClick = { editingArea = area; areaLabelDraft = label.orEmpty() },
                                        label = { Text(label ?: "Area $area") },
                                    )
                                }
                            }
                            Text("Area names stay on this device and are left out of exports.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        }
                        Text("© OpenStreetMap contributors", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            item { NamedAreaSummaryCard(namedAreaSummaries, areaLabels.isNotEmpty()) }
            item { NetworkAnalyticsCard(readings) }
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("On-device logging", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text("Logs signal readings (${store.recordingInterval().label}). No account or reporting server is used.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Button(onClick = {
                            if (!granted) requestPermissions()
                            else {
                                val intent = Intent(context, SignalLoggerForegroundService::class.java)
                                if (logging) context.stopService(intent)
                                else startLoggerServiceSafely(context, intent)
                            }
                        }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(15.dp)) {
                            Text(if (!granted) "Allow signal and location" else if (logging) "Stop saving readings" else "Start saving readings", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Signal history", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text("Recent readings · dBm", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            operators.forEach { operator ->
                                FilterChip(selected = selectedOperator == operator, onClick = { selectedOperator = operator }, label = { Text(operator) })
                            }
                        }
                        SignalHistoryChart(filteredReadings.take(60).asReversed())
                        Text("The chart shows up to 60 local readings. Lower (more negative) values mean weaker signal.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        OutlinedButton(onClick = exportReadings, modifier = Modifier.fillMaxWidth()) { Text("Export all readings as CSV") }
                        Text("CSV includes time, carrier, network type and signal strength; it excludes location data.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        OutlinedButton(onClick = exportJson, modifier = Modifier.fillMaxWidth()) { Text("Export all readings as JSON") }
                        Text("JSON export includes timestamps, carrier, network type, signal dBm, and approximate 5 km area cell.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        OutlinedButton(onClick = exportGeoJson, modifier = Modifier.fillMaxWidth()) { Text("Export mapped readings as GeoJSON") }
                        Text("GeoJSON export includes coordinates (exact GPS coordinates when Exact GPS precision is selected).", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Text("SAVED ON THIS DEVICE", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                    Text("${readings.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
            if (filteredReadings.isEmpty()) item { Text("No readings saved for this carrier yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            dateSections.forEach { section ->
                item(key = "header_${section.date}") {
                    DateSectionHeader(section.date)
                }
                items(
                    items = section.groups,
                    key = { group -> "${group.date}_${group.operatorName}" }
                ) { group ->
                    OperatorGroupCard(
                        group = group,
                        areaLabels = areaLabels,
                        onDeleteReading = { reading ->
                            store.deleteReading(reading.timestamp)
                            readings = store.read().asReversed()
                            onDataChanged()
                        }
                    )
                }
            }
        }
    }

    editingArea?.let { area ->
        AlertDialog(
            onDismissRequest = { editingArea = null },
            title = { Text("Name this area") },
            text = {
                OutlinedTextField(
                    value = areaLabelDraft,
                    onValueChange = { areaLabelDraft = it.take(32) },
                    label = { Text("Place name") },
                    supportingText = { Text("Up to 32 characters. Leave blank to remove the name.") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setAreaLabel(area, areaLabelDraft)
                    areaLabels = store.areaLabels()
                    editingArea = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingArea = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NamedAreaSummaryCard(summaries: List<NamedAreaSignalSummary>, hasNamedAreas: Boolean) {
    val context = LocalContext.current
    val dateFormat = remember(context) { AndroidDateFormat.getDateFormat(context) }
    val timeFormat = remember(context) { AndroidDateFormat.getTimeFormat(context) }
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Past seven days by place", fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Text("Median signal · weakest areas first", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            if (summaries.isEmpty()) {
                Text(
                    if (hasNamedAreas) "No saved readings from named areas in the past seven days."
                    else "Name a familiar area to start comparing places.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            } else {
                summaries.forEach { summary ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(summary.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${summary.operatorName} · ${summary.readingCount} ${if (summary.readingCount == 1) "reading" else "readings"}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )
                                val latestReading = Date(summary.latestReadingAt)
                                Text(
                                    "Latest ${dateFormat.format(latestReading)} · ${timeFormat.format(latestReading)}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp,
                                )
                            }
                            Text("${summary.medianDbm} dBm", fontWeight = FontWeight.Bold)
                        }
                        NamedAreaSignalTrend(summary)
                    }
                }
            }
            Text(
                "Uses only saved readings. Logging gaps and the 2,000-reading history limit can shorten coverage.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun NamedAreaSignalTrend(summary: NamedAreaSignalSummary) {
    val barColor = MaterialTheme.colorScheme.primary
    val locale = LocalConfiguration.current.locales[0]
    val dates = remember(locale) { DateTimeFormatter.ofPattern("d/M", locale) }
    val spokenDates = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM", locale) }
    val values = summary.dailyTrend.mapNotNull { it.medianDbm }
    val min = values.minOrNull() ?: 0
    val max = values.maxOrNull() ?: 0
    val range = (max.toLong() - min.toLong()).coerceAtLeast(1L).toFloat()
    val accessibleSummary = remember(summary) {
        buildString {
            append("Daily median signal in dBm for ${summary.name} on ${summary.operatorName}. Taller bars mean stronger reception. ")
            append(summary.dailyTrend.joinToString(". ") { day ->
                val date = day.date.format(spokenDates)
                if (day.medianDbm == null) "$date: no readings"
                else "$date: ${day.medianDbm} dBm from ${day.readingCount} ${if (day.readingCount == 1) "reading" else "readings"}"
            })
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "Daily median dBm · oldest to newest · — means no readings",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
        )
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = accessibleSummary },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            summary.dailyTrend.forEach { day ->
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(25.dp), contentAlignment = Alignment.BottomCenter) {
                        day.medianDbm?.let { dbm ->
                            val barHeight = if (max == min) 14.dp else {
                                (4f + 21f * (dbm.toLong() - min.toLong()).toFloat() / range).dp
                            }
                            Box(
                                Modifier.width(8.dp).height(barHeight)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(barColor),
                            )
                        }
                    }
                    Text(day.date.format(dates), fontSize = 8.sp, maxLines = 1)
                    Text(day.medianDbm?.toString() ?: "—", fontSize = 9.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SignalHistoryChart(readings: List<SignalReading>) {
    val lineColor = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(130.dp)) {
        if (readings.size < 2) return@Canvas
        val values = readings.map { it.signalStrengthDbm.toFloat() }
        val min = (values.minOrNull() ?: -120f) - 5f
        val max = (values.maxOrNull() ?: -40f) + 5f
        val range = (max - min).coerceAtLeast(1f)
        val points = values.mapIndexed { index, value ->
            androidx.compose.ui.geometry.Offset(
                x = size.width * index / (values.size - 1),
                y = size.height * (1f - (value - min) / range)
            )
        }
        points.zipWithNext().forEach { (start, end) ->
            drawLine(lineColor, start, end, strokeWidth = 3.dp.toPx())
        }
        points.forEach { drawCircle(lineColor, radius = 3.dp.toPx(), center = it) }
    }
}

@Composable
private fun SignalCard(operator: String, dbm: Int, network: String, granted: Boolean, request: () -> Unit, shareReading: () -> Unit) {
    Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF123B49), Color(0xFF176E77), Color(0xFF248B8C)))).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("LIVE READING", color = Color(0xFFB9DFDF), fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
            Text(if (granted) operator else "Permission needed", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (granted && dbm != TelephonySignalManager.UNAVAILABLE_DBM) "$dbm" else "—",
                    color = Color.White,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(" dBm · ${if (granted) network else "cellular"}", color = Color(0xFFD2E8E8), modifier = Modifier.padding(bottom = 7.dp))
            }
            if (granted) {
                val (qualityLabel, qualityColor) = when {
                    dbm == TelephonySignalManager.UNAVAILABLE_DBM -> "● Unavailable" to Color(0xFFD2E8E8)
                    dbm >= -85 -> "● Excellent Reception" to Color(0xFF34D399)
                    dbm >= -95 -> "● Good Reception" to Color(0xFF6EE7B7)
                    dbm >= -105 -> "● Fair Reception" to Color(0xFFFBBF24)
                    else -> "● Poor Reception" to Color(0xFFF87171)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0x33000000)
                ) {
                    Text(
                        text = qualityLabel,
                        color = qualityColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            if (!granted) Text("Allow phone and approximate location access once. Android remembers the choice unless it is revoked or set to one-time access.", color = Color(0xFFD2E8E8), fontSize = 13.sp)
            if (granted) TextButton(onClick = shareReading, modifier = Modifier.align(Alignment.End)) {
                Text("Share reading", color = Color.White)
            }
        }
    }
}

@Composable
private fun DateSectionHeader(date: LocalDate) {
    val today = LocalDate.now()
    val locale = LocalConfiguration.current.locales[0]
    val formatted = remember(date, locale) { date.format(DateTimeFormatter.ofPattern("d MMM", locale)) }
    val label = when (date) {
        today -> "Today · $formatted"
        today.minusDays(1) -> "Yesterday · $formatted"
        else -> formatted
    }
    Text(
        text = label,
        color = MaterialTheme.colorScheme.onBackground,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun OperatorGroupCard(
    group: OperatorDateGroup,
    areaLabels: Map<String, String>,
    onDeleteReading: (SignalReading) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val tier = SignalStrengthTier.fromDbm(group.avgDbm)
    val countLabel = if (group.readings.size == 1) "1 recording" else "${group.readings.size} recordings"

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(group.operatorName, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = group.primaryNetworkType,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        "$countLabel · Tap to ${if (expanded) "collapse" else "inspect"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "Avg ${group.avgDbm} dBm",
                        color = Color(tier.colorHex),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    group.readings.forEach { reading ->
                        val timeStr = remember(reading.timestamp, locale) {
                            SimpleDateFormat("HH:mm:ss", locale).format(Date(reading.timestamp))
                        }
                        val readingTier = SignalStrengthTier.fromDbm(reading.signalStrengthDbm)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "$timeStr · ${reading.networkType}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Area ${areaLabels[reading.areaCell] ?: reading.areaCell}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "${reading.signalStrengthDbm} dBm",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(readingTier.colorHex),
                                modifier = Modifier.padding(end = 4.dp)
                            )
                            IconButton(
                                onClick = { onDeleteReading(reading) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete_rounded),
                                    contentDescription = "Delete reading",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkAnalyticsCard(readings: List<SignalReading>) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Network & signal analytics", fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Text(
                "Aggregated statistics across your on-device history",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )

            if (readings.isEmpty()) {
                Text(
                    "Start logging to compute network signal metrics and technology distribution.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            } else {
                val dbmList = readings.map { it.signalStrengthDbm }
                val minDbm = dbmList.minOrNull()
                val maxDbm = dbmList.maxOrNull()
                val avgDbm = if (dbmList.isNotEmpty()) (dbmList.sum().toDouble() / dbmList.size).toInt() else null

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatPill("Strongest", if (maxDbm != null) "$maxDbm dBm" else "—", Color(0xFF10B981))
                    StatPill("Average", if (avgDbm != null) "$avgDbm dBm" else "—", MaterialTheme.colorScheme.primary)
                    StatPill("Weakest", if (minDbm != null) "$minDbm dBm" else "—", Color(0xFFEF4444))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)

                Text("Technology distribution", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                val totalCount = readings.size
                val lteCount = readings.count { it.networkType.contains("LTE", ignoreCase = true) || it.networkType.contains("4G", ignoreCase = true) }
                val nrCount = readings.count { it.networkType.contains("NR", ignoreCase = true) || it.networkType.contains("5G", ignoreCase = true) }
                val otherCount = (totalCount - lteCount - nrCount).coerceAtLeast(0)

                val ltePct = if (totalCount > 0) (lteCount * 100) / totalCount else 0
                val nrPct = if (totalCount > 0) (nrCount * 100) / totalCount else 0
                val otherPct = (100 - ltePct - nrPct).coerceAtLeast(0)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TechProgressBar("5G (NR)", nrPct, nrCount, Color(0xFF78D1D8))
                    TechProgressBar("4G (LTE)", ltePct, lteCount, MaterialTheme.colorScheme.primary)
                    if (otherCount > 0) {
                        TechProgressBar("3G / Other", otherPct, otherCount, Color(0xFFE1A36D))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
private fun TechProgressBar(label: String, percentage: Int, count: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("$label · $percentage%", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("$count samples", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { percentage / 100f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    }
}

