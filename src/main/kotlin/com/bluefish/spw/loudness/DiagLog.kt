package com.bluefish.spw.loudness

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Tiny append-only diagnostics log in the plugin data directory. */
internal class DiagLog(private val file: Path) {
    private val lock = Any()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    fun log(message: String) {
        val line = "[${LocalDateTime.now().format(formatter)}] $message"
        println("[LoudnessMatch] $message")
        synchronized(lock) {
            runCatching {
                Files.createDirectories(file.parent)
                if (Files.isRegularFile(file) && Files.size(file) > 1_000_000L) {
                    Files.move(file, file.resolveSibling(file.fileName.toString() + ".old"), StandardCopyOption.REPLACE_EXISTING)
                }
                Files.writeString(file, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
        }
    }
}
