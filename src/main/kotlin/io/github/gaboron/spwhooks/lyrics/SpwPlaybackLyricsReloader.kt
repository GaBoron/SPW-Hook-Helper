package io.github.gaboron.spwhooks.lyrics

import io.github.gaboron.spwhooks.SpwHooks
import com.xuncorp.spw.workshop.api.WorkshopApi
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class SpwPlaybackLyricsReloader(
    private val roots: () -> List<Any> = {
        runCatching { listOf(WorkshopApi.instance, WorkshopApi.playback) }.getOrDefault(emptyList())
    },
    private val currentMediaId: () -> String? = { WorkshopApi.playback.getCurrentMediaItem()?.id },
) {
    @Volatile private var cached: PreparedInvocation? = null

    fun reload(): Boolean {
        val mediaId = runCatching(currentMediaId).getOrNull()?.takeIf(String::isNotBlank) ?: return false
        cached?.let {
            if (invokeReload(it, mediaId)) return true
            cached = null
        }
        val service = controllerService() ?: ObjectGraphProbe.find(
            roots = roots(),
            maxDepth = 5,
            matches = { it.javaClass.name == PLAYBACK_SERVICE },
            mayTraverse = { type ->
                type.name == PLAYBACK_SERVICE || type.name.startsWith("com.xuncorp.voxzen") ||
                    type.name.startsWith("com.xuncorp.spw")
            },
        ) ?: return false
        val loader = runCatching {
            val field = generateSequence(service.javaClass) { it.superclass }
                .flatMap { it.declaredFields.asSequence() }
                .singleOrNull { !Modifier.isStatic(it.modifiers) && it.type.name == LYRICS_LOADER }
                ?: return@runCatching null
            field.trySetAccessible()
            field.get(service)
        }.getOrNull() ?: return false
        val prepared = runCatching {
            val target = LyricsReloadTarget(loader.javaClass)
            PreparedInvocation(loader, target.reload, checkNotNull(target.lock.get(loader)), target.generation)
        }.getOrNull() ?: return false
        cached = prepared
        return invokeReload(prepared, mediaId)
    }

    private fun controllerService(): Any? = runCatching {
        SpwHooks(WorkshopApi::class.java.classLoader).resolve(SpwHooks.SERVICE_FIELD).get(null)
    }.getOrNull()

    // The host silently ignores reloads before its first onLoaded or after release. Observe its
    // generation under the same lock so a no-op cannot be reported as a successful refresh.
    private fun invokeReload(prepared: PreparedInvocation, mediaId: String): Boolean = runCatching {
        synchronized(prepared.lock) {
            val before = prepared.generation.getLong(prepared.loader)
            prepared.method.invoke(prepared.loader, mediaId)
            prepared.generation.getLong(prepared.loader) != before
        }
    }.getOrDefault(false)

    private data class PreparedInvocation(val loader: Any, val method: Method, val lock: Any, val generation: Field)

    companion object {
        private const val PLAYBACK_SERVICE = SpwHooks.SERVICE
        private const val LYRICS_LOADER = "com.xuncorp.voxzen.service.PlaybackLyricsLoader"
    }
}
