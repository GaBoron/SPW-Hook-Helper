package io.github.gaboron.spwhooks.queue

import io.github.gaboron.spwhooks.SpwHooks
import java.lang.reflect.Method

open class PlaybackModes(loader: ClassLoader) {
    protected val hooks = SpwHooks(loader)
    protected val controllerType = hooks.resolve(SpwHooks.PLAYBACK)
    protected val controller = controllerType.getField("INSTANCE").get(null)
    protected val queue = hooks.resolve(SpwHooks.QUEUE_FLOW)
    protected val value = loader.loadClass("kotlinx.coroutines.flow.StateFlow").getMethod("getValue")
    protected val change = hooks.resolve(SpwHooks.CHANGE_MODE)
    protected val modeType = change.parameterTypes.single()
    protected val modes = modeType.enumConstants.associateBy { (it as Enum<*>).name }
    private var mode: Method? = null

    protected fun modeName(state: Any): String {
        // SPW can rename the queue state and enum. The setter and getter still share the enum type.
        val getter = mode?.takeIf { it.declaringClass.isInstance(state) } ?: state.javaClass.methods.single {
            it.parameterCount == 0 && it.returnType == modeType
        }.also { mode = it }
        return (getter.invoke(state) as Enum<*>).name
    }
}
