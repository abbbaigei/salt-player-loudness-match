@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

package com.bluefish.spw.loudness

import com.xuncorp.spw.workshop.api.WorkshopApi

/** Static entry points referenced by `preference_config.json` button actions. */
class ConfigActions {
    companion object {
        @JvmStatic
        fun setCurrentAsBase() = withController("已把当前歌曲设为基准") { it.setBaseToCurrent() }

        @JvmStatic
        fun clearBase() = withController("基准已清除，下一首将成为新基准") { it.clearBase() }

        @JvmStatic
        fun reanalyzeCurrent() = withController("已开始重新分析当前歌曲") { it.reanalyzeCurrent() }

        @JvmStatic
        fun showStatus() {
            val controller = MainPlugin.controllerOrNull()
            if (controller == null) {
                unavailable()
                return
            }
            WorkshopApi.ui.toast(controller.statusSummary(), WorkshopApi.Ui.ToastType.Success)
        }

        @JvmStatic
        fun openPanel() {
            if (MainPlugin.controllerOrNull() == null) {
                unavailable()
                return
            }
            MainPlugin.requestPanel()
        }

        private inline fun withController(message: String, block: (LoudnessController) -> Unit) {
            val controller = MainPlugin.controllerOrNull()
            if (controller == null) {
                unavailable()
                return
            }
            block(controller)
            WorkshopApi.ui.toast(message, WorkshopApi.Ui.ToastType.Success)
        }

        private fun unavailable() {
            WorkshopApi.ui.toast(
                "响度匹配尚未就绪，请确认已授予“修改应用行为”权限",
                WorkshopApi.Ui.ToastType.Warning,
            )
        }
    }
}
