package io.github.gaboron.spwhooks.library

import kotlin.coroutines.Continuation

private const val TRACK = "com.xuncorp.voxzen.data.entity.Track"
private const val TRACK_REPOSITORY = "androidx.compose.ui.\u056a"
private const val PLAYLIST = "com.xuncorp.voxzen.data.entity.Playlist"
private const val PLAYLIST_REPOSITORY = "androidx.compose.ui.\u0b88"
private const val OBFUSCATED_FIRST = "\u037f"

class TrackRows(private val loader: ClassLoader) {
    private fun type(name: String) = loader.loadClass(name)
    val repo = type("${TRACK_REPOSITORY}\$${OBFUSCATED_FIRST}").getMethod(OBFUSCATED_FIRST).invoke(null)
    val method = repo.javaClass.getMethod(OBFUSCATED_FIRST, Continuation::class.java)
    val model = type(TRACK)
    val id = model.getMethod("getId")
    val gain = model.getMethod("getReplayGain")
    val gainFields = mapOf(
        "replayGainTrackDb" to "getTrackGain", "replayGainAlbumDb" to "getAlbumGain",
        "replayGainTrackPeak" to "getTrackPeak", "replayGainAlbumPeak" to "getAlbumPeak")
        .mapValues { gain.returnType.getMethod(it.value) }
    val scalars = mapOf(
        "librarySampleRateHz" to "getSampleRate", "libraryBitrateRaw" to "getBitrate",
        "libraryBitsPerSample" to "getBitsPerSample", "fileSizeBytes" to "getSize",
        "libraryAddedTime" to "getAddedTime", "libraryModifiedTime" to "getModifiedTime"
    ).mapValues { model.getMethod(it.value) }
    val hash = model.getMethod("getAudioHash")
}

class PlaylistRows(private val loader: ClassLoader) {
    private fun type(name: String) = loader.loadClass(name)
    val repository = type(PLAYLIST_REPOSITORY)
    val lazyRepo = repository.getMethod("\u0528").invoke(null) as Lazy<*>
    val repo = lazyRepo.value ?: error("Playlist repository unavailable")
    val flow = repository.getMethod(OBFUSCATED_FIRST)
    val membership = repository.getMethod("\u0528", String::class.java)
    val model = type(PLAYLIST)
    val id = model.getMethod("getId")
    val title = model.getMethod("getTitle")
    val description = model.getMethod("getDescription")
    val created = model.getMethod("getCreatedTime")
    val sort = model.getMethod("getTrackSort")
    val descending = model.getMethod("getTrackSortDescending")
    val rows = type("com.xuncorp.voxzen.data.entity.PlaylistWithOrderedTracks").getMethod("getTracks")
    val member = type("com.xuncorp.voxzen.data.entity.TrackInPlaylist")
    val item = member.getMethod("getTrack")
    val itemId = item.returnType.getMethod("getId")
}
