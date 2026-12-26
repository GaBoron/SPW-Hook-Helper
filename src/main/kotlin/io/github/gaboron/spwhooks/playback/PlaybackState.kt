package io.github.gaboron.spwhooks.playback

import io.github.gaboron.spwhooks.SpwHooks
import java.lang.reflect.Method

private const val CONFIG = "com.xuncorp.voxzen.util.AppConfig"
private const val CONTROLLER = SpwHooks.CONTROLLER
private fun instance(loader: ClassLoader, name: String) = loader.loadClass(name).getField("INSTANCE").get(null)

class PlaybackSettings(loader: ClassLoader) {
    @JvmField val config = instance(loader, CONFIG)
    @JvmField val controls = instance(loader, CONTROLLER)
    @JvmField val scalar = getters(config, mapOf(
                "volume" to "getVolume", "replayGainEnabled" to "getVolumeBalance",
                "autoMixEnabled" to "getMorvaniumAutoMix", "powerSaving" to "getPowerSaving",
                "engineMode" to "getPlayerMode", "mainWindowVisible" to "getMainWindowVisible",
                "desktopLyrics" to "getDesktopLyrics", "playerLyrics" to "getPlaybackScreenLyricsVisible",
                "playerLyricsSubText" to "getShowPlayerLyricsSubText",
                "desktopLyricsSubText" to "getShowDesktopLyricsSubText",
                "romanizationMode" to "getLyricsRomanizationMode"));
    @JvmField val speed = SpwHooks(loader).resolve(SpwHooks.SPEED)
    @JvmField val order = config.javaClass.getMethod("getLyricsRetrievalOrder")
    @JvmField val exclusive = config.javaClass.getMethod("getExclusiveProperties")
    @JvmField val exclusiveValue = exclusive.getReturnType().getMethod("\u037f")
}

class OutputState(loader: ClassLoader) {
    @JvmField val controls = instance(loader, CONTROLLER)
    @JvmField val selected = controls.javaClass.getMethod("getCurrentDeviceId")
    @JvmField val list = controls.javaClass.getMethod("getOutputDevices")
    @JvmField val outputInfo = controls.javaClass.getMethod("getPiscesInfo")
    @JvmField val device = loader.loadClass("com.xuncorp.pisces.PiscesPlayer$\u052e")
    @JvmField val deviceId = device.getMethod("\u037f")
    @JvmField val available = device.getMethod("\u052a")
    @JvmField val flags = device.getMethod("\u052c")
    @JvmField val infoType = outputInfo.getReturnType()
    @JvmField val rate = infoType.getMethod("\u037f")
    @JvmField val channels = infoType.getMethod("\u0528")
    @JvmField val depth = infoType.getDeclaredField("\u052b")
    init { check(depth.trySetAccessible()) }
}

class AudioSource(loader: ClassLoader) {
    @JvmField val monitor = instance(loader, "com.xuncorp.voxzen.service.PlaybackAudioSourceMonitor")
    @JvmField val flow = monitor.javaClass.getMethod("getState").invoke(monitor)
    fun kind(current: Any) = current.javaClass.simpleName
    @Throws(ReflectiveOperationException::class) fun trackId(current: Any) = current.javaClass.getMethod("getTrackId").invoke(current) as String?
}

object PlaybackState {
    @JvmStatic @Throws(ReflectiveOperationException::class) fun stack(loader: ClassLoader) =
        loader.loadClass("com.xuncorp.voxzen.ui.navigation.Navigator").getMethod("getNavBackStack")
    @JvmStatic fun routeName(route: Any) = route.javaClass.simpleName
    @JvmStatic fun controller(loader: ClassLoader) = instance(loader, CONTROLLER)
    @JvmStatic fun stateValue(loader: ClassLoader) =
        loader.loadClass("kotlinx.coroutines.flow.StateFlow").getMethod("getValue")
    @JvmStatic fun ownership(loader: ClassLoader) =
        getters(instance(loader, "com.xuncorp.voxzen.service.realtime.PlaybackOwnership"), mapOf("role" to "getCurrentRole"))
}

class ScalarBindings(val target: Any, val bindings: Map<String, Method>)

private fun getters(target: Any, names: Map<String, String>): ScalarBindings {
    val bindings = names.mapNotNull { (key, name) ->
        try { key to target.javaClass.getMethod(name) } catch (_: NoSuchMethodException) { null }
    }.toMap()
    if (bindings.isEmpty()) throw NoSuchMethodException(target.javaClass.name)
    return ScalarBindings(target, bindings)
}
