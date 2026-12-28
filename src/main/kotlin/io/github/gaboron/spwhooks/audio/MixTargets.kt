package io.github.gaboron.spwhooks.audio

import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.HostArchiveScan
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import java.util.jar.JarFile

object MixTargets {
    const val POINT_ID = "audio.mixTargets.index"

    private data class MixIndex(
        val controller: String,
        val engine: String,
        val prepared: String,
        val active: String,
    )

    private val INDEX_CODEC = object : HookPointCache.Codec<MixIndex> {
        override fun encode(value: MixIndex, out: MutableMap<String, String>) {
            out["controller"] = value.controller
            out["engine"] = value.engine
            out["prepared"] = value.prepared
            out["active"] = value.active
        }

        override fun decode(input: Map<String, String>): MixIndex {
            fun readInternal(key: String): String = HookPointCache.requireValue(input, key).also { name ->
                require(!name.endsWith(".class") && name.length <= 1024 && name.none(Char::isWhitespace)) {
                    "Invalid cached mix class: $key"
                }
            }
            val index = MixIndex(
                readInternal("controller"),
                readInternal("engine"),
                readInternal("prepared"),
                readInternal("active"),
            )
            require(setOf(index.controller, index.engine, index.prepared, index.active).size == 4) {
                "Duplicate cached mix index"
            }
            return index
        }
    }

    fun archive(loader: ClassLoader) = NativeLyricsTarget.hostArchive(loader.loadClass("com.xuncorp.pisces.PiscesPlayer"))

    @JvmStatic
    fun scanTarget(loader: ClassLoader): HostArchiveScan.Target<ResolvedMix> = object : HostArchiveScan.Target<ResolvedMix> {
        override fun pointId(): String = POINT_ID
        override fun markers(): List<String> = markers
        override fun prefilters(): List<String> = listOf("Automix")

        override fun readCached(
            jar: HostArchiveScan.JarAccess,
            cache: HookPointCache,
            identity: HookPointCache.HostIdentity,
        ): ResolvedMix? {
            val index = cache.read(identity, POINT_ID, INDEX_CODEC) ?: return null
            val jarFile = jar.open()
            return try {
                resolveIndexed(jarFile, index, loader)
            } catch (failure: Throwable) {
                if (failure is VirtualMachineError || failure is InterruptedException || failure is IOException) {
                    throw failure
                }
                cache.invalidate(POINT_ID)
                null
            }
        }

        override fun openCollector(): HostArchiveScan.Collector<ResolvedMix> =
            object : HostArchiveScan.Collector<ResolvedMix> {
                private val controllers = mutableListOf<Pair<String, ByteArray>>()
                private val engines = mutableListOf<String>()
                private val prepareds = mutableListOf<Pair<String, ByteArray>>()
                private val actives = mutableListOf<Pair<String, ByteArray>>()

                override fun accept(entryName: String, classBytes: ByteArray, latin1Pool: String) {
                    val metadata = readKotlinMetadata(classBytes)
                    val internal = entryName.removeSuffix(".class")
                    when (metadata.firstOrNull()) {
                        CONTROLLER_DESC -> if (isControllerMetadata(metadata)) controllers += internal to classBytes
                        ENGINE_DESC -> if (isEngineMetadata(metadata)) engines += internal
                        PREPARED_DESC -> if (isPreparedMetadata(metadata)) prepareds += internal to classBytes
                        ACTIVE_DESC -> if (isActiveMetadata(metadata)) actives += internal to classBytes
                    }
                }

                override fun finish(
                    jar: JarFile,
                    cache: HookPointCache,
                    identity: HookPointCache.HostIdentity?,
                ): ResolvedMix {
                    val (controllerInternal, controllerBytes) = controllers.singleOrNull()
                        ?: error("无法唯一确认宿主 AutomixController（找到 ${controllers.size} 个）")
                    val engineInternal = engines.singleOrNull()
                        ?: error("无法唯一确认宿主 AutomixExecutionEngine（找到 ${engines.size} 个）")
                    val (preparedInternal, preparedBytes) = prepareds.singleOrNull()
                        ?: error("无法唯一确认宿主 PreparedAutomix（找到 ${prepareds.size} 个）")
                    val (activeInternal, activeBytes) = actives.singleOrNull()
                        ?: error("无法唯一确认宿主 ActiveAutomix（找到 ${actives.size} 个）")
                    val resolved = resolveMatched(
                        jar, loader,
                        controllerInternal, controllerBytes,
                        engineInternal,
                        preparedInternal, preparedBytes,
                        activeInternal, activeBytes,
                    )
                    if (identity != null) {
                        cache.write(
                            identity,
                            POINT_ID,
                            INDEX_CODEC,
                            MixIndex(controllerInternal, engineInternal, preparedInternal, activeInternal),
                        )
                    }
                    return resolved
                }
            }
    }

    @JvmOverloads
    fun resolve(host: File, loader: ClassLoader, cache: HookPointCache = HookPointCache.disabled()): ResolvedMix {
        require(host.isFile) { "宿主代码不是可读取的 JAR，无法定位混音入口" }
        return HostArchiveScan.resolve(host, cache, scanTarget(loader))
    }

    data class ResolvedMix(
        val controller: Class<*>,
        val preparedOutgoing: Method,
        val preparedIncoming: Method,
        val incomingStream: Method,
        val duration: Method,
        val id: Method,
        val position: Method,
        val playing: Method,
        val playerField: java.lang.reflect.Field,
        val preparedField: java.lang.reflect.Field,
        val activeField: java.lang.reflect.Field,
        val start: Method,
        val handoff: Method,
        val finish: Method,
        val cancel: Method,
    )
    private const val CONTROLLER_DESC = "Lcom/xuncorp/pisces/automix/AutomixController;"
    private const val ENGINE_DESC = "Lcom/xuncorp/pisces/automix/AutomixExecutionEngine;"
    private const val PREPARED_DESC = "Lcom/xuncorp/pisces/automix/PreparedAutomix;"
    private const val ACTIVE_DESC = "Lcom/xuncorp/pisces/automix/ActiveAutomix;"
    private const val PLAYBACK_SERVICE = "com/xuncorp/voxzen/service/PlaybackService"
    private const val PISCES_PLAYER = "com/xuncorp/pisces/PiscesPlayer"
    private val markers = listOf("AutomixController", "AutomixExecutionEngine", "PreparedAutomix", "ActiveAutomix")

    private fun isControllerMetadata(metadata: List<String>) =
        metadata.firstOrNull() == CONTROLLER_DESC &&
            listOf("notifyAutomixLoaded", "finishActiveAutomix", "cancelAutomix").all(metadata::contains)

    private fun isEngineMetadata(metadata: List<String>) =
        metadata.firstOrNull() == ENGINE_DESC && "onPresentationHandoff" in metadata

    private fun isPreparedMetadata(metadata: List<String>) =
        metadata.firstOrNull() == PREPARED_DESC &&
            listOf("outgoingItem", "incomingItem", "transitionDurationMs").all(metadata::contains)

    private fun isActiveMetadata(metadata: List<String>) =
        metadata.firstOrNull() == ACTIVE_DESC &&
            listOf("incomingStream", "loadedNotified").all(metadata::contains)

    private fun resolveIndexed(jar: JarFile, index: MixIndex, loader: ClassLoader): ResolvedMix {
        fun readEntry(internal: String, check: (List<String>) -> Boolean): ByteArray {
            val entry = requireNotNull(jar.getJarEntry("$internal.class")) { "混音缓存类不存在：$internal" }
            val bytes = jar.getInputStream(entry).use { it.readBytes() }
            require(check(readKotlinMetadata(bytes))) { "混音缓存元数据校验失败：$internal" }
            return bytes
        }
        val controllerBytes = readEntry(index.controller, ::isControllerMetadata)
        readEntry(index.engine, ::isEngineMetadata)
        val preparedBytes = readEntry(index.prepared, ::isPreparedMetadata)
        val activeBytes = readEntry(index.active, ::isActiveMetadata)
        return resolveMatched(
            jar, loader,
            index.controller, controllerBytes,
            index.engine,
            index.prepared, preparedBytes,
            index.active, activeBytes,
        )
    }

    private fun resolveMatched(
        jar: JarFile,
        loader: ClassLoader,
        controllerInternal: String,
        controllerBytes: ByteArray,
        engineInternal: String,
        preparedInternal: String,
        preparedBytes: ByteArray,
        activeInternal: String,
        activeBytes: ByteArray,
    ): ResolvedMix {
        val player = Class.forName("com.xuncorp.pisces.PiscesPlayer", false, loader)
        val media = Class.forName("com.xuncorp.pisces.PiscesMediaItem", false, loader)
        val controller = Class.forName(controllerInternal.replace('/', '.'), false, loader)
        val engine = Class.forName(engineInternal.replace('/', '.'), false, loader)
        val prepared = Class.forName(preparedInternal.replace('/', '.'), false, loader)
        val active = Class.forName(activeInternal.replace('/', '.'), false, loader)

        val mediaGetters = constructorFieldGetters(prepared, preparedBytes, Type.getDescriptor(media))
        require(mediaGetters.size == 2) { "PreparedAutomix 曲目字段数量异常：${mediaGetters.size}" }
        val handoffInterface = active.interfaces.single()
        val handoffLongNames = handoffInterface.methods
            .filter { it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
            .map { it.name }.toSet()
        val durationGetters = constructorFieldGetters(prepared, preparedBytes, "J")
            .filter { it.name !in handoffLongNames }
        require(durationGetters.size == 1) { "PreparedAutomix 时长字段数量异常：${durationGetters.size}" }

        val streamType = handoffInterface.methods
            .map { it.returnType }.filter { !it.isPrimitive }.distinct().single()
        val streamGetters = constructorFieldGetters(active, activeBytes, Type.getDescriptor(streamType))
        require(streamGetters.size == 2) { "ActiveAutomix 音频流字段数量异常：${streamGetters.size}" }
        val incomingStream = handoffInterface.getMethod(streamGetters[1].name)

        val playerField = controller.declaredFields.single { player.isAssignableFrom(it.type) }
            .apply { check(trySetAccessible()) }
        val preparedField = controller.declaredFields.single { it.type == prepared }
            .apply { check(trySetAccessible()) }
        val activeField = controller.declaredFields.single { it.type == active }
            .apply { check(trySetAccessible()) }

        val start = engine.declaredMethods.single { method ->
            method.returnType == Void.TYPE && method.parameterCount == 5 &&
                method.parameterTypes[0] == prepared && !method.parameterTypes[1].isPrimitive &&
                method.parameterTypes[2] == Float::class.javaPrimitiveType &&
                method.parameterTypes[3] == Function0::class.java &&
                method.parameterTypes[4] == Function0::class.java
        }
        val (handoff, finish, cancel) = resolveControllerMethods(
            controller, controllerInternal, controllerBytes, activeInternal, active,
            preparedField.name, activeField.name,
        )
        val id = constructorFieldGetters(media, "Ljava/lang/String;").first()
            .also { require(it.returnType == String::class.java) }
        val (position, playing) = resolvePlayerMethods(jar, player)

        return ResolvedMix(
            controller, mediaGetters[0], mediaGetters[1], incomingStream, durationGetters.single(),
            id, position, playing, playerField, preparedField, activeField, start, handoff, finish, cancel,
        )
    }

    private fun readKotlinMetadata(bytes: ByteArray): List<String> {
        val values = mutableListOf<String>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
                if (descriptor != "Lkotlin/Metadata;") null else object : AnnotationVisitor(Opcodes.ASM9) {
                    override fun visitArray(name: String): AnnotationVisitor? =
                        if (name != "d2") null else object : AnnotationVisitor(Opcodes.ASM9) {
                            override fun visit(name: String?, value: Any?) {
                                if (value is String) values += value
                            }
                        }
                }
        }, ClassReader.SKIP_CODE)
        return values
    }

    private fun resolveControllerMethods(
        controller: Class<*>,
        controllerInternal: String,
        controllerBytes: ByteArray,
        activeInternal: String,
        active: Class<*>,
        preparedFieldName: String,
        activeFieldName: String,
    ): Triple<Method, Method, Method> {
        val activeDesc = "(L$activeInternal;)V"
        val handoffs = mutableListOf<String>()
        val finishes = mutableListOf<String>()
        val cancels = mutableListOf<String>()
        ClassReader(controllerBytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(
                access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?,
            ): MethodVisitor? {
                if (access and Opcodes.ACC_STATIC != 0) return null
                if (descriptor == activeDesc) {
                    var callsCompareAndSet = false
                    var writesActive = false
                    return object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitMethodInsn(op: Int, owner: String, m: String, d: String, itf: Boolean) {
                            if (owner == "java/util/concurrent/atomic/AtomicBoolean" && m == "compareAndSet") {
                                callsCompareAndSet = true
                            }
                        }
                        override fun visitFieldInsn(op: Int, owner: String, f: String, d: String) {
                            if (op == Opcodes.PUTFIELD && owner == controllerInternal && f == activeFieldName) {
                                writesActive = true
                            }
                        }
                        override fun visitEnd() {
                            if (callsCompareAndSet) handoffs += name
                            else if (writesActive) finishes += name
                        }
                    }
                }
                if (descriptor.startsWith("(Z)")) {
                    var writesPrepared = false
                    var writesActive = false
                    return object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitFieldInsn(op: Int, owner: String, f: String, d: String) {
                            if (op == Opcodes.PUTFIELD && owner == controllerInternal) {
                                if (f == preparedFieldName) writesPrepared = true
                                if (f == activeFieldName) writesActive = true
                            }
                        }
                        override fun visitEnd() {
                            if (writesPrepared && writesActive) cancels += name
                        }
                    }
                }
                return null
            }
        }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        val handoff = controller.getDeclaredMethod(handoffs.single(), active)
        val finish = controller.getDeclaredMethod(finishes.single(), active)
        val cancel = controller.getDeclaredMethod(cancels.single(), Boolean::class.javaPrimitiveType)
        return Triple(handoff, finish, cancel)
    }

    private fun resolvePlayerMethods(jar: JarFile, player: Class<*>): Pair<Method, Method> {
        val entry = requireNotNull(jar.getJarEntry("$PLAYBACK_SERVICE.class")) { "缺少 PlaybackService" }
        val bytes = jar.getInputStream(entry).use { it.readBytes() }
        val positions = mutableSetOf<String>()
        val playings = mutableSetOf<String>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(
                access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?,
            ): MethodVisitor? {
                val isClock = name.startsWith("lyricsClock")
                val isApplyPlaying = name == "applyPlaying"
                if (!isClock && !isApplyPlaying) return null
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitMethodInsn(op: Int, owner: String, m: String, d: String, itf: Boolean) {
                        if (owner != PISCES_PLAYER) return
                        if (isClock && d == "()J") positions += m
                        if (isApplyPlaying && d == "()Z") playings += m
                    }
                }
            }
        }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        return player.getMethod(positions.single()) to player.getMethod(playings.single())
    }
}

/** Resolves public zero-arg getters in the exact order their fields are assigned by the primary constructor. */
internal fun constructorFieldGetters(type: Class<*>, fieldDescriptor: String): List<Method> {
    val path = "/${Type.getInternalName(type)}.class"
    val bytes = checkNotNull(type.getResourceAsStream(path)) { "无法读取类字节码：${type.name}" }.use { it.readBytes() }
    return constructorFieldGetters(type, bytes, fieldDescriptor)
}

internal fun constructorFieldGetters(type: Class<*>, bytes: ByteArray, fieldDescriptor: String): List<Method> {
    val owner = Type.getInternalName(type)
    val ctorFields = mutableListOf<List<String>>()
    val getters = mutableMapOf<String, String>()
    val getterDesc = "()$fieldDescriptor"
    ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitMethod(
            access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?,
        ): MethodVisitor? = when {
            name == "<init>" -> {
                val fields = mutableListOf<String>()
                object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitFieldInsn(op: Int, o: String, f: String, d: String) {
                        if (op == Opcodes.PUTFIELD && o == owner && d == fieldDescriptor && f !in fields) fields += f
                    }
                    override fun visitEnd() {
                        if (fields.isNotEmpty()) ctorFields += fields
                    }
                }
            }
            access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC) == Opcodes.ACC_PUBLIC && descriptor == getterDesc -> {
                var field: String? = null
                var count = 0
                object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitFieldInsn(op: Int, o: String, f: String, d: String) {
                        if (op == Opcodes.GETFIELD && o == owner && d == fieldDescriptor) {
                            field = f
                            count++
                        }
                    }
                    override fun visitEnd() {
                        if (count == 1) field?.let { getters.putIfAbsent(it, name) }
                    }
                }
            }
            else -> null
        }
    }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    val ordered = ctorFields.maxByOrNull { it.size } ?: emptyList()
    return ordered.map { field -> type.getMethod(getters.getValue(field)) }
}
