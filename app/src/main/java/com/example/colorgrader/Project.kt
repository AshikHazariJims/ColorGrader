@file:OptIn(UnstableApi::class)
package com.example.colorgrader

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings

/** A kept piece of the source video (source time), with its own speed and colour grade. */
data class Seg(val startMs: Long, val endMs: Long, val speed: Float = 1f, val grade: Grade = Grade()) {
    val len get() = endMs - startMs
    val outMs get() = (len / speed).toLong()
}

data class Music(
    val uri: Uri, val name: String, val durMs: Long,
    val fromMs: Long = 0, val toMs: Long = durMs, val atMs: Long = 0, val volume: Float = 1f,
)

fun clip(a: Long, b: Long): MediaItem.ClippingConfiguration =
    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a).setEndPositionMs(b).build()

private class ConstSpeed(val v: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long): Float = v
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
}

fun buildComposition(video: Uri, segs: List<Seg>, music: Music?, keepOriginal: Boolean): Composition {
    val items = segs.map { s ->
        val mi = MediaItem.Builder().setUri(video).setClippingConfiguration(clip(s.startMs, s.endMs)).build()
        val b = EditedMediaItem.Builder(mi)
            .setRemoveAudio(!keepOriginal)
            .setEffects(Effects(emptyList(), listOf(GradeEffect(s.grade))))
        if (s.speed != 1f) b.setSpeed(ConstSpeed(s.speed))
        b.build()
    }
    val types = if (keepOriginal) setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO)
    val videoSeq = EditedMediaItemSequence.Builder(types).addItems(items).build()
    val seqs = mutableListOf(videoSeq)

    if (music != null) {
        val outMs = segs.sumOf { it.outMs }
        val avail = (outMs - music.atMs).coerceAtLeast(0)
        val len = minOf(music.toMs - music.fromMs, avail)
        if (len > 500) {
            val vol = ChannelMixingAudioProcessor().apply {
                putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(music.volume)))
                putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(music.volume, 0f, 0f, music.volume)))
            }
            val mi = MediaItem.Builder().setUri(music.uri)
                .setClippingConfiguration(clip(music.fromMs, music.fromMs + len)).build()
            val em = EditedMediaItem.Builder(mi).setRemoveVideo(true)
                .setEffects(Effects(listOf(vol), emptyList())).build()
            val sb = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            if (music.atMs > 0) sb.addGap(music.atMs * 1000).experimentalSetForceAudioTrack(true)
            seqs.add(sb.addItem(em).build())
        }
    }
    return Composition.Builder(seqs).build()
}

fun makeTransformer(ctx: Context, hevc: Boolean, mbps: Int, listener: Transformer.Listener): Transformer {
    val enc = DefaultEncoderFactory.Builder(ctx)
        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(mbps * 1_000_000).build())
        .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(256_000).build())
        .build()
    return Transformer.Builder(ctx)
        .setVideoMimeType(if (hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .setEncoderFactory(enc)
        .addListener(listener)
        .build()
}
