package io.github.gaboron.spwhooks.queue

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
    protected val serviceGetter = controllerType.getMethod("getService\$Voxzen_composeApp")
    protected val remove = serviceGetter.returnType.getMethod("removeQueueEntries\$Voxzen_composeApp",
        List::class.java, Continuation::class.java)
    protected val select = controllerType.getMethod("selectQueueEntry\$Voxzen_composeApp",
        String::class.java, Continuation::class.java)
    protected val move = controllerType.getMethod("moveQueueEntryBefore\$Voxzen_composeApp",
        String::class.java, String::class.java, Continuation::class.java)
    protected val clear = controllerType.getMethod("clearPlaybackQueueAndAwait\$Voxzen_composeApp", Continuation::class.java)
}
