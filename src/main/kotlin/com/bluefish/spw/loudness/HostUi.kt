@file:OptIn(
    com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class,
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
)

package com.bluefish.spw.loudness

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.Switcher
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.material.MaterialLayer
import com.moriafly.salt.ui.material.SaltHazeStyles
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.Locale

/** Small SaltUI badge appended to the host's mini player. */
@Composable
internal fun LoudnessBadge() {
    val controller = MainPlugin.controllerOrNull() ?: return
    var expanded by remember { mutableStateOf(false) }
    var snapshot by remember(controller) { mutableStateOf(controller.state.value) }
    val hazeInput = HostBackdrop.hazeInput.value
    LaunchedEffect(controller) {
        controller.state.collect { snapshot = it }
    }
    LaunchedEffect(controller) {
        var seen = MainPlugin.panelRequests.value
        MainPlugin.panelRequests.collect { value ->
            if (value != seen) {
                seen = value
                MainPlugin.uiLog("panel request received ($value)")
                expanded = true
            }
        }
    }
    Box {
        Box(
            modifier = Modifier
                .padding(horizontal = 5.dp, vertical = 3.dp)
                .clickable {
                    MainPlugin.uiLog("badge clicked")
                    expanded = true
                }
        ) {
            Text(
                text = badgeText(snapshot),
                color = Color(0xFF63A8FF),
                fontSize = 10.sp,
            )
        }
        if (expanded) {
            Popup(onDismissRequest = { expanded = false }) {
                LoudnessPanel(snapshot, controller, hazeInput) { expanded = false }
            }
        }
    }
}

/**
 * Runs inside the host's main content and captures its HazeState, so the mini-player popup can
 * blur the same backdrop even though the mini player itself is outside that composition local.
 */
@Composable
internal fun BackdropCapture() {
    val hostHazeLocal = hostHazeStateLocal
    val hostHaze = if (hostHazeLocal != null) hostHazeLocal.current else null
    val hazeLocal = hazeStateLocal
    val hazeState = if (hazeLocal != null) hazeLocal.current else null
    val local = popupBackdropLocal
    val backdrop = if (local != null) local.current else null
    val popupInput = backdrop?.let { readHazeInput(it) }
    val activeHaze = hostHaze ?: hazeState
    val input: HazeInput? = activeHaze?.let { HazeInput.Sources(it) } ?: popupInput
    SideEffect {
        if (!HostBackdrop.logged) {
            HostBackdrop.logged = true
            MainPlugin.uiLog(
                "haze source: host=${hostHaze != null} salt=${hazeState != null} " +
                    "popup=${backdrop != null} input=${input != null}",
            )
        }
        if (HostBackdrop.hazeInput.value != input) {
            HostBackdrop.hazeInput.value = input
        }
    }
}

internal object HostBackdrop {
    val hazeInput = mutableStateOf<HazeInput?>(null)
    @Volatile
    var logged: Boolean = false
}

@Composable
private fun LoudnessPanel(
    state: MatchState,
    controller: LoudnessController,
    hazeInput: HazeInput?,
    onClose: () -> Unit,
) {
    val dark = SaltTheme.configs.isDarkTheme
    val fallback = if (dark) Color(0xE61B1D22) else Color(0xE6F7F5FA)
    LoudnessPanelBody(state, controller, onClose, dark, fallback, hazeInput)
}

@Composable
private fun LoudnessPanelBody(
    state: MatchState,
    controller: LoudnessController,
    onClose: () -> Unit,
    dark: Boolean,
    fallback: Color,
    hazeInput: HazeInput?,
) {
    val shape = RoundedCornerShape(20.dp)
    val base = Modifier.width(340.dp).clip(shape)
    val surface = if (hazeInput != null) {
        val style = SaltHazeStyles.blurryGlass(MaterialLayer.SubBackground, dark)
        base.hazeBlur(hazeInput, style)
    } else {
        base.background(fallback, shape)
    }
    LaunchedEffect(hazeInput != null) {
        MainPlugin.uiLog("panel material: haze=${hazeInput != null} dark=$dark")
    }
    Box(
        modifier = surface
            .border(1.dp, if (dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), shape)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "响度匹配", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (state.enabled) "已启用" else "已停用",
                    fontSize = 12.sp,
                    color = if (state.enabled) Color(0xFF63A8FF) else Color(0xFF8A8F98),
                )
            }
            Text(text = state.status, fontSize = 12.sp)
            Text(text = baseLine(state), fontSize = 12.sp)
            Text(text = currentLine(state), fontSize = 12.sp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x22FFFFFF))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "启用", fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switcher(
                    state = state.enabled,
                    onChange = { controller.setEnabledFromUi(it) },
                    modifier = Modifier,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "峰值保护", fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switcher(
                    state = state.peakProtection,
                    onChange = { controller.setPeakProtectionFromUi(it) },
                    modifier = Modifier,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "最大提升 ${String.format(Locale.ROOT, "%.1f", state.maxBoostDb)} dB",
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { controller.adjustMaxBoost(-1f) }) {
                    Text(text = "-1", fontSize = 12.sp)
                }
                Button(onClick = { controller.adjustMaxBoost(1f) }) {
                    Text(text = "+1", fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { controller.setBaseToCurrent() }) {
                    Text(text = "设为基准", fontSize = 12.sp)
                }
                Button(onClick = { controller.clearBase() }) {
                    Text(text = "清除基准", fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { controller.reanalyzeCurrent() }) {
                    Text(text = "重新分析", fontSize = 12.sp)
                }
                Button(onClick = onClose) {
                    Text(text = "关闭", fontSize = 12.sp)
                }
            }
            if (state.limited) {
                Text(
                    text = "增益受到上限 / 峰值保护限制",
                    fontSize = 11.sp,
                    color = Color(0xFFD8A657),
                )
            }
            if (!state.hostReady) {
                Text(
                    text = "正在等待宿主播放器接口…",
                    fontSize = 11.sp,
                    color = Color(0xFFD8A657),
                )
            }
        }
    }
}

/**
 * SaltUI's popup backdrop local is internal; read the instance so popups can use the same
 * GlassSource/Haze backdrop as SaltUI's own popup menus.
 */
@Suppress("UNCHECKED_CAST")
private val popupBackdropLocal: ProvidableCompositionLocal<Any?>? by lazy {
    runCatching {
        val field = Class.forName("com.moriafly.salt.ui.popup.PopupMenuBackdropKt")
            .getDeclaredField("LocalPopupBackdrop")
        field.trySetAccessible()
        field.get(null) as ProvidableCompositionLocal<Any?>
    }.getOrNull()
}

/** SaltUI's HazeState composition local is internal. */
@Suppress("UNCHECKED_CAST")
private val hazeStateLocal: ProvidableCompositionLocal<HazeState?>? by lazy {
    runCatching {
        val field = Class.forName("com.moriafly.salt.ui.material.MaterialKt").getDeclaredField("LocalHazeState")
        field.trySetAccessible()
        field.get(null) as ProvidableCompositionLocal<HazeState?>
    }.getOrNull()
}

/** The host's own HazeState composition local (obfuscated host package). */
@Suppress("UNCHECKED_CAST")
private val hostHazeStateLocal: ProvidableCompositionLocal<HazeState?>? by lazy {
    runCatching {
        val cls = Class.forName("com.xuncorp.voxzen.ui.component.\u052c")
        val getter = cls.declaredMethods.firstOrNull { method ->
            method.parameterCount == 0 &&
                java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                method.returnType.name == "androidx.compose.runtime.ProvidableCompositionLocal" &&
                method.genericReturnType.typeName.contains("HazeState")
        } ?: return@runCatching null
        getter.trySetAccessible()
        getter.invoke(null) as ProvidableCompositionLocal<HazeState?>
    }.getOrNull()
}

private fun readHazeInput(backdrop: Any): HazeInput? = runCatching {
    backdrop.javaClass.getMethod("getInput").invoke(backdrop) as? HazeInput
}.getOrNull()

private fun badgeText(state: MatchState): String {
    if (!state.enabled) return "响度 关"
    val gain = state.gainDb
    return when {
        gain != null -> String.format(Locale.ROOT, "响度 %+.1f", gain)
        state.analyzing -> "响度 …"
        state.baseTitle.isNotBlank() && state.baseLufs == null -> "响度 基准"
        state.baseTitle.isBlank() && state.currentTitle.isBlank() -> "响度 --"
        else -> "响度 基准"
    }
}

private fun baseLine(state: MatchState): String = when {
    state.baseTitle.isBlank() -> "基准：未设置（第一首歌将作为基准）"
    state.baseLufs != null -> "基准：${state.baseTitle} · ${fmt(state.baseLufs)} LUFS"
    else -> "基准：${state.baseTitle} · 正在测量…"
}

private fun currentLine(state: MatchState): String {
    if (state.currentTitle.isBlank() && state.currentLufs == null) return "当前：未播放"
    val lufs = state.currentLufs?.let { "${fmt(it)} LUFS" } ?: "待测量"
    val peak = state.currentPeakDb?.let { " · 峰值 ${fmt(it)} dBFS" } ?: ""
    return "当前：${state.currentTitle.ifBlank { "未知歌曲" }} · $lufs$peak"
}

private fun fmt(value: Float): String = String.format(Locale.ROOT, "%.1f", value)
