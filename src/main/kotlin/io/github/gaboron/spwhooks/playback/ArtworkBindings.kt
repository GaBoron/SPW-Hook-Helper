package io.github.gaboron.spwhooks.playback

import kotlinx.coroutines.flow.MutableSharedFlow
import org.jetbrains.skia.Bitmap
import java.lang.reflect.Modifier

open class ArtworkBindings(loader: ClassLoader) {
    protected val type = loader.loadClass("com.xuncorp.voxzen.service.PlaybackMonitorKt")
    private val monitorType = loader.loadClass("com.xuncorp.voxzen.service.PlaybackMonitor")
    private val ownerType = loader.loadClass("com.xuncorp.voxzen.image.RefCountedImageBitmap")
    val update = type.declaredMethods.single {
        it.name == "updateImageBitmap" && Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE &&
            it.parameterTypes.take(3) == listOf(monitorType, ownerType, String::class.java) &&
            (it.parameterCount == 3 || it.parameterCount == 4 && it.parameterTypes.last() == Boolean::class.java)
    }
    private val contentType = loader.loadClass("com.xuncorp.voxzen.service.PlaybackCoverContent")
    private val content = contentType.constructors.single {
        it.parameterTypes.take(2) == listOf(String::class.java, ownerType) &&
            (it.parameterCount == 2 || it.parameterCount == 3 && it.parameterTypes.last() == Any::class.java)
    }
    private val resized = if (update.parameterCount == 4)
        contentType.getMethod("resized", String::class.java, ownerType).also { check(it.returnType == contentType) }
    else null
    protected val getBitmap = contentType.getMethod("getBitmap")
    protected val constructor = ownerType.getConstructor(Bitmap::class.java)
    protected val acquire = ownerType.getMethod("acquire")
    protected val flow = type.declaredFields.single { it.type == MutableSharedFlow::class.java }.let {
        check(it.trySetAccessible())
        @Suppress("UNCHECKED_CAST")
        it.get(null) as MutableSharedFlow<Any?>
    }

    protected fun cover(id: Any?, bitmap: Any?): Any =
        if (content.parameterCount == 2) content.newInstance(id, bitmap)
        else content.newInstance(id, bitmap, Any())

    protected fun localUpdate(previous: Any?, args: Array<out Any?>): Any =
        if (args.getOrNull(3) == true && previous != null)
            checkNotNull(resized).invoke(previous, args[2], args[1])
        else cover(args[2], args[1])
}
