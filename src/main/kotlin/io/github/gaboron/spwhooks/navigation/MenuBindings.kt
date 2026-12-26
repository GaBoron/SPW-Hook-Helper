package io.github.gaboron.spwhooks.navigation

import io.github.gaboron.spwhooks.SpwHooks
import kotlinx.coroutines.flow.StateFlow
import java.lang.reflect.Method

open class MenuBindings(loader: ClassLoader, playerState: Method) {
    protected val monitor = Class.forName("com.xuncorp.voxzen.service.PlaybackMonitor", false, loader)
    protected val currentMedia = monitor.getMethod("getMediaItem")
    protected val controller = SpwHooks(loader).resolve(SpwHooks.PLAYBACK)
    protected val service = controller.getMethod("getService\$Voxzen_composeApp")
    protected val lyricsContent = service.returnType.getMethod("getLyricsContent\$Voxzen_composeApp")
    protected val media by lazy { currentMedia.invoke(monitor.getField("INSTANCE").get(null)) as StateFlow<*> }
    protected val playbackState by lazy { playerState.invoke(null) as StateFlow<*> }
    protected val lyrics by lazy {
        val playbackService = service.invoke(controller.getField("INSTANCE").get(null))
        lyricsContent.invoke(playbackService) as StateFlow<*>
    }
}

class TrackFields(builder: Method) {
    private val track = builder.parameterTypes.first()
    val album = track.getMethod("getAlbum")
    val albumArtist = track.getMethod("getAlbumArtist")
}
