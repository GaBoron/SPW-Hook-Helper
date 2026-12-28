package io.github.gaboron.spwhooks.library

import androidx.compose.foundation.lazy.LazyListState

import io.github.gaboron.spwhooks.compose.*
import java.lang.classfile.ClassFile
import java.lang.classfile.MethodModel
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier as ReflectModifier

class GroupFields(
    val keyField: Field,
    val itemsField: Field,
    val charKeyType: Class<*>,
    val charKeyField: Field?,
    val hasHeader: Boolean,
)

class TrackTargets(
    val trackLazyCallSite: Site,
    val scrollbarSite: Site,
    val builder: GroupFields,
    val selectableStateGetter: Method,
    val lazyListStateGetter: Method,
)

class GridTargets(
    val gridCallSite: Site,
    val scrollbarSite: Site,
    val stateType: Class<*>,
    val builder: GroupFields,
    val groupsGetter: Method,
    val descendingGetter: Method?,
) {
    companion object {
        fun extractStateFromLambda(stateType: Class<*>, contentLambda: Any?): Any? {
            if (contentLambda == null) return null
            val fields = contentLambda.javaClass.declaredFields.filterNot { ReflectModifier.isStatic(it.modifiers) }
            val exact = fields.filter { stateType.isAssignableFrom(it.type) }
            if (exact.isNotEmpty()) return exact.singleOrNull()?.takeIf { it.trySetAccessible() }?.get(contentLambda)
            return fields.filter { it.type == Any::class.java && it.trySetAccessible() }
                .mapNotNull { it.get(contentLambda) }.singleOrNull { stateType.isInstance(it) }
        }
    }
}

class LibraryIndexTargets(val tracks: TrackTargets, val artists: GridTargets, val albums: GridTargets) {
    companion object {
        private const val SCROLLBAR_OWNER = "com/xuncorp/voxzen/ui/component/"
        private const val LAZY_GRID_OWNER = "androidx/compose/foundation/lazy/grid/LazyGridDslKt"
        private const val PINYIN_OWNER = "com/xuncorp/voxzen/util/StringUtilKt"

        fun resolve(host: Class<*>): LibraryIndexTargets {
            val loader = host.classLoader
            val trackUi = DesktopUi(host, "screen.track")
            val artistUi = DesktopUi(host, "screen.artist")
            val albumUi = DesktopUi(host, "screen.album")
            return LibraryIndexTargets(
                tracks = resolveTracks(trackUi, loader),
                artists = resolveArtists(artistUi, loader),
                albums = resolveAlbums(albumUi, loader),
            )
        }

        private fun resolveTracks(ui: DesktopUi, loader: ClassLoader): TrackTargets = with(ui) {
            val screenOwner = marked("TrackScreen").owner()
            val success = markedIn(screenOwner, "Success")
            val trackLazy = marked("TrackLazyColumn")
            val trackLazyMethod = trackLazy.target()
            val trackLazyOwner = trackLazy.owner()
            val trackLazyCall = success.calls().single {
                it.owner().asInternalName() == trackLazyOwner && it.name().equalsString(trackLazyMethod.name)
            }
            check(trackLazyCall.type().equalsString(trackLazy.methodType().stringValue()))
            val trackStateType = trackLazyMethod.parameterTypes[2]
            val selectableGetter = trackStateType.declaredMethods.single {
                !ReflectModifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    !it.returnType.isPrimitive && it.returnType.declaredMethods.any { getter ->
                        !ReflectModifier.isStatic(getter.modifiers) && getter.parameterCount == 0 &&
                            getter.returnType == LazyListState::class.java
                    }
            }.apply { isAccessible = true }
            val lazyListGetter = selectableGetter.returnType.declaredMethods.single {
                !ReflectModifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType == LazyListState::class.java
            }.apply { isAccessible = true }
            val scrollbarCaller = findScrollbarCaller(trackLazyOwner)
            val scrollbar = findScrollbarCall(scrollbarCaller)
            val (keyField, itemsField) = resolveIndexedGroupFields(trackLazyOwner, loader)
            val charKeyType = resolveTrackCharKey(marked("rememberTrackQuickJumpItems"), loader)
            val charKeyField = singleCharField(charKeyType)
            TrackTargets(
                trackLazyCallSite = Site(trackLazyMethod, screenOwner.replace('/', '.')),
                scrollbarSite = Site(scrollbar.target(), scrollbarCaller.owner().replace('/', '.')),
                builder = GroupFields(keyField, itemsField, charKeyType, charKeyField, hasHeader = true),
                selectableStateGetter = selectableGetter,
                lazyListStateGetter = lazyListGetter,
            )
        }

        private fun resolveArtists(ui: DesktopUi, loader: ClassLoader): GridTargets = with(ui) {
            val screenOwner = marked("ArtistScreen").owner()
            val content = markedIn(screenOwner, "Content")
            val stateType = content.target().parameterTypes[0]
            val groupsGetter = uniqueGetter(stateType, List::class.java)
            val scrollbarCaller = findScrollbarCaller(screenOwner)
            val gridCall = findLazyGridCall(scrollbarCaller)
            val scrollbar = findScrollbarCall(scrollbarCaller)
            val (keyField, itemsField) = resolveIndexedGroupFields(screenOwner, loader)
            GridTargets(
                gridCallSite = Site(gridCall.target(), scrollbarCaller.owner().replace('/', '.')),
                scrollbarSite = Site(scrollbar.target(), scrollbarCaller.owner().replace('/', '.')),
                stateType = stateType,
                builder = GroupFields(keyField, itemsField, Char::class.javaObjectType, null, hasHeader = false),
                groupsGetter = groupsGetter,
                descendingGetter = null,
            )
        }

        private fun resolveAlbums(ui: DesktopUi, loader: ClassLoader): GridTargets = with(ui) {
            val screenOwner = marked("AlbumScreen").owner()
            val content = markedIn(screenOwner, "Content")
            val stateType = content.target().parameterTypes[0]
            val groupsGetter = uniqueGetter(stateType, List::class.java)
            val descendingGetter = findDescendingGetter(markedIn(screenOwner, "ToolButtons"), stateType)
            val scrollbarCaller = findScrollbarCaller(screenOwner)
            val gridCall = findLazyGridCall(scrollbarCaller)
            val scrollbar = findScrollbarCall(scrollbarCaller)
            val (keyField, itemsField) = resolveIndexedGroupFields(screenOwner, loader)
            val charKeyType = resolveAlbumCharKey(markedIn(screenOwner, "albumViewModel"), loader)
            val charKeyField = singleCharField(charKeyType)
            GridTargets(
                gridCallSite = Site(gridCall.target(), scrollbarCaller.owner().replace('/', '.')),
                scrollbarSite = Site(scrollbar.target(), scrollbarCaller.owner().replace('/', '.')),
                stateType = stateType,
                builder = GroupFields(keyField, itemsField, charKeyType, charKeyField, hasHeader = false),
                groupsGetter = groupsGetter,
                descendingGetter = descendingGetter,
            )
        }

        private fun DesktopUi.markedIn(owner: String, name: String): MethodModel {
            val marker = "com.xuncorp.voxzen.ui."
            return methods.single { method ->
                method.owner() == owner && method.code().get().any { element ->
                    element is ConstantInstruction &&
                        element.constantValue().toString().let { text ->
                            text.startsWith(marker) && text.contains(".$name (")
                        }
                }
            }
        }

        private fun DesktopUi.findScrollbarCaller(owner: String): MethodModel =
            methods.single { method ->
                method.owner() == owner && method.calls().any(::isScrollbarCall)
            }

        private fun DesktopUi.findLazyGridCall(method: MethodModel): InvokeInstruction =
            method.calls().single {
                it.owner().asInternalName() == LAZY_GRID_OWNER && it.name().equalsString("LazyVerticalGrid")
            }

        private fun DesktopUi.findScrollbarCall(method: MethodModel): InvokeInstruction =
            method.calls().single(::isScrollbarCall)

        private fun isScrollbarCall(call: InvokeInstruction): Boolean =
            call.owner().asInternalName().startsWith(SCROLLBAR_OWNER) &&
                call.type().stringValue().startsWith(
                    "(Landroidx/compose/foundation/layout/BoxScope;" +
                        "Landroidx/compose/foundation/gestures/ScrollableState;" +
                        "Landroidx/compose/ui/Modifier;"
                )

        private fun uniqueGetter(type: Class<*>, returnType: Class<*>): Method =
            type.declaredMethods.single {
                !ReflectModifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == returnType
            }.apply { isAccessible = true }

        private fun DesktopUi.findDescendingGetter(toolButtons: MethodModel, stateType: Class<*>): Method {
            val stateInternal = stateType.name.replace('.', '/')
            val getterName = toolButtons.calls()
                .filter { it.owner().asInternalName() == stateInternal && it.type().equalsString("()Z") }
                .map { it.name().stringValue() }
                .distinct()
                .single()
            return stateType.getDeclaredMethod(getterName).apply { isAccessible = true }
        }

        private fun DesktopUi.resolveIndexedGroupFields(owner: String, loader: ClassLoader): Pair<Field, Field> {
            val groupClass = methods
                .filter { it.owner() == owner }
                .flatMap { it.calls() }
                .filter { it.type().equalsString("()Ljava/util/List;") }
                .map { it.owner().asInternalName() }
                .distinct()
                .map { loader.loadClass(it.replace('/', '.')) }
                .single { type ->
                    val fields = type.declaredFields.filterNot { ReflectModifier.isStatic(it.modifiers) }
                    fields.size == 2 &&
                        fields.any { it.type == Any::class.java } &&
                        fields.any { it.type == List::class.java }
                }
            val fields = groupClass.declaredFields.filterNot { ReflectModifier.isStatic(it.modifiers) }
            return fields.single { it.type == Any::class.java }.apply { isAccessible = true } to
                fields.single { it.type == List::class.java }.apply { isAccessible = true }
        }

        private fun DesktopUi.resolveTrackCharKey(quickJumpHelper: MethodModel, loader: ClassLoader): Class<*> =
            quickJumpHelper.calls()
                .filter { it.type().equalsString("()C") }
                .map { loader.loadClass(it.owner().asInternalName().replace('/', '.')) }
                .distinct()
                .single { type ->
                    type.constructors.any { it.parameterTypes.singleOrNull() == Char::class.java } &&
                        io.github.gaboron.spwhooks.HostSymbols.hasType(type, "Lcom/xuncorp/voxzen/data/ex/TrackKey\$Pinyin;")
                }

        private fun DesktopUi.resolveAlbumCharKey(viewModelFactory: MethodModel, loader: ClassLoader): Class<*> {
            val vmClass = viewModelFactory.target().returnType
            val vmBytes = checkNotNull(vmClass.getResourceAsStream("/" + vmClass.name.replace('.', '/') + ".class")) {
                "无法读取 AlbumViewModel 字节码"
            }.use { it.readBytes() }
            val combineInternal = ClassFile.of().parse(vmBytes).methods()
                .flatMap { it.code().orElse(null)?.filterIsInstance<InvokeInstruction>().orEmpty() }
                .filter { it.name().equalsString("<init>") && it.owner().asInternalName().startsWith(vmClass.name.replace('.', '/') + "$") }
                .map { it.owner().asInternalName() }
                .distinct()
                .single()
            val combineBytes = checkNotNull(vmClass.getResourceAsStream("/$combineInternal.class")) {
                "无法读取 AlbumViewModel 排序逻辑字节码"
            }.use { it.readBytes() }
            val instructions = ClassFile.of().parse(combineBytes).methods()
                .single { it.methodName().equalsString("invokeSuspend") }
                .code().get().toList()
            val direct = findPinyinCharKeyClasses(instructions, loader)
            // SPW extracts album grouping into a helper returning Map.
            val helperKeyClasses = instructions.filterIsInstance<InvokeInstruction>()
                .filter {
                    it.type().stringValue().endsWith(")Ljava/util/Map;")
                }
                .flatMap { call ->
                    val helperOwner = call.owner().asInternalName()
                    val helperBytes = vmClass.getResourceAsStream("/$helperOwner.class")?.use { it.readBytes() }
                        ?: return@flatMap emptyList()
                    ClassFile.of().parse(helperBytes).methods()
                        .filter { it.methodName() == call.name() && it.methodType() == call.type() }
                        .flatMap { method ->
                            findPinyinCharKeyClasses(method.code().orElse(null)?.toList().orEmpty(), loader)
                        }
                }
                .distinct()
            return (direct + helperKeyClasses).distinct().single()
        }

        private fun findPinyinCharKeyClasses(
            instructions: List<java.lang.classfile.CodeElement>,
            loader: ClassLoader,
        ): List<Class<*>> = instructions.indices.mapNotNull { i ->
            val call = instructions[i] as? InvokeInstruction ?: return@mapNotNull null
            if (call.owner().asInternalName() != PINYIN_OWNER || !call.name().equalsString("getPinyinGroupChar")) {
                return@mapNotNull null
            }
            val nextCall = instructions.drop(i + 1).firstOrNull {
                it is InvokeInstruction && it.name().equalsString("<init>") && it.type().equalsString("(C)V")
            } as? InvokeInstruction ?: return@mapNotNull null
            loader.loadClass(nextCall.owner().asInternalName().replace('/', '.'))
        }.distinct()

        private fun singleCharField(type: Class<*>): Field =
            type.declaredFields.single {
                !ReflectModifier.isStatic(it.modifiers) && it.type == Char::class.javaPrimitiveType
            }.apply { isAccessible = true }
    }
}
