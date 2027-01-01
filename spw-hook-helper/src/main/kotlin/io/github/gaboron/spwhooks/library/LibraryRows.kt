package io.github.gaboron.spwhooks.library

import io.github.gaboron.spwhooks.HostSymbols
import io.github.gaboron.spwhooks.HostSymbols.Role
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation

private const val TRACK = "com.xuncorp.voxzen.data.entity.Track"
private const val PLAYLIST = "com.xuncorp.voxzen.data.entity.Playlist"

class TrackRows(private val loader: ClassLoader) {
    private fun type(name: String) = loader.loadClass(name)
    private val repository = HostSymbols.original(loader, Role.TRACK)
    private val companionType = repository.declaredFields.single {
        Modifier.isStatic(it.modifiers) && HostSymbols.hasType(it.type, "Lcom/xuncorp/voxzen/data/repo/TrackRepo\$Companion;")
    }.type
    val repo = companionType.declaredMethods.single {
        Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == repository
    }.invoke(null)
    val method = repository.declaredMethods.single {
        Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) && it.returnType == Any::class.java &&
            it.parameterTypes.singleOrNull() == Continuation::class.java
    }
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
    val repository = HostSymbols.original(loader, Role.PLAYLIST)
    val lazyRepo = repository.declaredMethods.single {
        Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers) &&
            it.returnType == Lazy::class.java && it.parameterCount == 0
    }.invoke(null) as Lazy<*>
    val repo = repository.cast(checkNotNull(lazyRepo.value))
    private fun stream(result: String, vararg parameters: Class<*>) = repository.declaredMethods.single {
        Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) &&
            it.parameterTypes.contentEquals(parameters) && it.genericReturnType.typeName == "kotlinx.coroutines.flow.Flow<$result>"
    }
    val flow = stream("java.util.List<$PLAYLIST>")
    val membership = stream("com.xuncorp.voxzen.data.entity.PlaylistWithOrderedTracks", String::class.java)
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
