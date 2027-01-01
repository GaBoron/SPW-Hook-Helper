package io.github.gaboron.spwhooks.playback

import io.github.gaboron.spwhooks.SpwHooks
import java.lang.reflect.ParameterizedType

open class PlayerControls(loader: ClassLoader) {
    protected val hooks = SpwHooks(loader)
    protected val controllerType = hooks.resolve(SpwHooks.PLAYBACK)
    protected val configType = Class.forName("com.xuncorp.voxzen.util.AppConfig", false, loader)
    protected val controller by lazy { controllerType.getField("INSTANCE").get(null) }
    protected val config by lazy { configType.getField("INSTANCE").get(null) }
    protected val getVolume = configType.getMethod("getVolume")
    protected val getAutoHidePointer = runCatching {
        configType.getMethod("getAutoHideMousePointerOnPlaybackScreen")
    }.getOrNull()
    protected val updateVolume = configType.getMethod("updateVolume", Float::class.javaPrimitiveType)
    protected val changeVolume = hooks.resolve(SpwHooks.CHANGE_VOLUME)
    protected val getSpeed = runCatching { hooks.resolve(SpwHooks.SPEED) }.getOrNull()
    protected val getQueue = hooks.resolve(SpwHooks.QUEUE_FLOW)
    protected val changeMode = hooks.resolve(SpwHooks.CHANGE_MODE)
    protected val modeType = changeMode.parameterTypes.single()
    protected val queueType = (getQueue.genericReturnType as ParameterizedType)
        .actualTypeArguments.single().let { (it as ParameterizedType).rawType as Class<*> }
    protected val playerState = controllerType.getMethod("getPlayerState")
    protected val modeGetter = queueType.methods
        .single { it.parameterCount == 0 && it.returnType == modeType }
    init {
        require(modeType.enumConstants.map { (it as Enum<*>).name }.toSet() == setOf("CircleEnd", "Circle", "RepeatOne", "Random")) {
            "宿主播放模式已改变"
        }
    }
}
