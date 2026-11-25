package dev.squignative.app

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun EqScreen(curves: List<ResponseCurve>) {
    val context = LocalContext.current
    val measurement = curves.firstOrNull { it.kind == CurveKind.MEASUREMENT }
    val target = curves.firstOrNull { it.kind == CurveKind.TARGET }
    var result by remember(measurement?.id, target?.id) { mutableStateOf<PeqResult?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("EQ studio", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Create a practical correction draft from one measurement and one target.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Measurement", style = MaterialTheme.typography.labelLarge)
                Text(measurement?.name ?: "Import or select a measurement")
                Text("Target", style = MaterialTheme.typography.labelLarge)
                Text(target?.name ?: "Generate or import a target")
            }
        }

        Button(
            onClick = {
                if (measurement != null && target != null) {
                    result = EqGenerator.generate(measurement, target)
                }
            },
            enabled = measurement != null && target != null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Generate 10-band PEQ draft")
        }

        result?.let { generated ->
            Card {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Suggested filters", style = MaterialTheme.typography.titleMedium)
                    Text("Preamp: " + String.format(java.util.Locale.US, "%.2f dB", generated.preampDb))
                    if (generated.filters.isEmpty()) {
                        Text("The selected curves are already close at the sampled frequencies.")
                    }
                    generated.filters.forEach { filter ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("PK " + filter.index + " · " + filter.frequencyHz.toInt() + " Hz")
                            Text(String.format(java.util.Locale.US, "%+.2f dB · Q %.2f", filter.gainDb, filter.q))
                        }
                    }
                    Text(
                        "This is a coarse ten-centre starting point, not a full iterative AutoEQ optimisation. Check the result by listening and account for your measurement rig.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { shareText(context, EqGenerator.parametricText(generated), "Export parametric EQ") },
                    modifier = Modifier.weight(1f)
                ) { Text("Export PEQ") }
                Button(
                    onClick = {
                        shareText(
                            context,
                            EqGenerator.graphicEqText(measurement!!, target!!),
                            "Export GraphicEQ"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Export GraphicEQ") }
            }
        }
    }
}

private fun shareText(context: android.content.Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, title))
}
