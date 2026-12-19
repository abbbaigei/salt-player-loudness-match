package com.bluefish.spw.loudness

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

internal data class TrackRef(
    val id: String = "",
    val path: String = "",
    val title: String = "",
    val artist: String = "",
)

internal data class BaseInfo(
    val track: TrackRef = TrackRef(),
    val lufs: Float? = null,
    val peak: Float? = null,
    val source: String = "",
)

/** Persists per-file loudness results and the current reference song. */
internal class MatchStore(private val dir: Path) {
    internal data class CacheEntry(
        val size: Long = 0L,
        val modified: Long = 0L,
        val result: AnalysisResult = AnalysisResult(),
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val cacheFile = dir.resolve("analysis-cache.json")
    private val baseFile = dir.resolve("base.json")
    private val lock = Any()
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    var base: BaseInfo? = null

    fun load() {
        runCatching {
            if (Files.isRegularFile(cacheFile)) {
                val type = object : TypeToken<Map<String, CacheEntry>>() {}.type
                val map: Map<String, CacheEntry?>? = gson.fromJson(Files.readString(cacheFile), type)
                map?.forEach { (key, entry) ->
                    if (entry != null && entry.result.lufs.isFinite()) cache[key] = entry
                }
            }
        }
        runCatching {
            if (Files.isRegularFile(baseFile)) {
                base = gson.fromJson(Files.readString(baseFile), BaseInfo::class.java)
            }
        }
    }

    fun lookup(path: Path): AnalysisResult? {
        val absolute = path.toAbsolutePath().toString()
        val entry = cache[absolute] ?: return null
        val size = runCatching { Files.size(path) }.getOrNull() ?: return null
        val modified = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrNull() ?: return null
        if (entry.size != size || entry.modified != modified) return null
        return entry.result
    }

    fun peek(pathText: String): AnalysisResult? {
        if (pathText.isBlank()) return null
        val absolute = runCatching { Path.of(pathText).toAbsolutePath().toString() }.getOrNull() ?: return null
        return cache[absolute]?.result
    }

    fun put(path: Path, result: AnalysisResult) {
        val absolute = path.toAbsolutePath().toString()
        val size = runCatching { Files.size(path) }.getOrDefault(0L)
        val modified = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        cache[absolute] = CacheEntry(size, modified, result)
        if (cache.size > 6000) {
            cache.entries.sortedBy { it.value.result.analyzedAt }
                .take(cache.size - 5000)
                .forEach { cache.remove(it.key) }
        }
        writeCache()
    }

    fun remove(path: Path) {
        cache.remove(path.toAbsolutePath().toString())
        writeCache()
    }

    private fun writeCache() {
        synchronized(lock) {
            runCatching {
                Files.createDirectories(dir)
                val tmp = dir.resolve("analysis-cache.json.tmp")
                Files.writeString(tmp, gson.toJson(cache))
                Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING)
            }.onFailure { println("[LoudnessMatch] cache write failed: ${it.message}") }
        }
    }

    fun saveBase() {
        synchronized(lock) {
            runCatching {
                Files.createDirectories(dir)
                val tmp = dir.resolve("base.json.tmp")
                Files.writeString(tmp, gson.toJson(base))
                Files.move(tmp, baseFile, StandardCopyOption.REPLACE_EXISTING)
            }.onFailure { println("[LoudnessMatch] base write failed: ${it.message}") }
        }
    }
}
