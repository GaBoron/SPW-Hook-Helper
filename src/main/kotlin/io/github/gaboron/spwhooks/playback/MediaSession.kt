package io.github.gaboron.spwhooks.playback

object MediaSession {
    fun metadata(manager: Class<*>) = manager.declaredMethods.single {
        it.name.substringBefore('$') == "updateMediaProperties" && it.returnType == Void.TYPE
    }

    fun manager(loader: ClassLoader) = loader.loadClass("com.xuncorp.voxzen.service.JmtcManager")
}

open class MediaDisplay(manager: Class<*>) {
    protected val instance = manager.getField("INSTANCE").get(null)
    protected val submit = manager.getDeclaredMethod("submitTask", Function1::class.java).apply {
        check(trySetAccessible())
    }
    protected val adapterType = manager.classLoader.loadClass("io.github.selemba1000.windows.SMTCAdapter")
    protected val title = adapterType.getMethod("getMusicTitle")
    protected val artist = adapterType.getMethod("getMusicArtist")
    protected val albumArtist = adapterType.getMethod("getMusicAlbumArtist")
    protected val setTitle = adapterType.getMethod("setMusicTitle", manager.classLoader.loadClass("com.sun.jna.WString"))
    protected val setArtist = adapterType.getMethod("setMusicArtist", manager.classLoader.loadClass("com.sun.jna.WString"))
    protected val setAlbumArtist = adapterType.getMethod("setMusicAlbumArtist", manager.classLoader.loadClass("com.sun.jna.WString"))
    protected val update = adapterType.getMethod("update")
    private var adapterField: java.lang.reflect.Field? = null
    protected fun adapter(session: Any): Any {
        val field = adapterField ?: session.javaClass.declaredFields.single { it.type == adapterType }.also {
            check(it.trySetAccessible())
            adapterField = it
        }
        return field.get(session)
    }
}
