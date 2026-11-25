package dev.squignative.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
 private var pendingShare by mutableStateOf<String?>(null)
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);pendingShare=intent?.let(::extractIncomingText);setContent{SquigNativeApp(pendingShare){pendingShare=null}}}
 override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);pendingShare=extractIncomingText(intent)}
 private fun extractIncomingText(intent:Intent):String?=intent.dataString?:intent.getStringExtra(Intent.EXTRA_TEXT)
}
private enum class AppTab(val title:String){GRAPH("Graph"),TARGET("Target"),EQ("EQ"),LIBRARY("Library"),SETTINGS("Settings")}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun SquigNativeApp(pendingShare:String?,onShareConsumed:()->Unit) {
 val context=LocalContext.current
 val systemDark = isSystemInDarkTheme()
 var darkTheme by remember { mutableStateOf(systemDark) }
 var dynamicColor by remember { mutableStateOf(false) }
 val curves=remember { mutableStateListOf<ResponseCurve>().apply { val stored=CurveStore.load(context);if(stored.isEmpty())addAll(DemoData.samples())else addAll(stored) } }
 val scope=rememberCoroutineScope()
 var tabIndex by remember { mutableIntStateOf(0) }
 var status by remember { mutableStateOf("Example curves are synthetic. Import measurements to analyse real IEMs.") }
 var importAsTarget by remember { mutableStateOf(false) }
 var smoothing by remember { mutableFloatStateOf(.18f) }
 var normalized by remember { mutableStateOf(true) }
 fun saveLibrary(){CurveStore.save(context,curves.toList())}
 fun addCurve(curve:ResponseCurve){curves.removeAll{it.id==curve.id};curves.add(curve);saveLibrary()}
 fun updateCurve(curve:ResponseCurve){val i=curves.indexOfFirst{it.id==curve.id};if(i>=0){curves[i]=curve;saveLibrary()}}
 fun deleteCurve(id:String){curves.removeAll{it.id==id};saveLibrary()}
 val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
  if(uri!=null)scope.launch {
   try {
    val body=withContext(Dispatchers.IO){context.contentResolver.openInputStream(uri)?.bufferedReader()?.use{it.readText()}?:error("Could not read selected file.")}
    val points=ResponseParser.parse(body)
    if(points.size<2)status="No valid frequency / dB pairs found. Expected two columns: frequency Hz, level dB."
    else {val title=uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.ifBlank{"Imported curve"}?:"Imported curve";addCurve(ResponseCurve(name=title,kind=if(importAsTarget)CurveKind.TARGET else CurveKind.MEASUREMENT,points=points,source="Local file import"));status="Imported "+title+" ("+points.size+" points)."}
   }catch(e:Exception){status="Import failed: "+(e.message?:"unknown error")}
  }
 }
 val requestImport:(Boolean)->Unit={asTarget->importAsTarget=asTarget;importLauncher.launch(arrayOf("text/plain","text/csv","application/octet-stream"))}
 LaunchedEffect(pendingShare){
  val link=pendingShare?:return@LaunchedEffect
  status="Resolving shared Squiglink curves…"
  try {val imported=withContext(Dispatchers.IO){SquigShareImporter.load(link)};imported.forEach(::addCurve);status="Imported "+imported.size+" curve(s) from the shared link.";tabIndex=0}
  catch(e:Exception){status="Share import failed: "+(e.message?:"unknown error")}
  finally{onShareConsumed()}
 }
 ExpressiveNativeTheme(darkTheme=darkTheme,dynamicColor=dynamicColor) {
  Scaffold(
   modifier=Modifier.fillMaxSize(),
   topBar={CenterAlignedTopAppBar(title={Text("Squig Native",style=MaterialTheme.typography.titleLarge)},colors=TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor=MaterialTheme.colorScheme.background))},
   bottomBar={FloatingMorphingNavigationDock(
    destinations=listOf(
     MorphNavDestination("graph","Graph",Icons.Filled.ShowChart),
     MorphNavDestination("target","Target",Icons.Filled.Tune),
     MorphNavDestination("eq","EQ",Icons.Filled.Equalizer),
     MorphNavDestination("library","Library",Icons.Filled.FolderOpen),
     MorphNavDestination("settings","Settings",Icons.Filled.Settings)
    ),selectedIndex=tabIndex,onSelectIndex={tabIndex=it},fabLabel="Measurement",onFabClick={requestImport(false)}
   )},
   containerColor=MaterialTheme.colorScheme.background
  ){padding->Box(Modifier.fillMaxSize().padding(padding)){
   when(AppTab.entries[tabIndex]){
    AppTab.GRAPH->GraphScreen(curves.toList(),status,smoothing,{smoothing=it},normalized,{normalized=it},requestImport,::updateCurve,::deleteCurve)
    AppTab.TARGET->TargetScreen{addCurve(it);status="Generated and saved target: "+it.name;tabIndex=0}
    AppTab.EQ->EqScreen(curves.toList())
    AppTab.LIBRARY->LibraryScreen(curves.toList(),requestImport,::updateCurve,::deleteCurve)
    AppTab.SETTINGS->SettingsScreen(darkTheme,{darkTheme=it},dynamicColor,{dynamicColor=it},smoothing,{smoothing=it},normalized,{normalized=it})
   }
  }}
 }
}
