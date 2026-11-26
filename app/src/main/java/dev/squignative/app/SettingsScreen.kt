package dev.squignative.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    smoothing: Float,
    onSmoothingChange: (Float) -> Unit,
    normalized: Boolean,
    onNormalizedChange: (Boolean) -> Unit,
    enabledCatalogSourceIds: Set<String> = SquigCatalogSources.all.filter { it.canBrowse }.map { it.id }.toSet(),
    onCatalogSourcesChange: (Set<String>) -> Unit = {},
    repositoryStats: LocalRepositoryStats = LocalRepositoryStats(0, 0, 0),
    onClearRepository: () -> Unit = {},
    onResetDemoData: () -> Unit = {}
) {
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Card {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "OLED Dark"
                                    }
                                )
                            }
                        )
                    }
                }
                SettingSwitch(
                    "Dynamic colour",
                    "Use Android system colours instead of the Squig Native palette.",
                    dynamicColor,
                    onDynamicColorChange
                )
            }
        }

        Card {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Graph defaults", style = MaterialTheme.typography.titleMedium)
                SettingSwitch(
                    "Normalize at 500 Hz",
                    "Align curves at 500 Hz before comparison.",
                    normalized,
                    onNormalizedChange
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Smoothing", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            String.format(Locale.US, "1/%.0f oct", 1.0 / CurveMath.sigmaOctaves(smoothing)),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Slider(value = smoothing, onValueChange = onSmoothingChange, valueRange = 0f..1f)
                }
            }
        }

        Card {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Measurement catalogues", style = MaterialTheme.typography.titleMedium)
                Text("Enabled sources are searched together by default. Disable sources you do not want in search results.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SquigCatalogSources.all.filter { it.canBrowse }.forEach { source ->
                    SettingSwitch(source.name, source.description, source.id in enabledCatalogSourceIds) { enabled ->
                        onCatalogSourcesChange(if (enabled) enabledCatalogSourceIds + source.id else enabledCatalogSourceIds - source.id)
                    }
                }
            }
        }

        Card {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Offline repository", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${repositoryStats.measurementCount} measurement files · ${repositoryStats.targetCount} target files",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Downloaded data uses ${repositoryStats.totalBytes / 1024} KB. Files are stored privately on this device, outside the APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { confirmClear = true },
                    enabled = repositoryStats.measurementCount + repositoryStats.targetCount > 0,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Clear downloaded measurements and targets") }
            }
        }

        Card {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Curve storage", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Imported and generated curves remain in the app's local curve library, separately from the downloadable source-file cache.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onResetDemoData, modifier = Modifier.fillMaxWidth()) {
                    Text("Restore synthetic demo curves")
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear offline repository?") },
            text = { Text("Downloaded measurement and target files will be removed. Curves already imported into your local curve library will remain.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearRepository()
                }) { Text("Clear downloads") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
