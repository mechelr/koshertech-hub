package com.koshertech.hub

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.FileDescriptor
import java.nio.ByteOrder

/** Audio held in memory as interleaved 16-bit samples. */
class Pcm(var data: ShortArray, val rate: Int, val channels: Int) {
    val frames: Int get() = data.size / channels
    fun copy() = Pcm(data.copyOf(), rate, channels)
}

/** Growable ShortArray. */
private class ShortBuf(cap: Int = 1 shl 20) {
    var a = ShortArray(cap); var n = 0
    fun add(v: Short) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = v }
    fun toArray() = a.copyOf(n)
}

object AudioEngine {

    const val MAX_SECONDS = 20 * 60

    /** Decode any audio file Android can play (mp3, m4a, wav, ogg, aac, flac…) to PCM. */
    fun decode(ctx: Context, uri: Uri, progress: (Int) -> Unit = {}): Pcm {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
            if (m.startsWith("audio/")) { track = i; break }
        }
        if (track < 0) { ex.release(); throw IllegalArgumentException("This file has no audio") }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        if (durUs > MAX_SECONDS * 1_000_000L) { ex.release(); throw IllegalArgumentException("File is too long (max 20 minutes)") }

        val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(fmt, null, null, 0)
        dec.start()
        val out = ShortBuf()
        val info = MediaCodec.BufferInfo()
        var inDone = false; var outDone = false
        var floatPcm = false
        var lastPct = -1
        while (!outDone) {
            if (!inDone) {
                val ii = dec.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val buf = dec.getInputBuffer(ii)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) {
                        dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                    } else {
                        dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                        if (durUs > 0) {
                            val p = (ex.sampleTime * 100 / durUs).toInt().coerceIn(0, 99)
                            if (p != lastPct) { lastPct = p; progress(p) }
                        }
                        ex.advance()
                    }
                }
            }
            val oi = dec.dequeueOutputBuffer(info, 10_000)
            when {
                oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val of = dec.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                oi >= 0 -> {
                    val b = dec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    b.position(info.offset); b.limit(info.offset + info.size)
                    if (floatPcm) {
                        val fb = b.asFloatBuffer()
                        while (fb.hasRemaining()) out.add((fb.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                    } else {
                        val sb = b.asShortBuffer()
                        while (sb.hasRemaining()) out.add(sb.get())
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
        }
        dec.stop(); dec.release(); ex.release()
        progress(100)
        if (ch > 2) return Pcm(downmix(out.toArray(), ch), rate, 2)
        return Pcm(out.toArray(), rate, ch)
    }

    private fun downmix(d: ShortArray, ch: Int): ShortArray {
        val frames = d.size / ch
        val o = ShortArray(frames * 2)
        for (f in 0 until frames) { o[f * 2] = d[f * ch]; o[f * 2 + 1] = d[f * ch + 1] }
        return o
    }

    /** Convert a clip to a target rate / channel count so it can be inserted. */
    fun conform(src: Pcm, rate: Int, channels: Int): ShortArray {
        val srcFrames = src.frames
        val outFrames = (srcFrames.toLong() * rate / src.rate).toInt()
        val o = ShortArray(outFrames * channels)
        for (f in 0 until outFrames) {
            val pos = f.toDouble() * src.rate / rate
            val i0 = pos.toInt().coerceAtMost(srcFrames - 1)
            val i1 = (i0 + 1).coerceAtMost(srcFrames - 1)
            val t = pos - i0
            for (c in 0 until channels) {
                val sc0 = c.coerceAtMost(src.channels - 1)
                val v0: Double; val v1: Double
                if (channels == 1 && src.channels == 2) {
                    v0 = (src.data[i0 * 2] + src.data[i0 * 2 + 1]) / 2.0
                    v1 = (src.data[i1 * 2] + src.data[i1 * 2 + 1]) / 2.0
                } else {
                    v0 = src.data[i0 * src.channels + sc0].toDouble()
                    v1 = src.data[i1 * src.channels + sc0].toDouble()
                }
                o[f * channels + c] = (v0 + (v1 - v0) * t).toInt().toShort()
            }
        }
        return o
    }

    /** Save as M4A (AAC). */
    fun encodeM4a(pcm: Pcm, fd: FileDescriptor, progress: (Int) -> Unit = {}) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, pcm.rate, pcm.channels)
        fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, if (pcm.channels == 2) 192_000 else 128_000)
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val mux = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        val info = MediaCodec.BufferInfo()
        var pos = 0                       // in shorts
        val total = pcm.data.size
        var inDone = false; var outDone = false
        var lastPct = -1
        while (!outDone) {
            if (!inDone) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val buf = enc.getInputBuffer(ii)!!.order(ByteOrder.nativeOrder())
                    buf.clear()
                    val n = minOf(buf.capacity() / 2, total - pos)
                    val ptsUs = (pos / pcm.channels).toLong() * 1_000_000L / pcm.rate
                    if (n <= 0) {
                        enc.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                    } else {
                        buf.asShortBuffer().put(pcm.data, pos, n)
                        enc.queueInputBuffer(ii, 0, n * 2, ptsUs, 0)
                        pos += n
                        val p = (pos.toLong() * 100 / total).toInt()
                        if (p != lastPct) { lastPct = p; progress(p) }
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            when {
                oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { trackIdx = mux.addTrack(enc.outputFormat); mux.start() }
                oi >= 0 -> {
                    val b = enc.getOutputBuffer(oi)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && trackIdx >= 0) {
                        b.position(info.offset); b.limit(info.offset + info.size)
                        mux.writeSampleData(trackIdx, b, info)
                    }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
        }
        enc.stop(); enc.release()
        mux.stop(); mux.release()
    }
}
