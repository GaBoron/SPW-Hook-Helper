package io.github.gaboron.spwhooks.playback

import io.github.gaboron.spwhooks.Members
import io.github.gaboron.spwhooks.ModelFields

open class TogetherBindings(private val loader: ClassLoader) {
    private fun service(name: String) = Class.forName("com.xuncorp.voxzen.service.$name", false, loader)

    protected val ownership = service("realtime.PlaybackOwnership")
    protected val owner = ownership.getField("INSTANCE").get(null)
    protected val role = ownership.getMethod("getCurrentRole")
    protected val live = service("realtime.DesktopLivePlayback")
    protected val companion = live.getField("Companion").get(null)
    protected val session = companion.javaClass.getMethod("getCurrent")
    protected val trackFor = live.getMethod("trackFor", String::class.java)
    protected val track = trackFor.returnType
    protected val title = track.getMethod("getTitle")
    protected val artist = track.getMethod("getArtist")
    protected val album = track.getMethod("getAlbum")
    protected val albumArtist = track.getMethod("getAlbumArtist")
    protected val duration = track.getMethod("getDuration")
    protected val lyrics = track.getMethod("getLyrics")
    protected val cover = track.getMethod("getCover")

    protected val monitor = service("PlaybackMonitor")
    protected val instance = monitor.getField("INSTANCE").get(null)
    protected val playback = Members.internal(monitor, "getCurrentRemotePlayback", loader.loadClass(monitor.name + "\$RemotePlayback"))
    protected val media = playback.returnType.getMethod("getMediaItem")
    protected val progress = playback.returnType.getMethod("getProgress")
    protected val playing = playback.returnType.getMethod("isPlaying")
    protected val buffering = playback.returnType.getMethod("isBuffering")
    protected val speed = playback.returnType.getMethod("getSpeed")
    protected val id = ModelFields.getter(media.returnType, "id", String::class.java)
    protected val position = ModelFields.getter(progress.returnType, "position", Long::class.java)

    fun listening() = (role.invoke(owner) as? Enum<*>)?.name == "SteamListener"

    protected fun mediaId(state: Any): String? = media.invoke(state)?.let { id.invoke(it) as String }

    protected fun currentId(): String? = playback.invoke(instance)?.let(::mediaId)
}
