package dev.squignative.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    enabledSourceIds: List<String>,
    onEnabledSourceIdsChange: (List<String>) -> Unit,
    repositoryStats: LocalRepositoryStats = LocalRepositoryStats(0, 0, 0),
    onClearRepository: () -> Unit = {},
    onResetDemoData: () -> Unit = {},
    onBack: () -> Unit = {}
) {
    var confirmClear by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var recentlyMovedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recentlyMovedId) {
        if (recentlyMovedId != null) {
            delay(420)
            recentlyMovedId = null
        }
    }

    val browsableById = remember {
        SquigCatalogSources.all.filter { it.canBrowse }.associateBy { it.id }
    }
    val orderedSources = remember(enabledSourceIds) {
        val enabled = enabledSourceIds.mapNotNull { browsableById[it] }
        val disabled = SquigCatalogSources.all.filter { it.canBrowse && it.id !in enabledSourceIds }
        enabled + disabled
    }

    fun toggleSource(id: String, checked: Boolean) {
        val next = if (checked) {
            (enabledSourceIds + id).distinct()
        } else {
            enabledSourceIds.filterNot { it == id }
        }
        onEnabledSourceIdsChange(next)
    }

    fun movePriority(id: String, delta: Int) {
        val idx = enabledSourceIds.indexOf(id)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, enabledSourceIds.lastIndex)
        if (target == idx) return
        val mutable = enabledSourceIds.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(target, item)
        recentlyMovedId = id
        onEnabledSourceIdsChange(mutable)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = AppSpacing.sm),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xl)
        ) {
            // Section 1: Appearance (System | Light | Dark — always Material 3 Expressive)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = AppSpacing.sm, bottom = 6.dp)
                )
                Surface(
                    shape = groupedItemShape(0, 1),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    ExpressiveToggleGroup(
                        options = listOf("System", "Light", "Dark"),
                        selectedIndex = ThemeMode.entries.indexOf(themeMode).coerceAtLeast(0),
                        onSelect = { idx -> onThemeModeChange(ThemeMode.entries[idx]) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    )
                }
            }

            // Section 2: Catalogue sources & search priority
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = AppSpacing.sm, end = AppSpacing.xs, bottom = AppSpacing.xs),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Catalogue sources & priority",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${enabledSourceIds.size} active",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "Search scans enabled sources from #1 downward. Use arrows to reorder priority.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = AppSpacing.sm, bottom = 6.dp)
                )
                orderedSources.forEachIndexed { index, source ->
                    val enabledIdx = enabledSourceIds.indexOf(source.id)
                    val isEnabled = enabledIdx >= 0
                    val rowBg by animateColorAsState(
                        targetValue = if (recentlyMovedId == source.id) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        animationSpec = tween(220),
                        label = "source_move_flash"
                    )
                    Surface(
                        shape = groupedItemShape(index, orderedSources.size),
                        color = rowBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isEnabled,
                                onCheckedChange = { toggleSource(source.id, it) }
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = if (isEnabled) "#${enabledIdx + 1} · ${source.name}" else source.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isEnabled) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = source.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isEnabled) {
                                IconButton(
                                    onClick = { movePriority(source.id, -1) },
                                    enabled = enabledIdx > 0,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Move ${source.name} up"
                                    )
                                }
                                IconButton(
                                    onClick = { movePriority(source.id, +1) },
                                    enabled = enabledIdx < enabledSourceIds.lastIndex,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Move ${source.name} down"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Section 3: Offline repository
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Offline repository",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = AppSpacing.sm, bottom = 6.dp)
                )
                Surface(
                    shape = groupedItemShape(0, 1),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "${repositoryStats.measurementCount} measurement files · ${repositoryStats.targetCount} target files",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            "${repositoryStats.totalBytes / 1024} KB cached privately on this device. Imported curves remain in your local library.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = { confirmClear = true },
                            enabled = repositoryStats.measurementCount + repositoryStats.targetCount > 0,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Clear downloaded cache…")
                        }
                    }
                }
            }

            // Section 4: Curve library
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Curve library",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = AppSpacing.sm, bottom = 6.dp)
                )
                Surface(
                    shape = groupedItemShape(0, 1),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "Replaces your current active library with the two synthetic demonstration curves.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = { confirmReset = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Text("Restore synthetic demo curves…")
                        }
                    }
                }
            }

            Spacer(Modifier.height(AppSpacing.xxxl))
        }
        EdgeFeather(top = true, modifier = Modifier.align(Alignment.TopCenter))
        EdgeFeather(top = false, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear offline cache?") },
            text = {
                Text("Downloaded measurement and target source files will be removed. Curves already added to your local library remain intact.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearRepository()
                }) { Text("Clear cache") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Restore demo curves?") },
            text = {
                Text("Your current local curve library will be replaced with synthetic sample curves. Downloaded cache files stay intact.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetDemoData()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            }
        )
    }
}
