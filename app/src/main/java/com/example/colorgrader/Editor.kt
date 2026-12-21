@file:OptIn(UnstableApi::class)
package com.example.colorgrader

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

fun fmt(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 100
    return "%d:%02d.%d".format(t / 600, (t / 10) % 60, t % 10)
}

class Editor(val ctx: Context) {
    var video by mutableStateOf<Uri?>(null)
    var durMs by mutableLongStateOf(0L)
    var segs by mutableStateOf<List<Seg>>(emptyList())
    var sel by mutableIntStateOf(0)
    var posMs by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    var bypass by mutableStateOf(false)
    var music by mutableStateOf<Music?>(null)
    var keepOriginal by mutableStateOf(true)
    var exporting by mutableStateOf(false)
    var progress by mutableFloatStateOf(-1f)
    var status by mutableStateOf("")

    val fx = GradeEffect(Grade())
    val player: ExoPlayer = ExoPlayer.Builder(ctx).build().apply { setVideoEffects(listOf(fx)) }
    private val musicPlayer: ExoPlayer = ExoPlayer.Builder(ctx).build()
    private var applied = -1
    private var transformer: Transformer? = null

    val totalSrc get() = segs.sumOf { it.len }
    val outMs get() = segs.sumOf { it.outMs }

    fun load(uri: Uri) {
        video = uri
        durMs = probeMs(ctx, uri)
        segs = listOf(Seg(0, durMs))
        sel = 0; music = null
        rebuild(0, 0)
    }

    private fun rebuild(idx: Int, offMs: Long) {
        val v = video ?: return
        player.setMediaItems(
            segs.map { MediaItem.Builder().setUri(v).setClippingConfiguration(clip(it.startMs, it.endMs)).build() },
            idx, offMs,
        )
        player.prepare()
        applied = -1
    }

    private fun apply(i: Int) {
        fx.grade = segs[i].grade
        fx.bypass = bypass
        player.setPlaybackSpeed(segs[i].speed)
        applied = i
    }

    private fun refresh() {
        if (!player.isPlaying) player.seekTo(player.currentMediaItemIndex, player.currentPosition)
    }

    fun tick() {
        if (segs.isEmpty()) return
        val i = player.currentMediaItemIndex.coerceIn(0, segs.lastIndex)
        if (i != applied) apply(i)
        playing = player.isPlaying
        if (playing) sel = i
        posMs = segs.take(i).sumOf { it.len } + player.currentPosition.coerceAtLeast(0)
        if (exporting) transformer?.let {
            val h = ProgressHolder()
            if (it.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) progress = h.progress / 100f
        }
    }

    fun toggleOriginal() { bypass = !bypass; fx.bypass = bypass; refresh() }

    fun update(i: Int, f: (Seg) -> Seg) {
        if (i !in segs.indices) return
        segs = segs.toMutableList().also { it[i] = f(it[i]) }
        if (i == player.currentMediaItemIndex) apply(i)
        refresh()
    }

    fun applyGradeToAll(g: Grade) {
        segs = segs.map { it.copy(grade = g) }
        if (segs.isNotEmpty()) apply(player.currentMediaItemIndex.coerceIn(0, segs.lastIndex))
        refresh()
    }

    fun selectSeg(i: Int) { sel = i; player.seekTo(i, 0) }

    fun seekKept(valueMs: Long) {
        var rem = valueMs
        for ((i, s) in segs.withIndex()) {
            if (rem < s.len || i == segs.lastIndex) { sel = i; player.seekTo(i, rem.coerceIn(0, s.len)); return }
            rem -= s.len
        }
    }

    fun split() {
        val i = player.currentMediaItemIndex.coerceIn(0, segs.lastIndex)
        val off = player.currentPosition
        val s = segs[i]
        if (off < 300 || s.len - off < 300) { status = "Move the playhead inside a segment first."; return }
        segs = segs.toMutableList().also {
            it[i] = s.copy(endMs = s.startMs + off)
            it.add(i + 1, s.copy(startMs = s.startMs + off))
        }
        sel = i + 1
        rebuild(i + 1, 0)
    }

    fun delete(i: Int) {
        if (segs.size < 2 || i !in segs.indices) return
        segs = segs.toMutableList().also { it.removeAt(i) }
        sel = i.coerceAtMost(segs.lastIndex)
        rebuild(sel, 0)
    }

    fun trim(i: Int, start: Long, end: Long) {
        if (end - start < 300) return
        segs = segs.toMutableList().also { it[i] = it[i].copy(startMs = start, endMs = end) }
        rebuild(i, 0)
    }

    fun pickMusic(uri: Uri) {
        val d = probeMs(ctx, uri)
        music = Music(uri, nameOf(ctx, uri), d)
    }

    fun previewMusic() {
        val m = music ?: return
        musicPlayer.setMediaItem(MediaItem.Builder().setUri(m.uri).setClippingConfiguration(clip(m.fromMs, m.toMs)).build())
        musicPlayer.volume = m.volume.coerceAtMost(1f)
        musicPlayer.prepare(); musicPlayer.play()
    }

    fun stopMusic() { musicPlayer.stop() }

    fun export(hevc: Boolean, mbps: Int) {
        val v = video ?: return
        player.pause(); musicPlayer.stop()
        val out = File(ctx.cacheDir, "graded_${System.currentTimeMillis()}.mp4")
        val comp = try { buildComposition(v, segs, music, keepOriginal) } catch (e: Exception) {
            status = "Could not build project: ${e.message}"; return
        }
        val t = makeTransformer(ctx, hevc, mbps, object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) { finish(out) }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                exporting = false; progress = -1f
                status = "Export failed: ${exportException.errorCodeName} - ${exportException.message}"
            }
        })
        transformer = t
        exporting = true; progress = 0f; status = "Exporting... keep the app open."
        t.start(comp, out.absolutePath)
    }

    fun cancelExport() { transformer?.cancel(); exporting = false; progress = -1f; status = "Cancelled." }

    private fun finish(f: File) {
        status = "Saving to gallery..."
        Thread {
            val ok = try {
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, f.name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ColorGrader")
                }
                val u = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
                u != null && ctx.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } } != null
            } catch (e: Exception) { false }
            f.delete()
            status = if (ok) "Done. Saved in Movies/ColorGrader (see your Gallery)." else "Export finished but saving failed."
            exporting = false; progress = -1f
        }.start()
    }

    fun release() { player.release(); musicPlayer.release() }
}

fun probeMs(ctx: Context, uri: Uri): Long {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
    } catch (e: Exception) { 0L } finally { r.release() }
}

fun nameOf(ctx: Context, uri: Uri): String {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && i >= 0) return c.getString(i)
    }
    return "audio"
}
