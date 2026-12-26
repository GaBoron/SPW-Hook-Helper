package io.github.gaboron.spwhooks.playback

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.lang.reflect.Modifier
import kotlinx.coroutines.CompletableDeferred

enum class SessionAction(val member: String) {
    getMediaProperties("getMediaProperties"),
    getPlayingState("getPlayingState"),
    getParameters("getParameters"),
    setMediaProperties("setMediaProperties"),
    setPlayingState("setPlayingState"),
    setTimelineProperties("setTimelineProperties"),
    setPosition("setPosition"),
    updateDisplay("updateDisplay"),
    setParameters("setParameters"),
    updateParameters("updateParameters"),
    updateMediaProperties("updateMediaProperties")
}

open class SessionBindings(loader: ClassLoader) {
    protected val type = MediaSession.manager(loader)
    protected val executor = type.declaredFields.single { it.type == ExecutorService::class.java }.let {
        check(it.trySetAccessible())
        it.get(null) as ExecutorService
    }
    protected val reference = type.declaredFields.single { it.type == AtomicReference::class.java }.let {
        check(it.trySetAccessible())
        it.get(null) as AtomicReference<*>
    }
    protected val audioType = type.declaredMethods.single { it.name == SessionAction.updateMediaProperties.member }.parameterTypes.first()
    protected val mediaPublisher = type.declaredMethods.single { method ->
        Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
            method.parameterTypes.contentEquals(arrayOf(CompletableDeferred::class.java, audioType))
    }
    protected val methods = listOf(SessionAction.setPlayingState, SessionAction.setTimelineProperties, SessionAction.setPosition, SessionAction.updateParameters)
        .associateWith { name -> type.declaredMethods.single { it.name == name.member } } +
        (SessionAction.updateMediaProperties to mediaPublisher)
    protected val audioConstructor = audioType.getConstructor(String::class.java, Array<String>::class.java,
        String::class.java, Array<String>::class.java, Array<String>::class.java,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, File::class.java)
    protected val timelineConstructor = methods.getValue(SessionAction.setTimelineProperties).parameterTypes.single()
        .getConstructor(*Array(4) { Long::class.javaObjectType })
    protected val states = methods.getValue(SessionAction.setPlayingState).parameterTypes.single().enumConstants
        .associateBy { (it as Enum<*>).name }
    private val calls = java.util.concurrent.ConcurrentHashMap<Pair<Class<*>, SessionAction>, java.lang.reflect.Method>()

    protected fun invoke(receiver: Any, action: SessionAction, vararg arguments: Any?): Any? {
        val method = calls.computeIfAbsent(receiver.javaClass to action) { (owner, key) ->
            owner.methods.single { it.name == key.member && it.parameterCount == arguments.size }
        }
        return method.invoke(receiver, *arguments)
    }
}
