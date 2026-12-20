package io.github.ryanrrt.spw.emby

import com.xuncorp.spw.workshop.api.*
import io.github.ryanrrt.spw.emby.i18n.I18n
import java.lang.reflect.Proxy

/** 独立测试进程模拟宿主注入；产品代码不得修改 WorkshopApi.instance。 */
object PermissionLifecycleTest {
    @JvmStatic
    fun main(args: Array<String>) {
        var warnings = 0
        val manager =
            Proxy.newProxyInstance(
                WorkshopApi::class.java.classLoader,
                arrayOf(WorkshopApi.Manager::class.java),
            ) { _, method, values ->
                check(method.name == "isPermissionGranted") {
                    "Denied startup must not access config or host resources"
                }
                check(values?.get(0) == PluginPermission.CLASS_TRANSFORM)
                false
            } as WorkshopApi.Manager
        val ui =
            object : WorkshopApi.Ui {
                override fun toast(text: String, type: WorkshopApi.Ui.ToastType) {
                    check(text == I18n.current().permissionHelpToast)
                    check(type == WorkshopApi.Ui.ToastType.Warning)
                    warnings++
                }
            }
        val api =
            Proxy.newProxyInstance(
                WorkshopApi::class.java.classLoader,
                arrayOf(WorkshopApi::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getManager" -> manager
                    "getUi" -> ui
                    else -> error("Denied startup must not register hooks or playback")
                }
            } as WorkshopApi
        WorkshopApi.instance = api
        val plugin =
            EmbyPlugin(PluginContext(EmbyPlugin.ID, "test", ".", "1.20.0", Channel.Steam))
        repeat(2) {
            plugin.start()
            plugin.stop()
        }
        check(warnings == 2) { "Each denied enable must explain how to grant permission" }
        val session =
            EmbyPlugin::class.java.getDeclaredField("session").apply { isAccessible = true }
        check(session.get(plugin) == null) { "Denied startup must not retain a session" }
        val ext = EmbyPlaybackExtension()
        check(
            ext.onAfterLoadLyrics(
                PlaybackExtensionPoint.MediaItem("t", "a", "al", "aa", "C:\\a.flac"),
            ) == null,
        ) {
            "Extension must return null when plugin session is inactive"
        }
        println("PASS denied permission startup, repeated stop, and inactive lyrics extension")
    }
}
