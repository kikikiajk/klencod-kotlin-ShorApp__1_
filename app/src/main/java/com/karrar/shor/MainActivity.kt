package com.karrar.shor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    var hasMic by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasMic = it }
    var headphones by remember { mutableStateOf(AudioUtil.hasHeadphones(ctx)) }
    var tab by remember { mutableIntStateOf(if (headphones) 1 else 0) }

    DisposableEffect(Unit) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>?) { headphones = AudioUtil.hasHeadphones(ctx) }
            override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>?) { headphones = AudioUtil.hasHeadphones(ctx) }
        }
        am.registerAudioDeviceCallback(cb, null)
        onDispose { am.unregisterAudioDeviceCallback(cb) }
    }
    // تبديل تلقائي: سماعة = مباشر ، بدون سماعة = تسجيل
    LaunchedEffect(headphones) { tab = if (headphones) 1 else 0 }

    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text("مسبّح الشور الحسيني") }) }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!hasMic) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("التطبيق يحتاج إذن المايك", textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("اسمح بالمايك") }
                }
            } else {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("تسجيل") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("مباشر (سماعة)") })
                }
                if (tab == 0) RecordTab() else LiveTab(headphones)
            }
        }
    }
}

@Composable
fun LabeledSlider(label: String, value: Float, min: Float, max: Float, unit: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text("$label: ${"%.1f".format(value)}$unit", style = MaterialTheme.typography.bodyMedium)
        Slider(value = value, onValueChange = onChange, valueRange = min..max)
    }
}

@Composable
fun RecordTab() {
    val ctx = LocalContext.current
    val fx = remember { Fx() }
    val recorder = remember { Recorder(ctx) }
    val player = remember { ShorPlayer() }
    var recording by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<String?>(null) }
    val files = remember { mutableStateListOf<File>().apply { addAll(AudioUtil.recordings(ctx)) } }

    fun refresh() { files.clear(); files.addAll(AudioUtil.recordings(ctx)) }

    DisposableEffect(Unit) { onDispose { player.stop(); if (recording) recorder.stop() } }
    // تطبيق التعديلات فوراً أثناء التشغيل
    LaunchedEffect(fx.speed, fx.pitch, fx.gain, fx.bass, fx.treble) { player.apply(fx) }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Button(
                onClick = {
                    if (recording) { recorder.stop(); recording = false; refresh() }
                    else { player.stop(); playing = null; recorder.start(); recording = true }
                },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = if (recording) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()
            ) {
                Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic, null)
                Spacer(Modifier.width(8.dp))
                Text(if (recording) "إيقاف التسجيل" else "ابدأ التسجيل")
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("التعديلات", style = MaterialTheme.typography.titleMedium)
                    LabeledSlider("السرعة", fx.speed, 0.5f, 2f, "x") { fx.speed = it }
                    LabeledSlider("تردد/طبقة الصوت", fx.pitch, 0.5f, 1.5f, "x") { fx.pitch = it }
                    LabeledSlider("التضخيم", fx.gain, 0f, 15f, " dB") { fx.gain = it }
                    LabeledSlider("باس", fx.bass, -10f, 10f, " dB") { fx.bass = it }
                    LabeledSlider("حدّة", fx.treble, -10f, 10f, " dB") { fx.treble = it }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("التكرار: " + if (fx.loops == 0) "∞" else "${fx.loops}")
                        OutlinedButton(onClick = { if (fx.loops > 0) fx.loops-- }) { Text("-") }
                        OutlinedButton(onClick = { fx.loops++ }) { Text("+") }
                        OutlinedButton(onClick = { fx.loops = 0 }) { Text("∞") }
                    }
                }
            }
        }
        item { Text("التسجيلات", style = MaterialTheme.typography.titleMedium) }
        if (files.isEmpty()) item { Text("ماكو تسجيلات بعد") }
        items(files, key = { it.absolutePath }) { f ->
            val isPlaying = playing == f.absolutePath
            val name = SimpleDateFormat("yyyy/MM/dd  HH:mm:ss", Locale.US).format(Date(f.lastModified()))
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    IconButton(onClick = {
                        if (isPlaying) { player.stop(); playing = null }
                        else {
                            playing = f.absolutePath
                            player.play(f.absolutePath, fx) { playing = null }
                        }
                    }) { Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, null) }
                    IconButton(onClick = {
                        if (isPlaying) { player.stop(); playing = null }
                        f.delete(); refresh()
                    }) { Icon(Icons.Default.Delete, null) }
                }
            }
        }
    }
}

@Composable
fun LiveTab(headphones: Boolean) {
    val engine = remember { LiveEngine() }
    var on by remember { mutableStateOf(false) }
    var gain by remember { mutableFloatStateOf(6f) }
    var bass by remember { mutableFloatStateOf(0f) }
    var treble by remember { mutableFloatStateOf(0f) }
    var reverb by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { engine.stop() } }
    // إذا انسحبت السماعة يوقف تلقائياً حتى ما يصير صفير
    LaunchedEffect(headphones) { if (!headphones && on) { engine.stop(); on = false } }
    LaunchedEffect(gain, bass, treble, reverb) {
        engine.gainDb = gain; engine.bass = bass; engine.treble = treble; engine.reverb = reverb
        engine.updateEffects()
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!headphones) {
            Card(Modifier.fillMaxWidth()) {
                Text("وصّل سماعة حتى يشتغل الوضع المباشر (بدونها يصير صفير).", Modifier.padding(12.dp))
            }
        }
        Button(
            enabled = headphones,
            onClick = { if (on) { engine.stop(); on = false } else { engine.start(); on = true } },
            modifier = Modifier.fillMaxWidth().height(64.dp)
        ) {
            Icon(if (on) Icons.Default.Stop else Icons.Default.Mic, null)
            Spacer(Modifier.width(8.dp))
            Text(if (on) "إيقاف المباشر" else "ابدأ المباشر")
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                LabeledSlider("التضخيم", gain, 0f, 20f, " dB") { gain = it }
                LabeledSlider("باس", bass, -10f, 10f, " dB") { bass = it }
                LabeledSlider("حدّة", treble, -10f, 10f, " dB") { treble = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("صدى (قاعة كبيرة)", Modifier.weight(1f))
                    Switch(checked = reverb, onCheckedChange = { reverb = it })
                }
            }
        }
    }
}