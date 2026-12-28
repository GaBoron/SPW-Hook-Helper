package io.github.gaboron.spwhooks.lyrics

import com.xuncorp.spw.workshop.api.WorkshopApi
import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.HostArchiveScan
import org.objectweb.asm.*
import java.io.File
import java.io.IOException
import java.net.JarURLConnection
import java.util.jar.JarFile

/** Resolves original source trace markers after obfuscation; refuses missing/ambiguous call sites. */
data class NativeLyricsTarget(val owner: String, val method: String, val caller: String, val parameters: List<String>) {
    private data class SourceIndex(val players: List<String>, val containers: List<String>)

    companion object {
        const val POINT_ID = "lyrics.nativeTarget.index"
        private const val PLAYER_MARKER = "com.xuncorp.voxzen.ui.player.component.lyrics.PlayerLyrics (PlayerLyrics.kt:"
        private const val CONTAINER_MARKER = "com.xuncorp.spc.lyrics.component.LyricsContainer (LyricsContrainer.kt:"
        private val INDEX_CODEC = object : HookPointCache.Codec<SourceIndex> {
            override fun encode(value: SourceIndex, out: MutableMap<String, String>) {
                HookPointCache.putStringList(out, "players", value.players)
                HookPointCache.putStringList(out, "containers", value.containers)
            }

            override fun decode(input: Map<String, String>): SourceIndex {
                val players = HookPointCache.readStringList(input, "players", 1, 64)
                val containers = HookPointCache.readStringList(input, "containers", 1, 64)
                require(players.all { it.endsWith(".class") && it.length <= 1024 } &&
                    containers.all { it.endsWith(".class") && it.length <= 1024 }) { "Invalid cached lyric index" }
                require(players.distinct().size == players.size && containers.distinct().size == containers.size) {
                    "Duplicate cached lyric index"
                }
                return SourceIndex(players, containers)
            }
        }

        @JvmStatic
        fun scanTarget(): HostArchiveScan.Target<NativeLyricsTarget> = object : HostArchiveScan.Target<NativeLyricsTarget> {
            override fun pointId(): String = POINT_ID
            override fun markers(): List<String> = listOf(PLAYER_MARKER, CONTAINER_MARKER)
            override fun prefilters(): List<String> = listOf("com.xuncorp.")

            override fun readCached(
                jar: HostArchiveScan.JarAccess,
                cache: HookPointCache,
                identity: HookPointCache.HostIdentity,
            ): NativeLyricsTarget? {
                val index = cache.read(identity, POINT_ID, INDEX_CODEC) ?: return null
                val jarFile = jar.open()
                return try {
                    resolve(jarFile, index)
                } catch (failure: Throwable) {
                    if (failure is VirtualMachineError || failure is InterruptedException || failure is IOException) {
                        throw failure
                    }
                    cache.invalidate(POINT_ID)
                    null
                }
            }

            override fun openCollector(): HostArchiveScan.Collector<NativeLyricsTarget> =
                object : HostArchiveScan.Collector<NativeLyricsTarget> {
                    private val players = mutableListOf<String>()
                    private val containers = mutableListOf<String>()

                    override fun accept(entryName: String, classBytes: ByteArray, latin1Pool: String) {
                        if (PLAYER_MARKER in latin1Pool) players += entryName
                        if (CONTAINER_MARKER in latin1Pool) containers += entryName
                    }

                    override fun finish(
                        jar: JarFile,
                        cache: HookPointCache,
                        identity: HookPointCache.HostIdentity?,
                    ): NativeLyricsTarget {
                        val index = SourceIndex(players.toList(), containers.toList())
                        val target = resolve(jar, index)
                        if (identity != null) cache.write(identity, POINT_ID, INDEX_CODEC, index)
                        return target
                    }
                }
        }

        @JvmOverloads
        @Synchronized
        fun discover(
            host: File = hostArchive(WorkshopApi::class.java),
            cache: HookPointCache = HookPointCache.disabled(),
        ): NativeLyricsTarget {
            require(host.isFile) { "宿主代码不是可读取的 JAR，无法确认原生歌词入口" }
            return HostArchiveScan.resolve(host, cache, scanTarget())
        }

        private fun resolve(jar: JarFile, index: SourceIndex): NativeLyricsTarget {
            fun reader(entryName: String, marker: String): ClassReader {
                val entry = requireNotNull(jar.getJarEntry(entryName)) { "歌词源码定位已失效" }
                val bytes = jar.getInputStream(entry).use { it.readBytes() }
                require(marker in String(bytes, Charsets.ISO_8859_1)) { "歌词源码标记已失效" }
                return ClassReader(bytes).also { require(it.className + ".class" == entryName) }
            }
            val playerClasses = index.players.map { reader(it, PLAYER_MARKER) }
            val containerClasses = index.containers.map { reader(it, CONTAINER_MARKER).className }.toSet()
            val candidates = mutableListOf<Pair<NativeLyricsTarget, String>>()
            playerClasses.forEach { reader ->
                reader.accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): MethodVisitor =
                        object : MethodVisitor(Opcodes.ASM9) {
                            var lastOpcode = -1
                            override fun visitInsn(opcode: Int) { lastOpcode = opcode }
                            override fun visitVarInsn(opcode: Int, variable: Int) { lastOpcode = opcode }
                            override fun visitIntInsn(opcode: Int, operand: Int) { lastOpcode = opcode }
                            override fun visitLdcInsn(value: Any?) { lastOpcode = Opcodes.LDC }
                            override fun visitMethodInsn(opcode: Int, owner: String, method: String, desc: String, isInterface: Boolean) {
                                if (owner !in containerClasses) {
                                    lastOpcode = opcode
                                    return
                                }
                                val args = Type.getArgumentTypes(desc).toList()
                                val composer = args.indexOfFirst { it.className == "androidx.compose.runtime.Composer" }
                                if (composer == 10 &&
                                    args.getOrNull(1)?.className == "kotlin.jvm.functions.Function0" &&
                                    args.getOrNull(2)?.className == "kotlin.jvm.functions.Function0" &&
                                    args.getOrNull(4)?.className == "androidx.compose.ui.Modifier" &&
                                    Type.getReturnType(desc) == Type.VOID_TYPE) {
                                    require(opcode == Opcodes.INVOKESTATIC) { "歌词组件调用方式发生变化，无法安全替换" }
                                    require(lastOpcode == Opcodes.ICONST_0) { "歌词组件使用了省略参数，无法安全替换" }
                                    candidates += NativeLyricsTarget(owner.replace('/', '.'), method, reader.className.replace('/', '.'),
                                        args.take(composer).map { it.className }) to desc
                                }
                                lastOpcode = opcode
                            }
                        }
                }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            }
            require(candidates.size == 1) { "无法唯一确认 PlayerLyrics → LyricsContainer 调用（找到 ${candidates.size} 个）" }
            val (target, descriptor) = candidates.single()
            return target.also {
                val metadata = mutableListOf<String>()
                var declarations = 0
                val owner = reader(target.owner.replace('.', '/') + ".class", CONTAINER_MARKER)
                owner.accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitMethod(access: Int, name: String, desc: String, signature: String?, exceptions: Array<out String>?): MethodVisitor? {
                        if (name == target.method && desc == descriptor) {
                            require(access and Opcodes.ACC_STATIC != 0) { "歌词组件不是静态入口，无法安全替换" }
                            declarations++
                        }
                        return null
                    }
                    override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
                        if (descriptor != "Lkotlin/Metadata;") null else object : AnnotationVisitor(Opcodes.ASM9) {
                            override fun visitArray(name: String): AnnotationVisitor? = if (name != "d2") null else object : AnnotationVisitor(Opcodes.ASM9) {
                                override fun visit(name: String?, value: Any?) { if (value is String) metadata += value }
                            }
                        }
                }, ClassReader.SKIP_CODE)
                require(declarations == 1) { "无法唯一确认歌词组件方法签名" }
                val lineTime = metadata.indexOf("onLineTime")
                val time = metadata.indexOf("onTime")
                require(lineTime >= 0 && time > lineTime && time < metadata.indexOf("onClick")) {
                    "宿主歌词时钟参数顺序发生变化，无法安全绑定播放进度"
                }
            }
        }

        fun hostArchive(type: Class<*>): File {
            val location = type.protectionDomain?.codeSource?.location
            if (location?.protocol == "file") return File(location.toURI())

            // The host can omit CodeSource locations while retaining a local JAR resource URL.
            val name = type.name.replace('.', '/') + ".class"
            val resource = type.getResource("/$name")
            if (resource?.protocol == "jar") {
                val archive = (resource.openConnection() as JarURLConnection).jarFileURL
                if (archive.protocol == "file") return File(archive.toURI())
            }
            error("无法定位宿主代码归档：${type.name} " +
                "(source=${location?.protocol ?: "none"}, resource=${resource?.protocol ?: "none"})")
        }
    }
}
