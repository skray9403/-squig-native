package dev.squignative.app
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable fun SettingsScreen(
 darkTheme:Boolean,onDarkThemeChange:(Boolean)->Unit,dynamicColor:Boolean,onDynamicColorChange:(Boolean)->Unit,
 smoothing:Float,onSmoothingChange:(Float)->Unit,normalized:Boolean,onNormalizedChange:(Boolean)->Unit
) {
 Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
  Text("Settings",style=MaterialTheme.typography.headlineSmall)
  Text("Appearance and graph defaults",color=MaterialTheme.colorScheme.onSurfaceVariant)
  Card { Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
   Text("Appearance",style=MaterialTheme.typography.titleMedium)
   SettingSwitch("OLED dark theme","Use a true black canvas and dark elevated surfaces.",darkTheme,onDarkThemeChange)
   SettingSwitch("Dynamic colour","Use Android system colours instead of the Squig Native palette.",dynamicColor,onDynamicColorChange)
  } }
  Card { Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
   Text("Graph defaults",style=MaterialTheme.typography.titleMedium)
   SettingSwitch("Normalize at 500 Hz","Align curves at 500 Hz before comparison.",normalized,onNormalizedChange)
   Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
     Text("Smoothing",style=MaterialTheme.typography.bodyMedium)
     Text((smoothing*100).toInt().toString()+"%",style=MaterialTheme.typography.labelLarge)
    }
    Slider(value=smoothing,onValueChange=onSmoothingChange,valueRange=0f..1f)
   }
  } }
  Card { Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
   Text("Measurement handling",style=MaterialTheme.typography.titleMedium)
   Text("Imported curves and generated targets are stored locally. Synthetic demo curves are labelled and are not real measurements.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
  } }
 }
}
@Composable private fun SettingSwitch(title:String,description:String,checked:Boolean,onCheckedChange:(Boolean)->Unit) {
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
  Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
   Text(title,style=MaterialTheme.typography.bodyLarge)
   Text(description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
  }
  Switch(checked=checked,onCheckedChange=onCheckedChange)
 }
}
