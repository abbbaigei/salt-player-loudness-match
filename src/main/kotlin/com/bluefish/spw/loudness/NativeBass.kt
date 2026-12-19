package com.bluefish.spw.loudness

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.nio.file.Files
import java.nio.file.Path

/** The small subset of the public BASS 2.4 decoding API used for loudness analysis. */
internal interface BassNative : Library {
    fun BASS_Init(device: Int, freq: Int, flags: Int, win: Pointer?, clsid: Pointer?): Boolean
    fun BASS_ErrorGetCode(): Int
    fun BASS_StreamCreateFile(mem: Boolean, file: WString, offset: Long, length: Long, flags: Int): Int
    fun BASS_StreamFree(handle: Int): Boolean
    fun BASS_ChannelGetInfo(handle: Int, info: BassChannelInfo): Boolean
    fun BASS_ChannelGetData(handle: Int, buffer: Pointer, length: Int): Int
    fun BASS_PluginLoad(file: String, flags: Int): Int
}

@Structure.FieldOrder("freq", "chans", "flags", "ctype", "origres", "plugin", "sample", "filename")
internal class BassChannelInfo : Structure() {
    @JvmField var freq: Int = 0
    @JvmField var chans: Int = 0
    @JvmField var flags: Int = 0
    @JvmField var ctype: Int = 0
    @JvmField var origres: Int = 0
    @JvmField var plugin: Int = 0
    @JvmField var sample: Int = 0
    @JvmField var filename: Pointer? = null
}

internal object BassFlags {
    const val STREAM_DECODE = 0x200000
    const val SAMPLE_FLOAT = 0x100
    const val UNICODE = 0x80000000.toInt()
    const val DATA_FLOAT = 0x40000000
}

/** Debug/info sink shared by the audio helpers. Falls back to stdout outside the plugin. */
internal object LoudnessDebug {
    @Volatile
    var sink: ((String) -> Unit)? = null

    fun log(message: String) {
        sink?.invoke(message) ?: println("[LoudnessMatch] $message")
    }
}

/** Locates the BASS DLLs that Salt Player ships in `app/resources`. */
internal object BassPaths {
    fun resolve(dll: String): Path? {
        val candidates = buildList {
            System.getProperty("loudness.bass.dir")?.let { add(Path.of(it).resolve(dll)) }
            System.getenv("SALT_LOUDNESS_BASS_DIR")?.let { add(Path.of(it).resolve(dll)) }
            ProcessHandle.current().info().command().orElse(null)?.let { exe ->
                val dir = runCatching { Path.of(exe).parent }.getOrNull()
                if (dir != null) {
                    add(dir.resolve("app").resolve("resources").resolve(dll))
                    add(dir.resolve("resources").resolve(dll))
                    add(dir.resolve(dll))
                }
            }
            add(
                Path.of(
                    "C:\\Program Files (x86)\\Steam\\steamapps\\common\\Salt Player for Windows\\app\\resources",
                    dll
                )
            )
            add(Path.of(System.getProperty("user.dir"), "app", "resources", dll))
            add(Path.of(System.getProperty("user.dir"), dll))
        }
        return candidates.firstOrNull { Files.isRegularFile(it) }
    }
}

/**
 * BASS is already owned by Salt Player inside the host process. We only create independent
 * decode streams. Initialisation is attempted once for standalone probes and harmless when the
 * host already initialised BASS (BASS_Init then reports BASS_ERROR_ALREADY).
 */
internal object BassRuntime {
    private val lock = Any()

    @Volatile
    private var loaded: BassNative? = null

    @Volatile
    private var initTried = false

    fun native(): BassNative? {
        loaded?.let { return it }
        synchronized(lock) {
            loaded?.let { return it }
            val dll = BassPaths.resolve("bass.dll")
            if (dll == null) {
                LoudnessDebug.log(
                    "bass.dll not found; command=" +
                        ProcessHandle.current().info().command().orElse("?")
                )
                return null
            }
            LoudnessDebug.log("loading BASS from $dll")
            val instance = runCatching {
                Native.load(dll.toAbsolutePath().toString(), BassNative::class.java)
            }.getOrNull() ?: return null
            loaded = instance
            return instance
        }
    }

    fun ensureInit(bass: BassNative) {
        if (initTried) return
        synchronized(lock) {
            if (initTried) return
            initTried = true
            val ok = runCatching { bass.BASS_Init(0, 48000, 0, null, null) }.getOrDefault(false)
            if (!ok) {
                // Expected when Salt Player already owns BASS; its initialisation remains active.
                val error = runCatching { bass.BASS_ErrorGetCode() }.getOrDefault(-1)
                if (error != 14) {
                    LoudnessDebug.log("BASS_Init(no sound) returned false, error=$error")
                }
            }
            for (name in listOf(
                "bassflac.dll", "bassopus.dll", "bassalac.dll", "bassape.dll",
                "bassdsd.dll", "basscd.dll", "bass_dts.dll",
            )) {
                val plugin = BassPaths.resolve(name) ?: continue
                val handle = runCatching { bass.BASS_PluginLoad(plugin.toAbsolutePath().toString(), 0) }.getOrDefault(0)
                if (handle == 0) {
                    val error = runCatching { bass.BASS_ErrorGetCode() }.getOrDefault(-1)
                    // Already loaded by the host is normal.
                    if (error != 14) {
                        LoudnessDebug.log("BASS_PluginLoad($name) failed, error=$error")
                    }
                }
            }
        }
    }
}
