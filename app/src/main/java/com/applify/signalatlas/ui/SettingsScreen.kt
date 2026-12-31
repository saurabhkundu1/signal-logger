package com.applify.signalatlas.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.applify.signalatlas.R
import com.applify.signalatlas.data.AppThemeMode
import com.applify.signalatlas.data.LocalSignalStore
import com.applify.signalatlas.data.LocationPrecision
import com.applify.signalatlas.data.MinDistanceFilter
import com.applify.signalatlas.data.RecordingInterval
import com.applify.signalatlas.data.RetentionPeriod
import com.applify.signalatlas.data.SignalStrengthTier
import com.applify.signalatlas.service.SignalLoggerForegroundService

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    store: LocalSignalStore,
    granted: Boolean,
    loggingActive: Boolean,
    themeMode: AppThemeMode,
    onBack: () -> Unit,
    onRequestPermissions: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onExportGeoJson: () -> Unit,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    var interval by remember { mutableStateOf(store.recordingInterval()) }
    var distanceFilter by remember { mutableStateOf(store.minDistanceFilter()) }
    var precision by remember { mutableStateOf(store.locationPrecision()) }
    var retention by remember { mutableStateOf(store.retentionPeriod()) }
    var areaLabels by remember { mutableStateOf(store.areaLabels()) }

    var showIntervalDialog by rememberSaveable { mutableStateOf(false) }
    var showDistanceDialog by rememberSaveable { mutableStateOf(false) }
    var showPrecisionDialog by rememberSaveable { mutableStateOf(false) }
    var showRetentionDialog by rememberSaveable { mutableStateOf(false) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    var editingArea by remember { mutableStateOf<String?>(null) }
    var areaDraft by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold, fontSize = 19.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back_rounded),
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF123B49),
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. SIGNAL RECORDING
            SettingsSectionHeader("Signal Recording")
            SettingsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-recording", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "Log readings automatically via foreground service",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = loggingActive,
                        onCheckedChange = { enable ->
                            if (!granted) {
                                onRequestPermissions()
                            } else {
                                store.setAutoRecordingEnabled(enable)
                                val intent = Intent(context, SignalLoggerForegroundService::class.java)
                                if (enable) startLoggerServiceSafely(context, intent)
                                else context.stopService(intent)
                            }
                        }
                    )
                }

                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                SettingsValueRow(
                    title = "Recording Time Interval",
                    value = interval.label,
                    onClick = { showIntervalDialog = true }
                )

                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                SettingsValueRow(
                    title = "Log only when moving",
                    value = distanceFilter.label,
                    onClick = { showDistanceDialog = true }
                )
            }

            // 2. MAP & LOCATION
            SettingsSectionHeader("Map & Location")
            SettingsCard {
                SettingsValueRow(
                    title = "Location precision",
                    value = precision.label,
                    onClick = { showPrecisionDialog = true }
                )

                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Text("Familiar area names", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                if (areaLabels.isEmpty()) {
                    Text(
                        "No familiar areas named yet. Tap an area chip on the Coverage map to name one.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                } else {
                    areaLabels.entries.forEachIndexed { idx, (cell, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        editingArea = cell
                                        areaDraft = label
                                    }
                            ) {
                                Text(label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text("Area $cell", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            }
                            IconButton(
                                onClick = {
                                    store.setAreaLabel(cell, "")
                                    areaLabels = store.areaLabels()
                                    onDataChanged()
                                }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete_rounded),
                                    contentDescription = "Remove area name",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (idx < areaLabels.size - 1) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        }
                    }
                }
            }

            // 3. APPEARANCE & THRESHOLDS
            SettingsSectionHeader("Appearance & Thresholds")
            SettingsCard {
                Text("Theme Mode", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AppThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = AppThemeMode.entries.size)
                        ) {
                            Text(mode.label, fontSize = 13.sp)
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Text("Signal strength thresholds", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                SignalStrengthTier.entries.forEach { tier ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(tier.colorHex))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(tier.label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            tier.thresholdText,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. DATA & PRIVACY
            SettingsSectionHeader("Data & Privacy")
            SettingsCard {
                SettingsValueRow(
                    title = "Data retention period",
                    value = retention.label,
                    onClick = { showRetentionDialog = true }
                )

                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Text("Export saved logs", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) {
                        Text("CSV", fontSize = 13.sp)
                    }
                    OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f)) {
                        Text("JSON", fontSize = 13.sp)
                    }
                    OutlinedButton(onClick = onExportGeoJson, modifier = Modifier.weight(1f)) {
                        Text("GeoJSON", fontSize = 13.sp)
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showClearDialog = true }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Clear all saved history",
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            "Permanently delete all locally stored signal readings",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (showIntervalDialog) {
        SingleChoiceSettingsDialog(
            title = "Recording Time Interval",
            options = RecordingInterval.entries,
            selected = interval,
            labelOf = { it.label },
            onSelect = {
                interval = it
                store.setRecordingInterval(it)
                showIntervalDialog = false
            },
            onDismiss = { showIntervalDialog = false }
        )
    }

    if (showDistanceDialog) {
        SingleChoiceSettingsDialog(
            title = "Log only when moving",
            options = MinDistanceFilter.entries,
            selected = distanceFilter,
            labelOf = { it.label },
            onSelect = {
                distanceFilter = it
                store.setMinDistanceFilter(it)
                showDistanceDialog = false
            },
            onDismiss = { showDistanceDialog = false }
        )
    }

    if (showPrecisionDialog) {
        SingleChoiceSettingsDialog(
            title = "Location Precision",
            options = LocationPrecision.entries,
            selected = precision,
            labelOf = { it.label },
            onSelect = {
                precision = it
                store.setLocationPrecision(it)
                showPrecisionDialog = false
            },
            onDismiss = { showPrecisionDialog = false }
        )
    }

    if (showRetentionDialog) {
        SingleChoiceSettingsDialog(
            title = "Data Retention Period",
            options = RetentionPeriod.entries,
            selected = retention,
            labelOf = { it.label },
            onSelect = {
                retention = it
                store.setRetentionPeriod(it)
                onDataChanged()
                showRetentionDialog = false
            },
            onDismiss = { showRetentionDialog = false }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear all history?") },
            text = { Text("This will permanently remove all saved signal readings from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    store.clearAllReadings()
                    onDataChanged()
                    showClearDialog = false
                }) { Text("Clear", color = Color(0xFFDC2626)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }

    editingArea?.let { cell ->
        AlertDialog(
            onDismissRequest = { editingArea = null },
            title = { Text("Rename area") },
            text = {
                OutlinedTextField(
                    value = areaDraft,
                    onValueChange = { areaDraft = it.take(32) },
                    label = { Text("Place name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setAreaLabel(cell, areaDraft)
                    areaLabels = store.areaLabels()
                    onDataChanged()
                    editingArea = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingArea = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            content = content
        )
    }
}

@Composable
private fun SettingsValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun <T> SingleChoiceSettingsDialog(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = option == selected, onClick = { onSelect(option) })
                        Spacer(Modifier.width(8.dp))
                        Text(labelOf(option), fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
