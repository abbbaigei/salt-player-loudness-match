@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

package com.bluefish.spw.loudness

import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.log10

internal data class MatchState(
    val enabled: Boolean = true,
    val hostReady: Boolean = false,
    val baseTitle: String = "",
    val baseArtist: String = "",
    val baseLufs: Float? = null,
    val currentTitle: String = "",
    val currentArtist: String = "",
    val currentLufs: Float? = null,
    val currentPeakDb: Float? = null,
    val gainDb: Float? = null,
    val limited: Boolean = false,
    val status: String = "等待播放",
    val analyzing: Boolean = false,
    val maxBoostDb: Float = 12f,
    val peakProtection: Boolean = true,
    val libraryRead: Boolean = false,
)

/**
 * Loudness matching controller.
 *
 * The first played song becomes the reference. Each later song is decoded in the background,
 * measured with EBU R128 and the difference to the reference is applied as replay gain.
 * All mutations happen on a single event thread; analysis runs on its own thread.
 */
internal class LoudnessController(
    private val host: HostBridge,
    private val store: MatchStore,
    private val configStore: ConfigStore,
    private val log: (String) -> Unit,
) : AutoCloseable {
    val state = MutableStateFlow(MatchState())

    @Volatile
    private var config: MatchConfig = runCatching { configStore.read() }.getOrDefault(MatchConfig())

    @Volatile
    private var current: TrackRef? = null

    @Volatile
    private var base: BaseInfo? = store.base

    /** Value that must be used whenever the host sets the per-song gain. null = no opinion. */
    @Volatile
    private var overrideGain: Float? = null

    @Volatile
    private var lastStatus: String = "等待播放"

    @Volatile
    private var limitedFlag: Boolean = false

    @Volatile
    private var lastLoggedPath: String? = null

    @Volatile
    private var lastLoggedGain: Float? = null

    /** After "clear base", the still-playing song is not used as the next base. */
    @Volatile
    private var ignoredBasePath: String? = null

    @Volatile
    private var closed: Boolean = false

    private val analyzing = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap<String, Failure>()
    private val events = Executors.newSingleThreadExecutor { r -> Thread(r, "LoudnessMatch-Events").apply { isDaemon = true } }
    private val analyzer = Executors.newSingleThreadExecutor { r -> Thread(r, "LoudnessMatch-Analyzer").apply { isDaemon = true } }
    private var ticker: ScheduledExecutorService? = null

    fun start() {
        if (config.resetBaseOnStart) {
            base = null
            store.base = null
            store.saveBase()
        }
        refreshState()
        if (ticker == null) {
            ticker = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "LoudnessMatch-Ticker").apply { isDaemon = true }
            }.also {
                it.scheduleAtFixedRate({ requestRefresh("timer") }, 800L, 1000L, TimeUnit.MILLISECONDS)
            }
        }
        requestRefresh("start")
    }

    fun requestRefresh(reason: String) {
        if (closed) return
        runCatching {
            events.execute {
                runCatching { refreshNow(reason) }.onFailure { log("refresh error: ${it.message}") }
            }
        }
    }

    private fun refreshNow(reason: String) {
        if (closed) return
        val track = host.currentTrack()
        if (track == null) {
            if (current != null) {
                log("current track: none")
                current = null
                overrideGain = null
            }
            lastStatus = if (config.enabled) "等待播放" else "已停用"
            limitedFlag = false
            refreshState()
            return
        }
        val previous = current
        val changed = previous == null || previous.path != track.path || previous.id != track.id
        current = track
        if (changed) {
            log("track: ${track.title} / ${track.artist} / ${track.path}")
            configuredBaseIfNeeded(track)
        }
        if (!config.enabled) {
            overrideGain = null
            lastStatus = "已停用"
            limitedFlag = false
            refreshState()
            return
        }
        ensureAnalysis(track)
        base?.let { info -> if (info.lufs == null) ensureAnalysis(info.track) }
        recomputeAndApply()
        refreshState()
    }

    private fun configuredBaseIfNeeded(track: TrackRef) {
        if (!config.enabled || base != null) return
        if (track.path == ignoredBasePath) return
        base = BaseInfo(track = track, lufs = null, peak = null, source = "")
        store.base = base
        store.saveBase()
        log("base selected: ${track.title} / ${track.path}")
    }

    private fun ensureAnalysis(track: TrackRef) {
        val pathText = track.path
        if (pathText.isBlank()) return
        val path = runCatching { Path.of(pathText) }.getOrNull() ?: return
        if (!Files.isRegularFile(path)) {
            markFailed(pathText)
            return
        }

        val cached = store.lookup(path)
        if (cached != null) {
            failed.remove(pathText)
            val info = base
            if (info != null && info.track.path == pathText && info.lufs == null) {
                base = info.copy(lufs = cached.lufs, peak = cached.peak, source = cached.source)
                store.base = base
                store.saveBase()
            }
            return
        }

        val failure = failed[pathText]
        if (failure != null) {
            val delay = if (failure.attempts >= MAX_QUICK_RETRIES) RETRY_LONG_DELAY_MS else RETRY_SHORT_DELAY_MS
            if (System.currentTimeMillis() - failure.at < delay) return
        }
        if (!analyzing.add(pathText)) return

        runCatching {
            analyzer.execute {
                try {
                    if (closed) return@execute
                    val result = LoudnessAnalyzer.analyze(path, allowTags = true)
                    if (result != null) {
                        store.put(path, result)
                        failed.remove(pathText)
                        if (!closed) {
                            events.execute { runCatching { onAnalysisDone(track, result) } }
                        }
                    } else {
                        markFailed(pathText)
                        log("analysis failed: $pathText")
                        if (!closed) {
                            events.execute {
                                runCatching {
                                    if (current?.path == pathText) {
                                        recomputeAndApply()
                                        refreshState()
                                    }
                                }
                            }
                        }
                    }
                } catch (failure: Throwable) {
                    markFailed(pathText)
                    log("analysis error: ${failure.message}")
                } finally {
                    analyzing.remove(pathText)
                }
            }
        }.onFailure {
            analyzing.remove(pathText)
            log("analyzer rejected: ${it.message}")
        }
    }

    private fun onAnalysisDone(track: TrackRef, result: AnalysisResult) {
        if (closed) return
        log(
            "analysis done: ${track.path} lufs=${fmt(result.lufs)} peak=${
                fmt(result.peak)
            } src=${result.source} ms=${result.durationMs}"
        )
        val info = base
        if (info != null && info.track.path == track.path) {
            base = info.copy(lufs = result.lufs, peak = result.peak, source = result.source)
            store.base = base
            store.saveBase()
        }
        recomputeAndApply()
        refreshState()
    }

    private fun recomputeAndApply() {
        val track = current
        if (track == null) {
            overrideGain = null
            lastStatus = if (config.enabled) "等待播放" else "已停用"
            limitedFlag = false
            refreshState()
            return
        }
        if (!config.enabled) {
            overrideGain = null
            lastStatus = "已停用"
            limitedFlag = false
            refreshState()
            return
        }
        val pathText = track.path
        val info = base
        if (info == null) {
            setDesired(0f)
            limitedFlag = false
            lastStatus = "等待第一首歌曲作为基准"
            refreshState()
            return
        }
        if (info.track.path == pathText) {
            setDesired(0f)
            limitedFlag = false
            lastStatus = if (info.lufs == null) "正在测量基准歌曲…" else "当前为基准歌曲"
            refreshState()
            return
        }
        if (info.lufs == null) {
            setDesired(0f)
            limitedFlag = false
            lastStatus = "正在测量基准歌曲…"
            refreshState()
            return
        }
        val result = if (pathText.isBlank()) null else runCatching { store.lookup(Path.of(pathText)) }.getOrNull()
        if (result == null) {
            setDesired(0f)
            limitedFlag = false
            lastStatus = if (failed.containsKey(pathText)) "无法分析当前歌曲，保持原音量" else "正在测量当前歌曲…"
            refreshState()
            return
        }
        if (info.source.isNotEmpty() && info.source != result.source) {
            setDesired(0f)
            limitedFlag = false
            lastStatus = "基准与当前歌曲的测量来源不同，无法比较"
            refreshState()
            return
        }

        var desired = info.lufs - result.lufs
        var limited = false
        if (desired > config.maxBoostDb) {
            desired = config.maxBoostDb
            limited = true
        }
        if (desired < -config.maxCutDb) {
            desired = -config.maxCutDb
            limited = true
        }
        if (config.peakProtection && result.peak.isFinite() && result.peak > 0f) {
            val allowed = (-20.0 * log10(result.peak.toDouble()) - 0.1).toFloat()
            if (desired > allowed) {
                desired = allowed
                limited = true
            }
        }
        if (!desired.isFinite()) desired = 0f
        desired = desired.coerceIn(-60f, 60f)

        setDesired(desired)
        limitedFlag = limited
        val gainText = String.format(Locale.ROOT, "%+.2f", desired)
        lastStatus = if (limited) "已对齐（受限制） $gainText dB" else "已对齐 $gainText dB"
        val changed = lastLoggedPath != pathText ||
            lastLoggedGain == null ||
            abs(lastLoggedGain!! - desired) > 0.005f
        if (changed) {
            lastLoggedPath = pathText
            lastLoggedGain = desired
            log(
                "gain for ${track.title}: $gainText dB " +
                    "(base=${fmt(info.lufs)} LUFS, current=${fmt(result.lufs)} LUFS, peak=${fmt(result.peak)})"
            )
        }
        refreshState()
    }

    private fun setDesired(gainDb: Float) {
        overrideGain = gainDb
        // Re-assert on every refresh: the host may have applied its own ReplayGain value
        // after our previous write, and the setter hook is not available on the player class.
        host.setGain(gainDb)
    }

    /** Consulted by the gain-setter hook on the host's thread. Must never block or throw. */
    fun gainForHostSetGain(): Float? {
        val value = overrideGain ?: return null
        if (!config.enabled || closed) return null
        val known = current ?: return null
        val hostTrack = runCatching { host.currentTrackFromMonitor() }.getOrNull() ?: return null
        return if (hostTrack.path == known.path && hostTrack.id == known.id) value else null
    }

    /** Host replaced its PiscesPlayer instance: re-apply our gain to the new player. */
    fun onHostPlayerChanged() {
        requestRefresh("player-set")
    }

    fun onConfigChanged() {
        val newConfig = runCatching { configStore.read() }.getOrNull() ?: return
        val old = config
        config = newConfig
        if (closed) return
        runCatching {
            events.execute {
                runCatching {
                    if (old.enabled != newConfig.enabled) {
                        if (!newConfig.enabled) {
                            overrideGain = null
                            host.setGain(0f)
                            host.reapplyHostReplayGain()
                            lastStatus = "已停用"
                            limitedFlag = false
                            log("disabled; gain reset to 0 dB")
                        } else {
                            log("enabled")
                        }
                    }
                    refreshState()
                    if (newConfig.enabled) {
                        refreshNow("config")
                    }
                }
            }
        }
    }

    fun setEnabledFromUi(value: Boolean) {
        configStore.setEnabled(value)
        onConfigChanged()
    }

    fun setPeakProtectionFromUi(value: Boolean) {
        configStore.setPeakProtection(value)
        onConfigChanged()
    }

    fun adjustMaxBoost(deltaDb: Float) {
        val value = (config.maxBoostDb + deltaDb).coerceIn(0f, 18f)
        config = config.copy(maxBoostDb = value)
        configStore.setMaxBoost(value)
        onConfigChanged()
    }

    fun setBaseToCurrent() {
        submit {
            val track = current ?: host.currentTrack() ?: return@submit
            val result = if (track.path.isBlank()) null else runCatching { store.lookup(Path.of(track.path)) }.getOrNull()
            base = BaseInfo(track = track, lufs = result?.lufs, peak = result?.peak, source = result?.source ?: "")
            ignoredBasePath = null
            store.base = base
            store.saveBase()
            ensureAnalysis(track)
            recomputeAndApply()
            refreshState()
            log("base set to: ${track.title}")
        }
    }

    fun clearBase() {
        submit {
            ignoredBasePath = current?.path
            base = null
            store.base = null
            store.saveBase()
            setDesired(0f)
            limitedFlag = false
            lastStatus = "基准已清除，下一首将成为新基准"
            refreshState()
            log("base cleared")
        }
    }

    fun reanalyzeCurrent() {
        submit {
            val track = current ?: host.currentTrack() ?: return@submit
            if (track.path.isBlank()) return@submit
            runCatching { store.remove(Path.of(track.path)) }
            failed.remove(track.path)
            val info = base
            if (info != null && info.track.path == track.path) {
                base = info.copy(lufs = null, peak = null, source = "")
                store.base = base
                store.saveBase()
            }
            ensureAnalysis(track)
            recomputeAndApply()
            refreshState()
            log("reanalyze requested: ${track.path}")
        }
    }

    fun statusSummary(): String {
        val snapshot = state.value
        val baseLine = when {
            snapshot.baseLufs != null -> "${snapshot.baseTitle.ifBlank { "未知歌曲" }} · ${fmt(snapshot.baseLufs)} LUFS"
            snapshot.baseTitle.isNotBlank() -> "${snapshot.baseTitle} · 基准待测量"
            else -> "未设置（下一首将成为基准）"
        }
        val currentLine = when {
            snapshot.currentTitle.isBlank() && snapshot.currentLufs == null -> "未播放"
            snapshot.currentLufs != null -> "${snapshot.currentTitle.ifBlank { "未知歌曲" }} · ${fmt(snapshot.currentLufs)} LUFS"
            else -> "${snapshot.currentTitle.ifBlank { "未知歌曲" }} · 待测量"
        }
        val gain = snapshot.gainDb?.let { String.format(Locale.ROOT, "%+.2f dB", it) } ?: "—"
        return "基准：$baseLine\n当前：$currentLine\n增益：$gain\n状态：${snapshot.status}"
    }

    private fun submit(block: () -> Unit) {
        if (closed) return
        runCatching {
            events.execute { runCatching(block).onFailure { log("event error: ${it.message}") } }
        }
    }

    private fun refreshState() {
        val track = current
        val info = base
        val result = if (track != null && track.path.isNotBlank()) {
            runCatching { store.lookup(Path.of(track.path)) }.getOrNull()
        } else {
            null
        }
        val baseIsCurrent = track != null && info != null && info.track.path == track.path
        val peak = result?.peak ?: if (baseIsCurrent) info?.peak else null
        val baseAnalyzing = info != null && info.lufs == null && info.track.path.isNotBlank() && analyzing.contains(info.track.path)
        val currentAnalyzing = track != null && analyzing.contains(track.path)
        state.value = MatchState(
            enabled = config.enabled,
            hostReady = host.hasPlayer(),
            baseTitle = info?.track?.title.orEmpty(),
            baseArtist = info?.track?.artist.orEmpty(),
            baseLufs = info?.lufs,
            currentTitle = track?.title.orEmpty(),
            currentArtist = track?.artist.orEmpty(),
            currentLufs = result?.lufs ?: if (baseIsCurrent) info?.lufs else null,
            currentPeakDb = peak?.takeIf { it > 0f }?.let { (20.0 * log10(it.toDouble())).toFloat() },
            gainDb = if (config.enabled) overrideGain else null,
            limited = limitedFlag,
            status = lastStatus,
            analyzing = baseAnalyzing || currentAnalyzing,
            maxBoostDb = config.maxBoostDb,
            peakProtection = config.peakProtection,
            libraryRead = host.libraryReadGranted,
        )
    }

    private fun fmt(value: Float?): String =
        if (value == null) "—" else String.format(Locale.ROOT, "%.1f", value)

    private fun markFailed(pathText: String) {
        val previous = failed[pathText]
        failed[pathText] = Failure(
            at = System.currentTimeMillis(),
            attempts = (previous?.attempts ?: 0) + 1,
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { ticker?.shutdownNow() }
        ticker = null
        runCatching { events.shutdownNow() }
        runCatching { analyzer.shutdownNow() }
        if (overrideGain != null) {
            runCatching { host.setGain(0f) }
            runCatching { host.reapplyHostReplayGain() }
        }
        overrideGain = null
        log("controller closed")
    }

    private companion object {
        const val RETRY_SHORT_DELAY_MS = 3 * 1000L
        const val RETRY_LONG_DELAY_MS = 10 * 60 * 1000L
        const val MAX_QUICK_RETRIES = 3
    }

    private data class Failure(val at: Long, val attempts: Int)
}
