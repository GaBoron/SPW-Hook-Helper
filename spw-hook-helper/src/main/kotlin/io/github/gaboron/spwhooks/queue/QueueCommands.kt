package io.github.gaboron.spwhooks.queue

import io.github.gaboron.spwhooks.Members
import io.github.gaboron.spwhooks.SpwHooks
import kotlin.coroutines.Continuation
import kotlinx.coroutines.flow.StateFlow

open class QueueCommands(loader: ClassLoader) {
    protected val hooks = SpwHooks(loader)
    protected val controllerType = hooks.resolve(SpwHooks.PLAYBACK)
    protected val controller by lazy { controllerType.getField("INSTANCE").get(null) }
    protected val queueState = hooks.resolve(SpwHooks.QUEUE_FLOW)
    protected val states by lazy { queueState.invoke(controller) as StateFlow<*> }
    protected val layout = hooks.resolve(SpwHooks.QUEUE)
    protected val item = layout.media()
    protected val entryId = hooks.resolve(SpwHooks.ENTRY_KEY)
    protected val title = hooks.resolve(SpwHooks.TITLE)
    protected val artist = hooks.resolve(SpwHooks.ARTIST)
    protected val serviceGetter = Members.internal(controllerType, "getService", loader.loadClass(SpwHooks.SERVICE))
    protected val remove = Members.internal(serviceGetter.returnType, "removeQueueEntries", Any::class.java,
        List::class.java, Continuation::class.java)
    protected val select = Members.internal(controllerType, "selectQueueEntry", Any::class.java,
        String::class.java, Continuation::class.java)
    protected val move = Members.internal(controllerType, "moveQueueEntryBefore", Any::class.java,
        String::class.java, String::class.java, Continuation::class.java)
    protected val clear = Members.internal(controllerType, "clearPlaybackQueueAndAwait", Any::class.java, Continuation::class.java)
}
