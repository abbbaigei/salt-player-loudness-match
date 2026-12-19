package com.bluefish.spw.loudness

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.math.abs

/**
 * Fallback when a file cannot be decoded by BASS: read ReplayGain tags. Tag gains are
 * relative to a fixed target, so only two tag-based tracks can be compared with each other.
 */
internal data class TagLoudness(
    val trackGainDb: Float?,
    val trackPeak: Float?,
    val albumGainDb: Float?,
    val albumPeak: Float?,
    val r128TrackGainQ78: Float?,
)

internal object LoudnessTags {
    private const val SCAN_BYTES = 512 * 1024
    private val LEADING_FLOAT = Regex("^[+-]?\\d+(\\.\\d+)?")

    fun read(path: Path): TagLoudness? = runCatching {
        FileChannel.open(path, StandardOpenOption.READ).use { channel ->
            val size = channel.size()
            if (size <= 0L) return@use null
            val head = channel.readAt(0L, minOf(SCAN_BYTES.toLong(), size).toInt())
            val tail = if (size > SCAN_BYTES) channel.readAt(maxOf(0L, size - SCAN_BYTES), SCAN_BYTES) else ByteArray(0)
            val text = String(head, Charsets.ISO_8859_1) + "\u0000" + String(tail, Charsets.ISO_8859_1)
            val tags = TagLoudness(
                trackGainDb = floatAfter(text, "REPLAYGAIN_TRACK_GAIN"),
                trackPeak = floatAfter(text, "REPLAYGAIN_TRACK_PEAK"),
                albumGainDb = floatAfter(text, "REPLAYGAIN_ALBUM_GAIN"),
                albumPeak = floatAfter(text, "REPLAYGAIN_ALBUM_PEAK"),
                r128TrackGainQ78 = intAfter(text, "R128_TRACK_GAIN")?.let { it / 256f },
            )
            tags.takeIf {
                it.trackGainDb != null || it.albumGainDb != null || it.r128TrackGainQ78 != null
            }
        }
    }.getOrNull()

    /** ReplayGain target used for tag-only comparisons. Constant values cancel out. */
    const val TAG_REFERENCE_LUFS: Float = -18f

    fun toAnalysis(tags: TagLoudness): AnalysisResult? {
        val gain = tags.trackGainDb ?: tags.r128TrackGainQ78 ?: tags.albumGainDb ?: return null
        val peak = when {
            tags.trackGainDb != null || tags.r128TrackGainQ78 != null -> tags.trackPeak
            else -> tags.albumPeak
        }
        val peakValue = peak?.takeIf { it > 0f && abs(it) <= 8f } ?: 1f
        return AnalysisResult(
            lufs = TAG_REFERENCE_LUFS - gain,
            peak = peakValue,
            sampleRate = 0,
            channels = 0,
            durationMs = 0L,
            source = "tags",
            analyzedAt = System.currentTimeMillis(),
        )
    }

    private fun floatAfter(text: String, key: String): Float? {
        var from = 0
        while (true) {
            val index = text.indexOf(key, from, ignoreCase = true)
            if (index < 0) return null
            from = index + key.length
            val raw = rawValue(text, from) ?: continue
            val value = LEADING_FLOAT.find(raw.trim())?.value?.toFloatOrNull() ?: continue
            if (value.isFinite()) return value
        }
    }

    private fun intAfter(text: String, key: String): Int? {
        var from = 0
        while (true) {
            val index = text.indexOf(key, from, ignoreCase = true)
            if (index < 0) return null
            from = index + key.length
            val raw = rawValue(text, from) ?: continue
            val value = LEADING_FLOAT.find(raw.trim())?.value?.toIntOrNull() ?: continue
            return value
        }
    }

    private fun rawValue(text: String, from: Int): String? {
        var start = from
        while (start < text.length && (text[start] == '=' || text[start] == '\u0000' || text[start] == ' ')) start++
        if (start >= text.length) return null
        var end = start
        while (end < text.length) {
            val c = text[end]
            if (c == '\u0000' || c.code < 0x20) break
            end++
        }
        return if (end > start) text.substring(start, end) else null
    }

    private fun FileChannel.readAt(offset: Long, length: Int): ByteArray {
        val buffer = ByteBuffer.allocate(length)
        var position = offset
        while (buffer.hasRemaining()) {
            val read = read(buffer, position)
            if (read <= 0) break
            position += read
        }
        val out = ByteArray(buffer.position())
        buffer.flip()
        buffer.get(out)
        return out
    }
}
