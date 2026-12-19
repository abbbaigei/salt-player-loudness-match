package com.bluefish.spw.loudness

import com.sun.jna.Memory
import com.sun.jna.WString
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

internal data class AnalysisResult(
    val lufs: Float = 0f,
    val peak: Float = 1f,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val durationMs: Long = 0L,
    val source: String = "bass",
    val analyzedAt: Long = 0L,
)

/** Measures EBU R128 (BS.1770-4) integrated loudness and the sample peak of an audio file. */
internal object LoudnessAnalyzer {
    fun analyze(path: Path, allowTags: Boolean = true): AnalysisResult? {
        if (!Files.isRegularFile(path)) return null
        val decoded = runCatching { analyzeWithBass(path) }.getOrNull()
        if (decoded != null) return decoded
        if (!allowTags) return null
        val tags = LoudnessTags.read(path) ?: return null
        return LoudnessTags.toAnalysis(tags)
    }

    private fun analyzeWithBass(path: Path): AnalysisResult? {
        val bass = BassRuntime.native() ?: return null
        BassRuntime.ensureInit(bass)
        val flags = BassFlags.STREAM_DECODE or BassFlags.SAMPLE_FLOAT or BassFlags.UNICODE
        val handle = bass.BASS_StreamCreateFile(false, WString(path.toAbsolutePath().toString()), 0L, 0L, flags)
        if (handle == 0) {
            LoudnessDebug.log("BASS_StreamCreateFile failed: error=${bass.BASS_ErrorGetCode()} ($path)")
            return null
        }
        try {
            val info = BassChannelInfo()
            if (!bass.BASS_ChannelGetInfo(handle, info)) return null
            val sampleRate = info.freq
            val channels = info.chans
            if (sampleRate <= 0 || channels <= 0) return null
            val meter = R128Meter(sampleRate, channels)
            val framesPerRead = 8192
            val bytes = framesPerRead * channels * 4
            val memory = Memory(bytes.toLong())
            while (true) {
                val got = bass.BASS_ChannelGetData(handle, memory, BassFlags.DATA_FLOAT or bytes)
                if (got <= 0) break
                val samples = memory.getFloatArray(0, got / 4)
                meter.feed(samples, samples.size)
            }
            return meter.finish()
        } finally {
            bass.BASS_StreamFree(handle)
        }
    }
}

private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

private object KWeighting {
    fun shelf(fs: Int): Biquad {
        val f0 = 1681.974450955533
        val q = 0.7071752369554196
        val gainDb = 3.999843853973347
        val k = kotlin.math.tan(Math.PI * f0 / fs)
        val vh = 10.0.pow(gainDb / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1.0 + k / q + k * k
        return Biquad(
            b0 = (vh + vb * k / q + k * k) / a0,
            b1 = 2.0 * (k * k - vh) / a0,
            b2 = (vh - vb * k / q + k * k) / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0,
        )
    }

    fun highPass(fs: Int): Biquad {
        val f0 = 38.13547087602444
        val q = 0.5003270373238773
        val k = kotlin.math.tan(Math.PI * f0 / fs)
        val a0 = 1.0 + k / q + k * k
        return Biquad(
            b0 = 1.0 / a0,
            b1 = -2.0 / a0,
            b2 = 1.0 / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0,
        )
    }
}

/** K-weighted 400 ms blocks (100 ms step), absolute gate -70 LUFS, relative gate -10 LU. */
private class R128Meter(private val fs: Int, channels: Int) {
    private val shelfFilter = KWeighting.shelf(fs)
    private val highPassFilter = KWeighting.highPass(fs)
    private val channelCount = channels
    private val state = DoubleArray(channels * 4)
    private val weights = DoubleArray(channels) { channelWeight(it, channels) }

    private val subBlockFrames = (fs * 0.1).roundToLong().coerceAtLeast(1L)
    private var subFrames = 0L
    private var subEnergy = 0.0
    private val recentSubBlocks = DoubleArray(4)
    private var subBlockCount = 0
    private val blockEnergies = ArrayList<Double>(2048)
    private var totalWeighted = 0.0
    private var totalFrames = 0L
    private var peak = 0f

    fun feed(samples: FloatArray, length: Int) {
        val channels = channelCount
        val shelf = shelfFilter
        val highPass = highPassFilter
        val filterState = state
        val channelWeights = weights
        var index = 0
        while (index + channels <= length) {
            var frameEnergy = 0.0
            for (channel in 0 until channels) {
                val raw = samples[index + channel]
                val magnitude = if (raw < 0f) -raw else raw
                if (magnitude > peak) peak = magnitude
                val x = raw.toDouble()
                val base = channel * 4

                val y1 = shelf.b0 * x + filterState[base]
                filterState[base] = shelf.b1 * x - shelf.a1 * y1 + filterState[base + 1]
                filterState[base + 1] = shelf.b2 * x - shelf.a2 * y1

                val y2 = highPass.b0 * y1 + filterState[base + 2]
                filterState[base + 2] = highPass.b1 * y1 - highPass.a1 * y2 + filterState[base + 3]
                filterState[base + 3] = highPass.b2 * y1 - highPass.a2 * y2

                frameEnergy += channelWeights[channel] * y2 * y2
            }
            index += channels
            totalWeighted += frameEnergy
            subEnergy += frameEnergy
            subFrames++
            totalFrames++
            if (subFrames >= subBlockFrames) {
                recentSubBlocks[subBlockCount % 4] = subEnergy / subFrames
                subBlockCount++
                if (subBlockCount >= 4) {
                    blockEnergies.add(
                        (recentSubBlocks[0] + recentSubBlocks[1] + recentSubBlocks[2] + recentSubBlocks[3]) / 4.0
                    )
                }
                subEnergy = 0.0
                subFrames = 0
            }
        }
    }

    fun finish(): AnalysisResult? {
        if (totalFrames <= 0L || peak < 1e-7f) return null
        val overallEnergy = totalWeighted / totalFrames
        val lufs = if (blockEnergies.isEmpty()) {
            energyToLufs(overallEnergy)
        } else {
            val gateEnergy = energyFromLufs(-70.0)
            val aboveAbsolute = blockEnergies.filter { it > gateEnergy }
            if (aboveAbsolute.isEmpty()) return null
            val meanAbsolute = aboveAbsolute.sum() / aboveAbsolute.size
            val relativeGate = meanAbsolute / 10.0
            val finalBlocks = aboveAbsolute.filter { it > relativeGate }
            if (finalBlocks.isEmpty()) return null
            energyToLufs(finalBlocks.sum() / finalBlocks.size)
        }
        if (!lufs.isFinite()) return null
        return AnalysisResult(
            lufs = lufs.toFloat(),
            peak = peak,
            sampleRate = fs,
            channels = channelCount,
            durationMs = (totalFrames * 1000.0 / fs).roundToLong(),
            source = "bass",
            analyzedAt = System.currentTimeMillis(),
        )
    }

    private fun channelWeight(channel: Int, channels: Int): Double {
        if (channels < 6) return 1.0
        return when (channel) {
            3 -> 0.0 // LFE
            in 4..5 -> 1.41 // surround
            else -> 1.0
        }
    }

    private fun energyToLufs(energy: Double): Double =
        if (energy <= 0.0) Double.NEGATIVE_INFINITY else -0.691 + 10.0 * log10(energy)

    private fun energyFromLufs(lufs: Double): Double = 10.0.pow((lufs + 0.691) / 10.0)
}
