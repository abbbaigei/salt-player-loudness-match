@file:OptIn(
    androidx.compose.runtime.InternalComposeApi::class,
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
)

package com.bluefish.spw.loudness

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltTheme
import java.lang.reflect.Method
import kotlin.jvm.functions.Function0
import kotlin.jvm.functions.Function3

/**
 * Native title-bar entry. The host's caption row calls our hook after its debug anchor; this
 * composable invokes the same host caption control the other title-bar buttons use.
 *
 * Targets below are for Salt Player for Windows 1.20.0. If they change, the hook registration
 * fails safely or this composable renders nothing, leaving the mini-player badge as the fallback.
 */
@Composable
internal fun LoudnessTitlebarButton() {
    val method = HostCaptionControl.method
    if (method == null) {
        HostCaptionControl.reportUnavailable()
        return
    }
    val icon: @Composable BoxScope.() -> Unit = {
        LoudnessTitlebarIcon()
    }
    method.invoke(
        null,
        {
            MainPlugin.uiLog("titlebar clicked")
            MainPlugin.requestPanel()
        },
        "响度匹配",
        Modifier.semantics { contentDescription = "响度匹配" },
        true,
        null,
        0f,
        icon,
        currentComposer,
        0,
        32,
    )
}

@Composable
private fun BoxScope.LoudnessTitlebarIcon() {
    val color = if (SaltTheme.configs.isDarkTheme) Color(0xFF63A8FF) else Color(0xFF2F6FD0)
    Canvas(
        Modifier
            .align(Alignment.Center)
            .size(20.dp),
    ) {
        val unit = size.minDimension / 24f
        val speaker = Path().apply {
            moveTo(3f * unit, 9f * unit)
            lineTo(7f * unit, 9f * unit)
            lineTo(11f * unit, 5f * unit)
            lineTo(11f * unit, 19f * unit)
            lineTo(7f * unit, 15f * unit)
            lineTo(3f * unit, 15f * unit)
            close()
        }
        drawPath(speaker, color)
        val stroke = Stroke(width = 1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = color,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(6f * unit, 7f * unit),
            size = Size(10f * unit, 10f * unit),
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(2f * unit, 3f * unit),
            size = Size(18f * unit, 18f * unit),
            style = stroke,
        )
    }
}

private object HostCaptionControl {
    private const val CAPTION_CLASS = "com.xuncorp.voxzen.ui.component.\u0529"
    private const val CAPTION_METHOD = "\u037f"

    @Volatile
    private var reportedUnavailable = false

    val method: Method? by lazy {
        runCatching {
            Class.forName(CAPTION_CLASS).declaredMethods.firstOrNull { method ->
                method.name == CAPTION_METHOD &&
                    java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 10 &&
                    method.parameterTypes[0] == Function0::class.java &&
                    method.parameterTypes[1] == String::class.java &&
                    method.parameterTypes[2] == Modifier::class.java &&
                    method.parameterTypes[3] == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes[4] == String::class.java &&
                    method.parameterTypes[5] == Float::class.javaPrimitiveType &&
                    method.parameterTypes[6] == Function3::class.java &&
                    method.parameterTypes[7] == Composer::class.java &&
                    method.parameterTypes[8] == Int::class.javaPrimitiveType &&
                    method.parameterTypes[9] == Int::class.javaPrimitiveType
            }?.also { it.trySetAccessible() }
        }.getOrNull()
    }

    fun reportUnavailable() {
        if (!reportedUnavailable) {
            reportedUnavailable = true
            MainPlugin.uiLog("titlebar control unavailable")
        }
    }
}
