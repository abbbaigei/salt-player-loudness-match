@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

package com.bluefish.spw.loudness

import com.xuncorp.spw.workshop.api.config.ConfigHelper

internal data class MatchConfig(
    val enabled: Boolean = true,
    val maxBoostDb: Float = 12f,
    val maxCutDb: Float = 12f,
    val peakProtection: Boolean = true,
    val resetBaseOnStart: Boolean = true,
)

/** Reads and writes the host-rendered `config.json` preference file. */
internal class ConfigStore(private val helper: ConfigHelper) {
    fun read(): MatchConfig = MatchConfig(
        enabled = helper.get("enabled", true),
        maxBoostDb = helper.get("max_boost", 12f).coerceIn(0f, 24f),
        maxCutDb = helper.get("max_cut", 12f).coerceIn(0f, 36f),
        peakProtection = helper.get("peak_protection", true),
        resetBaseOnStart = helper.get("reset_base_on_start", true),
    )

    fun setEnabled(value: Boolean) {
        helper.set("enabled", value)
        helper.save()
    }

    fun setMaxBoost(value: Float) {
        helper.set("max_boost", value.coerceIn(0f, 24f))
        helper.save()
    }

    fun setPeakProtection(value: Boolean) {
        helper.set("peak_protection", value)
        helper.save()
    }
}
