package com.bluefish.spw.loudness.tools

import com.bluefish.spw.loudness.LoudnessAnalyzer
import com.bluefish.spw.loudness.LoudnessDebug
import java.nio.file.Path

/** Standalone probe: `gradlew probe -PprobeArgs="<file1>|<file2>|..."`. */
fun main(args: Array<String>) {
    LoudnessDebug.sink = { println("[LoudnessMatch] $it") }
    if (args.isEmpty()) {
        println("usage: LoudnessProbe <audio file> [more files...]")
        return
    }
    for (arg in args) {
        val path = runCatching { Path.of(arg) }.getOrNull()
        if (path == null) {
            println("invalid path: $arg")
            continue
        }
        val started = System.nanoTime()
        val result = LoudnessAnalyzer.analyze(path, allowTags = true)
        val elapsed = (System.nanoTime() - started) / 1_000_000
        if (result == null) {
            println("$arg -> FAILED (${elapsed} ms)")
        } else {
            println(
                "$arg -> lufs=${"%.2f".format(result.lufs)} peak=${"%.4f".format(result.peak)} " +
                    "sr=${result.sampleRate} ch=${result.channels} dur=${result.durationMs}ms " +
                    "source=${result.source} (${elapsed} ms)"
            )
        }
    }
}
