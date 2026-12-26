package io.github.gaboron.spwhooks.audio

import io.github.gaboron.spwhooks.SpwHooks
import androidx.compose.runtime.snapshotFlow
import com.xuncorp.spw.workshop.api.WorkshopApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.lang.reflect.ParameterizedType

class PlayerVolume(loader: ClassLoader = WorkshopApi::class.java.classLoader) {
    private val monitor = loader.loadClass("com.xuncorp.voxzen.service.PlaybackMonitor")
    private val source = monitor.getField("INSTANCE").get(null)
    private val outputs = monitor.getMethod("getOutputDevices")
    private val devices = outputs.invoke(source) as StateFlow<*>
    private val remote = monitor.methods.single { it.name.substringBefore('$') == "getRemotePlaybackState" }
        .invoke(source) as StateFlow<*>

    // SPW renames the members of Device(id, name, deviceName, enabled, default, input, flags).
    // The default flag has no public getter. Identify both fields by their constructor values.
    private val list = (outputs.genericReturnType as ParameterizedType).actualTypeArguments.single() as ParameterizedType
    private val type = list.actualTypeArguments.single() as Class<*>
    private val sample = type.constructors.single().newInstance("id", "", "", false, true, false, 0)
    private fun field(kind: Class<*>, value: Any) = type.declaredFields.single {
        it.type == kind && it.trySetAccessible() && it.get(sample) == value
    }
    private val id = field(String::class.java, "id")
    private val isDefault = field(Boolean::class.java, true)

    private val config = loader.loadClass("com.xuncorp.voxzen.util.AppConfig")
    private val settings = config.getField("INSTANCE").get(null)
    private val selected = config.getMethod("getAudioOutputDeviceId")
    private val read = config.getMethod("getVolume")
    private val update = config.getMethod("updateVolume", Float::class.java)
    private val controller = loader.loadClass(SpwHooks.CONTROLLER)
    // Reading the singleton before devices are ready would start SPW's playback service.
    private val player by lazy { controller.getField("INSTANCE").get(null) }
    private val current = controller.getMethod("getCurrentDeviceId")
    private val change = SpwHooks(loader).resolve(SpwHooks.CHANGE_VOLUME)
    private val store = loader.loadClass("com.xuncorp.voxzen.util.Spkv")
    private val encode = store.getMethod("encode", String::class.java, Float::class.java)

    val volume get() = read.invoke(settings) as Float
    val changes = merge(
        devices,
        remote.map { it != null }.distinctUntilChanged(),
        snapshotFlow { selected.invoke(settings) to volume }
    )

    fun deviceId(): String? {
        if (remote.value != null) return null
        val selection = selected.invoke(settings) as String
        // The monitor publishes only usable outputs plus the follow-system entry.
        val device = (devices.value as List<*>).singleOrNull {
            if (selection == FOLLOW_SYSTEM) isDefault.getBoolean(it) else id.get(it) == selection
        } ?: return null
        return (id.get(device) as String).takeIf { it.isNotBlank() && it != FOLLOW_SYSTEM }
    }

    fun isCurrent(deviceId: String): Boolean {
        val active = current.invoke(player)
        return active == deviceId || (active == FOLLOW_SYSTEM && selected.invoke(settings) == FOLLOW_SYSTEM)
    }

    fun restore(volume: Float) {
        // As with SPW's volume shortcut, keep the slider, engine and startup value in sync.
        update.invoke(settings, volume)
        change.invoke(player, volume)
        encode.invoke(store.getField("INSTANCE").get(null), "volume", volume)
    }

    private companion object {
        const val FOLLOW_SYSTEM = "follow_system"
    }
}
