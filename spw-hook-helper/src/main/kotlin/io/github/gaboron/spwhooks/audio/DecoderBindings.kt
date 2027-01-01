package io.github.gaboron.spwhooks.audio

import io.github.gaboron.spwhooks.SpwHooks
import io.github.gaboron.spwhooks.AudioHooks

open class CurrentSource(loader: ClassLoader) {
    protected val hooks = SpwHooks(loader)
    protected val service = hooks.resolve(SpwHooks.SERVICE_FIELD)
    protected val serviceType = service.type
    protected val playerType = Class.forName("com.xuncorp.pisces.PiscesPlayer", false, loader)
    protected val player = serviceType.getMethod("getPlayer").also { require(it.returnType == playerType) }
    protected val itemType = Class.forName(SpwHooks.MEDIA, false, loader)
    protected val item = playerType.methods.single { it.parameterCount == 0 && it.returnType == itemType }
    protected val path = hooks.resolve(SpwHooks.MEDIA_PATH)
}

open class DecoderBindings(loader: ClassLoader) {
    protected val bassType = Class.forName("com.moriafly.bass.BASS", false, loader)
    protected val libraryType = Class.forName("com.moriafly.bass.BASSLibrary", false, loader)
    protected val companion = libraryType.getField("Companion").get(null)
    protected val library = companion.javaClass.methods.single { it.parameterCount == 0 && it.returnType == libraryType }
        .invoke(companion)
    protected val create = SpwHooks(loader).resolve(AudioHooks.FILE_STREAM)
    protected val free = libraryType.getMethod("BASS_ChannelFree", Int::class.javaPrimitiveType)
    protected val secondsToBytes = libraryType.getMethod("BASS_ChannelSeconds2Bytes", Int::class.javaPrimitiveType, Double::class.javaPrimitiveType)
    protected val seek = libraryType.getMethod("BASS_ChannelSetPosition", Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    protected val pointerType = Class.forName("com.sun.jna.Pointer", false, loader)
    protected val data = libraryType.getMethod("BASS_ChannelGetData", Int::class.javaPrimitiveType, pointerType, Int::class.javaPrimitiveType)
    protected val infoType = Class.forName("${bassType.name}\$BASS_CHANNELINFO", false, loader)
    protected val info = libraryType.getMethod("BASS_ChannelGetInfo", Int::class.javaPrimitiveType, infoType)
    protected val frequency = infoType.getField("freq")
    protected val channelCount = infoType.getField("chans")
    protected val memoryType = Class.forName("com.sun.jna.Memory", false, loader)
    protected val storage = lazy { memoryType.getConstructor(Long::class.javaPrimitiveType).newInstance(16384L * 4) }
    protected val floats = memoryType.getMethod("getFloatArray", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    protected val copyFloats = memoryType.getMethod("read", Long::class.javaPrimitiveType, FloatArray::class.java,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
    protected val infoConstructor = infoType.getConstructor()
    protected val closeMemory = memoryType.getMethod("close")
}
