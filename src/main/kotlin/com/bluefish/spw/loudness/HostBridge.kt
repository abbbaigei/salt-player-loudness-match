@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

package com.bluefish.spw.loudness

import com.xuncorp.spw.workshop.api.WorkshopApi
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Reaches the few Salt Player internals that the public Workshop API does not expose.
 * Targets are the obfuscated names of Salt Player for Windows 1.20.0 (build 1.20.x):
 *
 * - `com.xuncorp.pisces.PiscesPlayer`        abstract player, `Ԫ(float)` = replay gain (dB)
 * - `com.xuncorp.pisces.ԩ`                  desktop player implementation
 * - `com.xuncorp.voxzen.service.PlaybackService`  playback service (`getPlayer()` inherited)
 * - `com.xuncorp.voxzen.service.PlaybackMonitor`  exposes StateFlow<PiscesMediaItem>
 * - `com.xuncorp.pisces.PiscesMediaItem`     id/title/artist/album/albumArtist/path getters
 */
internal class HostBridge(
    private val libraryReadGrantedProvider: () -> Boolean,
    private val log: (String) -> Unit,
) {
    private val logged = ConcurrentHashMap.newKeySet<String>()

    private fun logOnce(key: String, message: String) {
        if (logged.add(key)) log(message)
    }

    private val gainMethodName = "\u052a"
    private val getterId = "\u037f"
    private val getterTitle = "\u0528"
    private val getterArtist = "\u0529"
    private val getterPath = "\u052c"
    private val clsPiscesPlayer = "com.xuncorp.pisces.PiscesPlayer"
    private val clsMonitor = "com.xuncorp.voxzen.service.PlaybackMonitor"

    @Volatile
    private var serviceRef: WeakReference<Any>? = null

    @Volatile
    private var playerRef: WeakReference<Any>? = null

    @Volatile
    private var gainMethod: Method? = null

    @Volatile
    private var lastAppliedLogged: Float? = null

    val libraryReadGranted: Boolean
        get() = runCatching { libraryReadGrantedProvider() }.getOrDefault(false)

    fun hasPlayer(): Boolean = playerRef?.get() != null

    fun captureService(service: Any?) {
        if (service == null) return
        serviceRef = WeakReference(service)
        val player = runCatching {
            findZeroArgMethod(service.javaClass, "getPlayer")?.invoke(service)
        }.getOrNull()
        if (player != null) capturePlayer(player)
    }

    fun capturePlayer(player: Any?) {
        if (player != null) {
            if (playerRef?.get() !== player) {
                lastAppliedLogged = null
            }
            playerRef = WeakReference(player)
        }
    }

    /** Applies the per-song replay gain in dB through the player's public abstract setter. */
    fun setGain(gainDb: Float): Boolean {
        if (!gainDb.isFinite()) return false
        val player = playerRef?.get() ?: return false
        val method = resolveGainMethod(player) ?: return false
        return runCatching {
            method.invoke(player, gainDb)
            if (lastAppliedLogged?.let { kotlin.math.abs(it - gainDb) > 0.005f } != false) {
                lastAppliedLogged = gainDb
                log("applied gain ${String.format(java.util.Locale.ROOT, "%+.2f", gainDb)} dB")
            }
            true
        }.getOrElse {
            logOnce("set-gain", "setGain failed: ${it.message}")
            false
        }
    }

    /** Ask the host to restore its own ReplayGain handling (used when this plugin steps back). */
    fun reapplyHostReplayGain() {
        val service = serviceRef?.get() ?: return
        runCatching {
            findZeroArgMethod(service.javaClass, "applyReplayGain")?.invoke(service)
        }.onFailure {
            logOnce("reapply-host-gain", "host applyReplayGain unavailable: ${it.message}")
        }
    }

    private fun resolveGainMethod(player: Any): Method? {
        gainMethod?.let { return it }
        val candidates = listOfNotNull(
            runCatching { Class.forName(clsPiscesPlayer) }.getOrNull(),
            player.javaClass,
        )
        for (type in candidates) {
            val found = runCatching {
                type.methods.firstOrNull {
                    it.name == gainMethodName && it.parameterCount == 1 &&
                        it.parameterTypes[0] == Float::class.javaPrimitiveType
                }
            }.getOrNull()
            if (found != null) {
                gainMethod = found
                return found
            }
        }
        logOnce("gain-method", "Host gain setter not found; SPW version may be unsupported")
        return null
    }

    fun currentTrack(): TrackRef? = currentTrackFromMonitor() ?: currentTrackFromWorkshop()

    /** Fast, allocation-light lookup used from the host's audio/loader thread inside a hook. */
    fun currentTrackFromMonitor(): TrackRef? {
        return runCatching {
            val monitorClass = Class.forName(clsMonitor)
            val instance = monitorClass.getField("INSTANCE").get(null)
            val flow = monitorClass.getMethod("getMediaItem").invoke(instance) ?: return null
            val item = stateFlowValue(flow) ?: return null
            readMediaItem(item)
        }.getOrElse {
            logOnce("monitor-${it.javaClass.simpleName}", "PlaybackMonitor unavailable: ${it.message}")
            null
        }
    }

    /**
     * The concrete StateFlow implementation is not a public class, so the JVM rejects reflective
     * access to its members. Invoke getValue() through the exported StateFlow interface instead.
     */
    private fun stateFlowValue(flow: Any): Any? {
        val interfaceMethod = runCatching {
            val stateFlow = Class.forName("kotlinx.coroutines.flow.StateFlow")
            stateFlow.methods.firstOrNull { it.name == "getValue" && it.parameterCount == 0 }
        }.getOrNull()
        val method = interfaceMethod ?: findZeroArgMethod(flow.javaClass, "getValue") ?: return null
        return runCatching { method.invoke(flow) }.getOrNull()
    }

    private fun currentTrackFromWorkshop(): TrackRef? {
        if (!libraryReadGranted) return null
        val item = runCatching { WorkshopApi.playback.getCurrentMediaItem() }.getOrElse {
            logOnce("workshop-current", "Workshop currentMediaItem failed: ${it.message}")
            return null
        } ?: return null
        if (item.path.isBlank()) return null
        return TrackRef(id = item.id, path = item.path, title = item.title, artist = item.artist)
    }

    private fun readMediaItem(item: Any): TrackRef? {
        val type = item.javaClass
        fun read(name: String): String =
            runCatching { type.getMethod(name).invoke(item) as? String ?: "" }.getOrDefault("")

        val path = read(getterPath)
        if (path.isBlank()) return null
        return TrackRef(
            id = read(getterId),
            path = path,
            title = read(getterTitle),
            artist = read(getterArtist),
        )
    }

    private fun findZeroArgMethod(type: Class<*>, name: String): Method? {
        var current: Class<*>? = type
        while (current != null) {
            val method = runCatching {
                current.declaredMethods.firstOrNull { it.name == name && it.parameterCount == 0 }
            }.getOrNull()
            if (method != null) {
                runCatching { method.trySetAccessible() }
                return method
            }
            current = current.superclass
        }
        return null
    }
}
