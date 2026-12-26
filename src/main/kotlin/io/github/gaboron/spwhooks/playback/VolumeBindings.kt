package io.github.gaboron.spwhooks.playback

import io.github.gaboron.spwhooks.SpwHooks
import java.lang.reflect.Method

data class VolumeBindings(val config: Any, val read: Method, val update: Method,
                           val controller: Any, val change: Method, val storage: Any, val save: Method) {
    companion object {
        fun resolve(loader: ClassLoader): VolumeBindings {
            val config = Class.forName("com.xuncorp.voxzen.util.AppConfig", false, loader)
            val hooks = SpwHooks(loader)
            val controller = hooks.resolve(SpwHooks.PLAYBACK)
            val storage = Class.forName("com.xuncorp.voxzen.util.Spkv", false, loader)
            val floatType = Float::class.javaPrimitiveType!!
            val read = config.getMethod("getVolume")
            val update = config.getMethod("updateVolume", floatType)
            val change = hooks.resolve(SpwHooks.CHANGE_VOLUME)
            val save = storage.getMethod("encode", String::class.java, floatType)
            check(read.returnType == floatType && listOf(update, change, save).all { it.returnType == Void.TYPE }) {
                "SPW 音量接口签名不兼容"
            }
            return VolumeBindings(config.getField("INSTANCE").get(null), read, update,
                controller.getField("INSTANCE").get(null), change, storage.getField("INSTANCE").get(null), save)
        }
    }
}
