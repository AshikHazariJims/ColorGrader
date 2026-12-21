@file:OptIn(UnstableApi::class, ExperimentalMaterial3Api::class)
package com.example.colorgrader

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var ed: Editor
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ed = Editor(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App(ed) } } }
    }
    override fun onStop() { ed.player.pause(); super.onStop() }
    override fun onDestroy() { ed.release(); super.onDestroy() }
}

@Composable
fun App(ed: Editor) {
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { ed.tick(); delay(80) } }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) ed.load(u) }

    if (ed.video == null) {
        Column(Modifier.fillMaxSize().systemBarsPadding(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Color Grader", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { pickVideo.launch(arrayOf("video/*")) }) { Text("Open video") }
        }
        return
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(8.dp)) {
        AndroidView(
            factory = { c -> PlayerView(c).apply { player = ed.player; useController = false } },
            modifier = Modifier.fillMaxWidth().height(220.dp),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val p = ed.player
                if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0, 0); p.play() }
            }) { Text(if (ed.playing) "Pause" else "Play") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { ed.toggleOriginal() }) { Text(if (ed.bypass) "Original" else "Graded") }
            Spacer(Modifier.weight(1f))
            Text("${fmt(ed.posMs)} / ${fmt(ed.totalSrc)}", fontSize = 12.sp)
        }
        Slider(
            value = ed.posMs.toFloat().coerceIn(0f, ed.totalSrc.toFloat().coerceAtLeast(1f)),
            onValueChange = { ed.seekKept(it.toLong()) },
            valueRange = 0f..ed.totalSrc.toFloat().coerceAtLeast(1f),
        )
        Row(Modifier.fillMaxWidth().height(46.dp)) {
            ed.segs.forEachIndexed { i, s ->
                Box(
                    Modifier.weight(maxOf(1f, s.outMs.toFloat())).fillMaxHeight().padding(1.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(if (i == ed.sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { ed.selectSeg(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}" + if (s.speed != 1f) " ${s.speed}x" else "",
                        fontSize = 11.sp,
                        color = if (i == ed.sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        TabRow(selectedTabIndex = tab) {
            listOf("Color", "Cut/Speed", "Music", "Export").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp) })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            when (tab) {
                0 -> ColorTab(ed)
                1 -> CutTab(ed)
                2 -> MusicTab(ed)
                else -> ExportTab(ed)
            }
        }
    }
}

@Composable
fun LSlider(label: String, v: Float, r: ClosedFloatingPointRange<Float>, show: String = v.toInt().toString(), onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(label, fontSize = 13.sp); Text(show, fontSize = 13.sp) }
        Slider(value = v, onValueChange = onChange, valueRange = r)
    }
}

private val SW = listOf(0xFF1E5A8A, 0xFF1B6B7A, 0xFF5B3A8C, 0xFF2E7D32, 0xFFC62828, 0xFFF2A65A, 0xFFFFD54F, 0xFFF48FB1, 0xFFFFF3E0, 0xFF80DEEA).map { it.toInt() }

@Composable
fun Swatches(sel: Int, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SW.forEach { c ->
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                    .border(if (c == sel) 3.dp else 0.dp, Color.White, CircleShape).clickable { onPick(c) },
            )
        }
    }
}

@Composable
fun ColorTab(ed: Editor) {
    val i = ed.sel.coerceIn(0, ed.segs.lastIndex)
    val g = ed.segs[i].grade
    Text("Grading segment ${i + 1}", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PRESETS.forEach { (n, p) -> OutlinedButton(onClick = { ed.update(i) { it.copy(grade = p) } }) { Text(n, fontSize = 12.sp) } }
    }
    FIELDS.forEach { f -> LSlider(f.label, f.get(g), f.min..f.max) { v -> ed.update(i) { it.copy(grade = f.set(it.grade, v)) } } }
    Text("Shadows tint", fontSize = 13.sp)
    Swatches(g.shadowColor) { c -> ed.update(i) { it.copy(grade = it.grade.copy(shadowColor = c)) } }
    LSlider("Shadows amount", g.shadowAmt, 0f..100f) { v -> ed.update(i) { it.copy(grade = it.grade.copy(shadowAmt = v)) } }
    Text("Highlights tint", fontSize = 13.sp)
    Swatches(g.highColor) { c -> ed.update(i) { it.copy(grade = it.grade.copy(highColor = c)) } }
    LSlider("Highlights amount", g.highAmt, 0f..100f) { v -> ed.update(i) { it.copy(grade = it.grade.copy(highAmt = v)) } }
    Button(onClick = { ed.applyGradeToAll(g) }, Modifier.fillMaxWidth()) { Text("Apply this grade to ALL segments") }
}

@Composable
fun CutTab(ed: Editor) {
    val i = ed.sel.coerceIn(0, ed.segs.lastIndex)
    val s = ed.segs[i]
    Text("Segment ${i + 1}: ${fmt(s.startMs)} to ${fmt(s.endMs)}", style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { ed.split() }) { Text("Split at playhead") }
        OutlinedButton(onClick = { ed.delete(i) }, enabled = ed.segs.size > 1) { Text("Delete segment") }
    }
    Text("Trim this segment", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    val lo = if (i > 0) ed.segs[i - 1].endMs else 0L
    val hi = if (i < ed.segs.lastIndex) ed.segs[i + 1].startMs else ed.durMs
    var range by remember(i, s.startMs, s.endMs) { mutableStateOf(s.startMs.toFloat()..s.endMs.toFloat()) }
    RangeSlider(
        value = range, onValueChange = { range = it },
        valueRange = lo.toFloat()..hi.toFloat().coerceAtLeast(lo + 1f),
        onValueChangeFinished = { ed.trim(i, range.start.toLong(), range.endInclusive.toLong()) },
    )
    Text("${fmt(range.start.toLong())} to ${fmt(range.endInclusive.toLong())}", fontSize = 12.sp)
    Text("Speed for this segment", fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f).forEach { sp ->
            FilterChip(selected = s.speed == sp, onClick = { ed.update(i) { it.copy(speed = sp) } }, label = { Text("${sp}x") })
        }
    }
    Text("Final length: ${fmt(ed.outMs)} (source ${fmt(ed.durMs)})", modifier = Modifier.padding(top = 8.dp))
    if (ed.status.isNotEmpty()) Text(ed.status, fontSize = 12.sp)
    Text("Tip: Split at both ends of a boring part, then Delete it. Split a fight scene and set 2x to speed up only that part.", fontSize = 12.sp)
}

@Composable
fun MusicTab(ed: Editor) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) ed.pickMusic(u) }
    val m = ed.music
    Button(onClick = { pick.launch(arrayOf("audio/*")) }) { Text(if (m == null) "Add song / audio" else "Change song") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Switch(checked = ed.keepOriginal, onCheckedChange = { ed.keepOriginal = it })
        Spacer(Modifier.width(8.dp)); Text("Keep original video sound")
    }
    if (m == null) return
    Text(m.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    var r by remember(m.uri) { mutableStateOf(m.fromMs.toFloat()..m.toMs.toFloat()) }
    Text("Use this part of the song", fontSize = 13.sp)
    RangeSlider(
        value = r, onValueChange = { r = it }, valueRange = 0f..m.durMs.toFloat().coerceAtLeast(1f),
        onValueChangeFinished = { ed.music = m.copy(fromMs = r.start.toLong(), toMs = r.endInclusive.toLong()) },
    )
    Text("${fmt(r.start.toLong())} to ${fmt(r.endInclusive.toLong())}", fontSize = 12.sp)
    LSlider("Start song at (in final video)", m.atMs.toFloat(), 0f..ed.outMs.toFloat().coerceAtLeast(1f), fmt(m.atMs)) { ed.music = m.copy(atMs = it.toLong()) }
    LSlider("Song volume", m.volume, 0f..1.5f, "%.0f%%".format(m.volume * 100)) { ed.music = m.copy(volume = it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { ed.previewMusic() }) { Text("Preview cut") }
        OutlinedButton(onClick = { ed.stopMusic() }) { Text("Stop") }
        OutlinedButton(onClick = { ed.stopMusic(); ed.music = null }) { Text("Remove") }
    }
    Text("The song is cut to fit the final video length.", fontSize = 12.sp)
}

@Composable
fun ExportTab(ed: Editor) {
    var q by remember { mutableIntStateOf(0) }
    var hevc by remember { mutableStateOf(false) }
    val labels = listOf("Max quality (100 Mbps)", "High (50 Mbps)", "Balanced (25 Mbps)")
    val rates = listOf(100, 50, 25)
    labels.forEachIndexed { i, l ->
        Row(Modifier.fillMaxWidth().clickable { q = i }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = q == i, onClick = { q = i }); Text(l)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = hevc, onCheckedChange = { hevc = it })
        Spacer(Modifier.width(8.dp)); Text("H.265 (smaller file, needs newer players)")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        Button(onClick = { ed.export(hevc, rates[q]) }, enabled = !ed.exporting) { Text("Export video") }
        if (ed.exporting) OutlinedButton(onClick = { ed.cancelExport() }) { Text("Cancel") }
    }
    if (ed.progress >= 0f) LinearProgressIndicator(progress = { ed.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    Text(ed.status, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Note: phone hardware encoders cannot do mathematically lossless video. Max quality uses a very high bitrate, which is visually identical to the source. Keep the app open while exporting.",
        fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
    )
}
