package io.github.gaboron.spwhooks.library

import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.CodeElement
import java.lang.classfile.MethodModel
import java.lang.classfile.Opcode
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.classfile.instruction.TypeCheckInstruction
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.JarURLConnection

/**
 * A resolved library search filter coroutine method in SPW.
 *
 * Calling [prefilter] before [method] executes lets a hook filter the input items with a custom
 * matcher (for example, pinyin matching) and temporarily clear the query field when matches exist,
 * preserving SPW's native sorting, grouping, and empty-search state.
 */
class SearchFilterPoint internal constructor(
    val method: Method,
    val kind: Kind,
    private val itemsField: Field,
    private val queryField: Field,
    private val filterItems: (items: Any, query: String, matches: (text: String, query: String) -> Boolean) -> Any?,
) {
    enum class Kind {
        TRACK_LIST,
        ARTIST_LIST,
        ALBUM_LIST,
        PLAYLIST_TRACKS,
        ARTIST_TRACKS_PAIR,
    }

    class Restoration internal constructor(
        private val instance: Any,
        private val itemsField: Field,
        private val queryField: Field,
        private val originalItems: Any?,
        private val originalQuery: Any?,
    ) {
        fun restore() {
            itemsField.set(instance, originalItems)
            queryField.set(instance, originalQuery)
        }
    }

    /**
     * Pre-filters items captured on [instance] if the query is non-blank and [shouldPrefilter]
     * returns true. When at least one item matches, replaces the captured items with the filtered
     * subset, clears the captured query to an empty string, and returns a [Restoration] to undo
     * both field mutations after [method] returns. When no item matches, leaves [instance]
     * untouched so SPW renders its native search-empty state.
     */
    fun prefilter(
        instance: Any,
        shouldPrefilter: (query: String) -> Boolean,
        matches: (text: String, query: String) -> Boolean,
    ): Restoration? {
        val rawQuery = queryField.get(instance) as? CharSequence ?: return null
        val query = rawQuery.toString()
        if (query.isBlank() || !shouldPrefilter(query)) return null
        val originalItems = itemsField.get(instance) ?: return null
        val filtered = filterItems(originalItems, query, matches) ?: return null
        itemsField.set(instance, filtered)
        queryField.set(instance, "")
        return Restoration(instance, itemsField, queryField, originalItems, rawQuery)
    }
}

class LibrarySearchTargets private constructor(
    val points: List<SearchFilterPoint>,
) {
    companion object {
        private const val TEXT_FIELD_STATE_DESC = "Landroidx/compose/foundation/text/input/TextFieldState;"
        private const val STRINGS_KT = "kotlin/text/StringsKt"
        private const val CONTAINS_DESC = "(Ljava/lang/CharSequence;Ljava/lang/CharSequence;Z)Z"
        private const val IS_BLANK_DESC = "(Ljava/lang/CharSequence;)Z"
        private const val TRACK_INTERNAL = "com/xuncorp/voxzen/data/entity/Track"
        private const val ARTIST_INTERNAL = "com/xuncorp/voxzen/data/entity/Artist"
        private const val ALBUM_INTERNAL = "com/xuncorp/voxzen/data/entity/Album"
        private const val PLAYLIST_TRACKS_INTERNAL = "com/xuncorp/voxzen/data/entity/PlaylistWithOrderedTracks"
        private const val TRACK_IN_PLAYLIST_INTERNAL = "com/xuncorp/voxzen/data/entity/TrackInPlaylist"
        private const val ARTIST_WITH_TRACKS_INTERNAL = "com/xuncorp/voxzen/data/entity/ArtistWithTracks"

        fun resolve(host: Class<*>): LibrarySearchTargets {
            val loader = host.classLoader
            val resource = checkNotNull(host.getResource("/" + host.name.replace('.', '/') + ".class")) {
                "无法定位 SPW 宿主归档"
            }
            val connection = resource.openConnection() as JarURLConnection
            connection.useCaches = false

            val parser = ClassFile.of()
            val searchVmOwners = LinkedHashSet<String>()
            val candidateInners = ArrayList<ClassModel>()

            connection.jarFile.use { jar ->
                val entries = jar.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (!name.endsWith(".class")) continue
                    if (!name.startsWith("com/xuncorp/") && !name.startsWith("androidx/compose/ui/")) continue
                    val bytes = jar.getInputStream(entry).use { it.readBytes() }
                    val latin1 = bytes.toString(Charsets.ISO_8859_1)
                    val maybeVm = "TextFieldState" in latin1 && '$' !in name
                    val maybeFilter = '$' in name && "invokeSuspend" in latin1 &&
                        STRINGS_KT in latin1 && "com/xuncorp/voxzen/data/entity/" in latin1
                    if (!maybeVm && !maybeFilter) continue
                    val cm = parser.parse(bytes)
                    if (maybeVm && isSearchViewModel(cm)) {
                        searchVmOwners += cm.thisClass().asInternalName()
                    }
                    if (maybeFilter) {
                        candidateInners += cm
                    }
                }
            }

            val entities = EntityAccessors(loader)
            val points = candidateInners
                .filter { cm ->
                    val name = cm.thisClass().asInternalName()
                    val root = name.substringBefore('$')
                    root in searchVmOwners
                }
                .mapNotNull { cm -> parseFilterPoint(cm, loader, entities) }
                .sortedBy { it.method.declaringClass.name }

            val kinds = points.mapTo(HashSet()) { it.kind }
            check(
                SearchFilterPoint.Kind.TRACK_LIST in kinds &&
                    SearchFilterPoint.Kind.ARTIST_LIST in kinds &&
                    SearchFilterPoint.Kind.ALBUM_LIST in kinds
            ) {
                "无法完整定位 SPW 曲库搜索过滤点位 (已找到 ${points.size} 个: $kinds)"
            }

            return LibrarySearchTargets(points)
        }

        private fun isSearchViewModel(cm: ClassModel): Boolean {
            val superName = cm.superclass().map { it.asInternalName() }.orElse("")
            if (superName.isEmpty() || superName == "java/lang/Object") return false
            return cm.fields().any { it.fieldType().stringValue() == TEXT_FIELD_STATE_DESC }
        }

        private fun parseFilterPoint(
            cm: ClassModel,
            loader: ClassLoader,
            entities: EntityAccessors,
        ): SearchFilterPoint? {
            val invokeSuspend = cm.methods().singleOrNull {
                it.methodName().equalsString("invokeSuspend") &&
                    it.methodType().equalsString("(Ljava/lang/Object;)Ljava/lang/Object;")
            } ?: return null
            val elements = invokeSuspend.code().orElse(null)?.toList() ?: return null
            val calls = elements.filterIsInstance<InvokeInstruction>()
            val hasIsBlank = calls.any {
                it.owner().asInternalName() == STRINGS_KT &&
                    it.name().equalsString("isBlank") &&
                    it.type().equalsString(IS_BLANK_DESC)
            }
            val hasContains = calls.any {
                it.owner().asInternalName() == STRINGS_KT &&
                    it.name().equalsString("contains") &&
                    it.type().equalsString(CONTAINS_DESC)
            }
            if (!hasIsBlank || !hasContains) return null

            val ownerInternal = cm.thisClass().asInternalName()
            val fieldTypes = extractCastFieldTypes(elements, ownerInternal)
            val queryFieldName = fieldTypes.entries
                .filter { (_, type) -> type == "java/lang/String" || type == "java/lang/CharSequence" }
                .map { it.key }
                .distinct()
                .singleOrNull()
                ?: error("无法唯一确认搜索词字段: $ownerInternal ($fieldTypes)")

            val cls = loader.loadClass(ownerInternal.replace('/', '.'))
            val method = cls.getDeclaredMethod("invokeSuspend", Any::class.java).apply { isAccessible = true }
            val queryField = cls.getDeclaredField(queryFieldName).apply { isAccessible = true }

            val usesTrack = calls.any { it.owner().asInternalName() == TRACK_INTERNAL }
            val usesArtist = calls.any { it.owner().asInternalName() == ARTIST_INTERNAL }
            val usesAlbum = calls.any { it.owner().asInternalName() == ALBUM_INTERNAL }
            val usesPlaylist = calls.any { it.owner().asInternalName() == PLAYLIST_TRACKS_INTERNAL }
            val usesArtistWithTracks = calls.any { it.owner().asInternalName() == ARTIST_WITH_TRACKS_INTERNAL }

            return when {
                usesPlaylist && usesTrack -> {
                    val itemsFieldName = fieldTypes.entries
                        .filter { (_, type) -> type == PLAYLIST_TRACKS_INTERNAL }
                        .map { it.key }
                        .single()
                    val itemsField = cls.getDeclaredField(itemsFieldName).apply { isAccessible = true }
                    SearchFilterPoint(method, SearchFilterPoint.Kind.PLAYLIST_TRACKS, itemsField, queryField) {
                        items, query, matches ->
                        val tracks = entities.playlistTracks.invoke(items) as List<*>
                        val filtered = tracks.filter { entry ->
                            entry != null && entities.matchesTrack(entities.trackInPlaylistTrack.invoke(entry), query, matches)
                        }
                        if (filtered.isEmpty()) null
                        else entities.playlistCtor.newInstance(entities.playlistPlaylist.invoke(items), filtered)
                    }
                }

                usesArtistWithTracks && usesTrack -> {
                    val itemsFieldName = fieldTypes.entries
                        .filter { (_, type) -> type == "kotlin/Pair" }
                        .map { it.key }
                        .single()
                    val itemsField = cls.getDeclaredField(itemsFieldName).apply { isAccessible = true }
                    val wrapper = resolveWrapper(elements, loader, entities.artistWithTracksClass)
                    val wrapperCtor = wrapper.declaringClass.declaredConstructors.single { ctor ->
                        ctor.parameterCount == 2 &&
                            ctor.parameterTypes[0] == entities.artistWithTracksClass &&
                            ctor.parameterTypes[1] == Long::class.javaPrimitiveType
                    }.apply { isAccessible = true }
                    val countField = wrapper.declaringClass.declaredFields.single {
                        !Modifier.isStatic(it.modifiers) && it.type == Long::class.javaPrimitiveType
                    }.apply { isAccessible = true }
                    SearchFilterPoint(method, SearchFilterPoint.Kind.ARTIST_TRACKS_PAIR, itemsField, queryField) {
                        items, query, matches ->
                        val pair = items as Pair<*, *>
                        val wrapped = pair.first ?: return@SearchFilterPoint null
                        val artistWithTracks = wrapper.invoke(wrapped) ?: return@SearchFilterPoint null
                        val tracks = entities.artistWithTracksTracks.invoke(artistWithTracks) as List<*>
                        val filtered = tracks.filter { track ->
                            track != null && entities.matchesTrack(track, query, matches)
                        }
                        if (filtered.isEmpty()) null
                        else {
                            val newAwt = entities.artistWithTracksCtor.newInstance(
                                entities.artistWithTracksArtist.invoke(artistWithTracks),
                                filtered,
                            )
                            val newWrapped = wrapperCtor.newInstance(newAwt, countField.getLong(wrapped))
                            Pair(newWrapped, pair.second)
                        }
                    }
                }

                usesTrack -> {
                    val itemsFieldName = fieldTypes.entries
                        .filter { (_, type) -> type == "java/util/List" }
                        .map { it.key }
                        .single()
                    val itemsField = cls.getDeclaredField(itemsFieldName).apply { isAccessible = true }
                    SearchFilterPoint(method, SearchFilterPoint.Kind.TRACK_LIST, itemsField, queryField) {
                        items, query, matches ->
                        val list = items as List<*>
                        val filtered = list.filter { track ->
                            track != null && entities.matchesTrack(track, query, matches)
                        }
                        filtered.ifEmpty { null }
                    }
                }

                usesArtist -> {
                    val itemsFieldName = fieldTypes.entries
                        .filter { (_, type) -> type == "java/util/List" }
                        .map { it.key }
                        .single()
                    val itemsField = cls.getDeclaredField(itemsFieldName).apply { isAccessible = true }
                    val artistGetter = resolveWrapper(elements, loader, entities.artistClass)
                    SearchFilterPoint(method, SearchFilterPoint.Kind.ARTIST_LIST, itemsField, queryField) {
                        items, query, matches ->
                        val list = items as List<*>
                        val filtered = list.filter { item ->
                            val artist = item?.let { artistGetter.invoke(it) } ?: return@filter false
                            val name = entities.artistName.invoke(artist) as? String ?: ""
                            matches(name, query)
                        }
                        filtered.ifEmpty { null }
                    }
                }

                usesAlbum -> {
                    val itemsFieldName = fieldTypes.entries
                        .filter { (_, type) -> type == "java/util/List" }
                        .map { it.key }
                        .single()
                    val itemsField = cls.getDeclaredField(itemsFieldName).apply { isAccessible = true }
                    val albumGetter = resolveWrapper(elements, loader, entities.albumClass)
                    SearchFilterPoint(method, SearchFilterPoint.Kind.ALBUM_LIST, itemsField, queryField) {
                        items, query, matches ->
                        val list = items as List<*>
                        val filtered = list.filter { item ->
                            val album = item?.let { albumGetter.invoke(it) } ?: return@filter false
                            val title = entities.albumTitle.invoke(album) as? String ?: ""
                            val artist = entities.albumArtist.invoke(album) as? String ?: ""
                            matches(title, query) || matches(artist, query)
                        }
                        filtered.ifEmpty { null }
                    }
                }

                else -> null
            }
        }

        private fun extractCastFieldTypes(
            elements: List<CodeElement>,
            ownerInternal: String,
        ): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for (i in elements.indices) {
                val fi = elements[i] as? FieldInstruction ?: continue
                if (fi.opcode() != Opcode.GETFIELD || fi.owner().asInternalName() != ownerInternal) continue
                val fieldName = fi.name().stringValue()
                if (fieldName in result) continue
                val declaredDesc = fi.type().stringValue()
                val nextCast = elements.drop(i + 1).take(3).firstOrNull { it is TypeCheckInstruction && it.opcode() == Opcode.CHECKCAST }
                    as? TypeCheckInstruction
                val resolved = when {
                    declaredDesc.startsWith("L") && declaredDesc != "Ljava/lang/Object;" ->
                        declaredDesc.substring(1, declaredDesc.length - 1)
                    nextCast != null -> nextCast.type().asInternalName()
                    else -> declaredDesc
                }
                result[fieldName] = resolved
            }
            return result
        }

        private fun resolveWrapper(
            elements: List<CodeElement>,
            loader: ClassLoader,
            entityClass: Class<*>,
        ): Method {
            val candidates = elements.filterIsInstance<TypeCheckInstruction>()
                .filter { it.opcode() == Opcode.CHECKCAST }
                .map { it.type().asInternalName() }
                .filter { it.startsWith("com/xuncorp/voxzen/data/") && !it.startsWith("com/xuncorp/voxzen/data/entity/") }
                .distinct()
                .mapNotNull { internal ->
                    val type = loader.loadClass(internal.replace('/', '.'))
                    type.declaredMethods.singleOrNull {
                        !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == entityClass
                    }?.apply { isAccessible = true }
                }
            return candidates.singleOrNull()
                ?: error("无法唯一确认 ${entityClass.simpleName} 包装类访问器: $candidates")
        }

        private class EntityAccessors(loader: ClassLoader) {
            val trackClass: Class<*> = loader.loadClass(TRACK_INTERNAL.replace('/', '.'))
            val trackTitle: Method = trackClass.getMethod("getTitle")
            val trackArtist: Method = trackClass.getMethod("getArtist")
            val trackAlbum: Method = trackClass.getMethod("getAlbum")

            val artistClass: Class<*> = loader.loadClass(ARTIST_INTERNAL.replace('/', '.'))
            val artistName: Method = artistClass.getMethod("getName")

            val albumClass: Class<*> = loader.loadClass(ALBUM_INTERNAL.replace('/', '.'))
            val albumTitle: Method = albumClass.getMethod("getTitle")
            val albumArtist: Method = albumClass.getMethod("getArtist")

            val playlistClass: Class<*> = loader.loadClass(PLAYLIST_TRACKS_INTERNAL.replace('/', '.'))
            val playlistPlaylist: Method = playlistClass.getMethod("getPlaylist")
            val playlistTracks: Method = playlistClass.getMethod("getTracks")
            val playlistCtor: Constructor<*> = playlistClass.getConstructor(playlistPlaylist.returnType, List::class.java)

            val trackInPlaylistClass: Class<*> = loader.loadClass(TRACK_IN_PLAYLIST_INTERNAL.replace('/', '.'))
            val trackInPlaylistTrack: Method = trackInPlaylistClass.getMethod("getTrack")

            val artistWithTracksClass: Class<*> = loader.loadClass(ARTIST_WITH_TRACKS_INTERNAL.replace('/', '.'))
            val artistWithTracksArtist: Method = artistWithTracksClass.getMethod("getArtist")
            val artistWithTracksTracks: Method = artistWithTracksClass.getMethod("getTracks")
            val artistWithTracksCtor: Constructor<*> = artistWithTracksClass.getConstructor(artistClass, List::class.java)

            fun matchesTrack(track: Any?, query: String, matches: (String, String) -> Boolean): Boolean {
                if (track == null) return false
                val title = trackTitle.invoke(track) as? String ?: ""
                val artist = trackArtist.invoke(track) as? String ?: ""
                val album = trackAlbum.invoke(track) as? String ?: ""
                return matches(title, query) || matches(artist, query) || matches(album, query)
            }
        }
    }
}
