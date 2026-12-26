package io.github.gaboron.spwhooks.playback

import io.github.gaboron.spwhooks.SpwHooks
import com.xuncorp.spw.workshop.api.WorkshopApi

open class QueueInsertion(loader: ClassLoader) {
    protected val type = loader.loadClass(SpwHooks.CONTROLLER)
    protected val media = loader.loadClass("com.xuncorp.pisces.PiscesMediaItem")
    protected val constructor = media.constructors.single { it.parameterCount == 6 }
    protected val play = type.getMethod("addToPlay", media)
    protected val add = type.methods.single { it.name == "addToPlayNext" && it.parameterCount == 2 }
    protected val positions = add.parameterTypes.first().enumConstants.associateBy { (it as Enum<*>).name }
    protected val player by lazy { type.getField("INSTANCE").get(null) }
}

object PlaybackWindow {
    fun stop() {
        val controller = WorkshopApi::class.java.classLoader.loadClass(SpwHooks.CONTROLLER)
        controller.getMethod("stop").invoke(controller.getField("INSTANCE").get(null))
    }

    private val type = WorkshopApi::class.java.classLoader.loadClass("com.xuncorp.voxzen.util.AppConfig")
    private val config = type.getField("INSTANCE").get(null)

    fun show(visible: Boolean) {
        type.getMethod("updateMainWindowVisible", Boolean::class.java).invoke(config, visible)
    }

    fun desktopLyrics() = type.getMethod("getDesktopLyrics").invoke(config) as Boolean

    fun setLyrics(enabled: Boolean) {
        type.getMethod("setDesktopLyrics", Boolean::class.java).invoke(config, enabled)
    }
}

object LyricsPanel {
    private val config = WorkshopApi::class.java.classLoader.loadClass("com.xuncorp.voxzen.util.AppConfig")
    private val read = config.getMethod("getPlaybackScreenLyricsVisible")
    private val update = config.getMethod("updatePlaybackScreenLyricsVisible", Boolean::class.java)
    private val settings by lazy { config.getField("INSTANCE").get(null) }

    var visible: Boolean
        get() = read.invoke(settings) as Boolean
        set(value) { update.invoke(settings, value) }
}
