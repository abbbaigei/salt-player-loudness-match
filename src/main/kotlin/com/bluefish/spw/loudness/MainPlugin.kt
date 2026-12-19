@file:OptIn(com.xuncorp.spw.workshop.api.UnstableSpwWorkshopApi::class)

package com.bluefish.spw.loudness

import com.xuncorp.spw.workshop.api.PluginContext
import com.xuncorp.spw.workshop.api.PluginPermission
import com.xuncorp.spw.workshop.api.SpwPlugin
import com.xuncorp.spw.workshop.api.WorkshopApi
import com.xuncorp.spw.workshop.api.config.ConfigHelper
import com.xuncorp.spw.workshop.api.config.ConfigManager
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.file.Files
import java.util.function.Consumer

/**
 * Loudness Match for Salt Player for Windows.
 *
 * The first played song becomes the loudness reference; every following song gets an automatic
 * replay-gain offset so all songs play at the same loudness. Compatible with SPW 1.20.x.
 */
class MainPlugin(pluginContext: PluginContext) : SpwPlugin(pluginContext) {
    private var controller: LoudnessController? = null
    private var configManager: ConfigManager? = null
    private var listener: Consumer<ConfigHelper>? = null
    private var log: DiagLog? = null
    private val hookHandles = mutableListOf<AutoCloseable>()

    override fun start() {
        current = this
        try {
            if (!WorkshopApi.manager.isPermissionGranted(PluginPermission.CLASS_TRANSFORM)) {
                WorkshopApi.ui.toast(
                    "响度匹配需要“修改应用行为”权限",
                    WorkshopApi.Ui.ToastType.Warning,
                )
                return
            }

            val manager = WorkshopApi.manager.createConfigManager()
            configManager = manager
            val helper = manager.getConfig()
            val dataDir = helper.getConfigPath().toAbsolutePath().parent
            Files.createDirectories(dataDir)

            val diag = DiagLog(dataDir.resolve("loudness-match.log"))
            log = diag
            LoudnessDebug.sink = { message -> diag.log(message) }
            diag.log(
                "start version=${pluginContext.pluginVersion} host=${pluginContext.spwVersion} " +
                    "channel=${pluginContext.spwChannel} data=$dataDir"
            )

            val configStore = ConfigStore(helper)
            val store = MatchStore(dataDir)
            store.load()
            val host = HostBridge(
                libraryReadGrantedProvider = {
                    WorkshopApi.manager.isPermissionGranted(PluginPermission.LIBRARY_READ)
                },
                log = { message -> diag.log(message) },
            )
            val ctl = LoudnessController(host, store, configStore) { message -> diag.log(message) }
            controller = ctl

            val configListener = Consumer<ConfigHelper> {
                runCatching { ctl.onConfigChanged() }.onFailure { diag.log("config listener error: ${it.message}") }
            }
            listener = configListener
            manager.addConfigChangeListener(configListener)

            installHooks(ctl, host, diag)
            ctl.start()
            diag.log("started")
            WorkshopApi.ui.toast("响度匹配已启用", WorkshopApi.Ui.ToastType.Success)
        } catch (failure: Throwable) {
            log?.log("start failed: ${failure.stackTraceToString()}") ?: println(failure.stackTraceToString())
            WorkshopApi.ui.toast(
                "响度匹配启动失败：${failure.message ?: failure.javaClass.simpleName}",
                WorkshopApi.Ui.ToastType.Error,
            )
        }
    }

    override fun stop() {
        listener?.let { configListener ->
            runCatching { configManager?.removeConfigChangeListener(configListener) }
        }
        listener = null
        hookHandles.asReversed().forEach { handle -> runCatching { handle.close() } }
        hookHandles.clear()
        runCatching { controller?.close() }
        controller = null
        log?.log("stop")
        current = null
    }

    private fun installHooks(ctl: LoudnessController, host: HostBridge, diag: DiagLog) {
        val registrar = WorkshopApi.hookRegistrar
        fun safe(name: String, block: () -> AutoCloseable) {
            runCatching { block() }
                .onSuccess {
                    hookHandles += it
                    diag.log("hook ok: $name")
                }
                .onFailure { diag.log("hook failed: $name: ${it.message}") }
        }

        safe("updateProgress") {
            registrar.hookMethod(
                className = "com.xuncorp.voxzen.service.PlaybackService",
                methodName = "updateProgress",
                parameterTypes = listOf("long", "long"),
            ) {
                after { call ->
                    runCatching {
                        host.captureService(call.thisObject)
                        ctl.requestRefresh("host-progress")
                    }
                }
            }
        }

        safe("onPlayerSet") {
            registrar.hookMethod(
                className = "com.xuncorp.voxzen.service.PlaybackService",
                methodName = "onPlayerSet",
                parameterTypes = listOf("com.xuncorp.pisces.PiscesPlayer"),
            ) {
                after { call ->
                    runCatching {
                        host.captureService(call.thisObject)
                        host.capturePlayer(call.args.getOrNull(0))
                        ctl.onHostPlayerChanged()
                    }
                }
            }
        }

        safe("applyReplayGain") {
            registrar.hookMethod(
                className = "com.xuncorp.voxzen.service.PlaybackService",
                methodName = "applyReplayGain",
                parameterTypes = emptyList(),
            ) {
                after { call ->
                    runCatching {
                        host.captureService(call.thisObject)
                        ctl.onHostPlayerChanged()
                    }
                }
            }
        }

        safe("miniPlayerBadge") {
            registrar.afterComposable(
                className = "com.xuncorp.voxzen.ui.player.mini.\u0784",
                methodName = "\u037f",
                inClass = "com.xuncorp.voxzen.ui.player.mini.\u052b",
                parameterTypes = listOf(
                    "kotlin.jvm.functions.Function0",
                    "androidx.compose.ui.Modifier",
                ),
                priority = 50,
            ) {
                LoudnessBadge()
            }
        }

        safe("backdropCapture") {
            registrar.afterComposable(
                className = "com.xuncorp.voxzen.ui.navigation.AppNavigationKt",
                methodName = "AppNavigation",
                inClass = "androidx.compose.ui.\u01bc",
                parameterTypes = emptyList(),
                priority = 50,
            ) {
                BackdropCapture()
            }
        }

        safe("titlebarEntry") {
            registrar.afterComposable(
                className = "androidx.compose.ui.\u0920",
                methodName = "\u037f",
                inClass = "androidx.compose.ui.\u0285",
                parameterTypes = emptyList(),
                priority = 50,
            ) {
                LoudnessTitlebarButton()
            }
        }
    }

    companion object {
        @Volatile
        private var current: MainPlugin? = null

        internal val panelRequests = MutableStateFlow(0)

        internal fun controllerOrNull(): LoudnessController? = current?.controller

        internal fun requestPanel() {
            panelRequests.value = panelRequests.value + 1
        }

        internal fun uiLog(message: String) {
            current?.log?.log(message)
        }
    }

}
