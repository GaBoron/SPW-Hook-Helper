// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 GaBoron. Structural discovery adapted from GaBoron/SPW-Lyrics.
package io.github.gaboron.spwhooks.compose

import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.internal.ClassEntryReader
import io.github.gaboron.spwhooks.internal.ClassMarkers
import java.io.IOException
import java.lang.classfile.Attributes
import java.lang.classfile.ClassFile
import java.lang.classfile.Opcode
import java.lang.classfile.constantpool.StringEntry
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.AccessFlag
import java.net.JarURLConnection
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.jar.JarFile

/** Resolve the host's surface and player sheet without loading or executing its classes. */
@JvmRecord
data class HostPlayerTarget(val composition: Member, val caller: String, val sheetLocal: Member, val expanded: Member) {
    @JvmRecord
    data class Member(val owner: String, val name: String, val descriptor: String)
    private data class Call(val target: Member, val opcode: Opcode)
    private data class Body(val member: Member, val calls: List<Call>, val trace: String?)

    companion object {
        const val POINT_ID = "compose.hostPlayer"
        @JvmField
        val CACHE_CODEC: HookPointCache.Codec<HostPlayerTarget> = object : HookPointCache.Codec<HostPlayerTarget> {
            override fun encode(value: HostPlayerTarget, out: MutableMap<String, String>) {
                putMember(out, "composition", value.composition)
                out["caller"] = value.caller
                putMember(out, "sheetLocal", value.sheetLocal)
                putMember(out, "expanded", value.expanded)
            }

            override fun decode(input: Map<String, String>) = HostPlayerTarget(
                readMember(input, "composition"),
                HookPointCache.requireValue(input, "caller"),
                readMember(input, "sheetLocal"),
                readMember(input, "expanded"),
            )

            private fun putMember(out: MutableMap<String, String>, key: String, value: Member) {
                out["$key.owner"] = value.owner
                out["$key.name"] = value.name
                out["$key.descriptor"] = value.descriptor
            }

            private fun readMember(input: Map<String, String>, key: String) = Member(
                HookPointCache.requireValue(input, "$key.owner"),
                HookPointCache.requireValue(input, "$key.name"),
                HookPointCache.requireValue(input, "$key.descriptor"),
            )
        }

        private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
        private const val SURFACE_SUFFIX = "${COMPOSER}I)V"
        private const val SURFACE = "com.xuncorp.voxzen.ui.main.surface.MainSurface"
        private const val CONTENT_TRACE = "${SURFACE}Content ("
        private const val ROOT_TRACE = "$SURFACE ("
        private const val SHEET = "com/xuncorp/voxzen/ui/component/PlayerSheetState"
        private const val LOCAL = "()Landroidx/compose/runtime/ProvidableCompositionLocal;"
        private const val SHEET_LOCAL = "()Landroidx/compose/runtime/ProvidableCompositionLocal<L$SHEET;>;"
        private val candidates = ClassMarkers(COMPOSER, SHEET_LOCAL)

        @JvmStatic
        @JvmOverloads
        @Throws(Exception::class)
        fun discover(host: Class<*>, cache: HookPointCache = HookPointCache.disabled()): HostPlayerTarget {
            val location = host.protectionDomain.codeSource?.location
            if (location?.protocol == "file") return discover(Path.of(location.toURI()), cache)
            val resource = host.getResource("/${host.name.replace('.', '/')}.class")
            if (resource?.protocol == "jar") {
                val archive = (resource.openConnection() as JarURLConnection).jarFileURL
                if (archive.protocol == "file") return discover(Path.of(archive.toURI()), cache)
            }
            throw IOException("Host code source is unavailable")
        }

        @JvmStatic
        @JvmOverloads
        @Throws(IOException::class)
        fun discover(archive: Path, cache: HookPointCache = HookPointCache.disabled()): HostPlayerTarget {
            val identity = cache.identityOf(archive)
            if (identity != null) {
                cache.read(identity, POINT_ID, CACHE_CODEC)?.let { return it }
            }
            val scan = Scan()
            if (Files.isDirectory(archive)) {
                Files.walk(archive).use { files ->
                    files.filter { it.toString().endsWith(".class") }.forEach {
                        val bytes = Files.readAllBytes(it)
                        if (Thread.currentThread().isInterrupted) throw CancellationException()
                        if (candidates.matches(bytes)) scan.parse(bytes)
                    }
                }
            } else {
                JarFile(archive.toFile()).use { jar ->
                    val reader = ClassEntryReader()
                    for (entry in jar.entries()) {
                        if (!entry.name.endsWith(".class")) continue
                        val matched = reader.readMatches(jar, entry, candidates)
                        if (Thread.currentThread().isInterrupted) throw CancellationException()
                        if (matched) scan.parse(reader.copyBytes())
                    }
                }
            }
            val resolved = scan.resolve()
            if (identity != null) cache.write(identity, POINT_ID, CACHE_CODEC, resolved)
            return resolved
        }
    }

    private class Scan {
        private val classFile = ClassFile.of(
            ClassFile.DebugElementsOption.DROP_DEBUG,
            ClassFile.LineNumbersOption.DROP_LINE_NUMBERS,
        )
        private val bodies = mutableListOf<Body>()
        private val sheetLocals = mutableListOf<Member>()

        fun parse(bytes: ByteArray) {
            val type = classFile.parse(bytes)
            val owner = type.thisClass().asInternalName()
            for (method in type.methods()) {
                val code = method.code().orElse(null) ?: continue
                val descriptor = method.methodType().stringValue()
                if (descriptor == LOCAL && method.flags().has(AccessFlag.STATIC) &&
                    method.findAttribute(Attributes.signature()).orElse(null)?.signature()?.stringValue() == SHEET_LOCAL) {
                    sheetLocals += Member(owner, method.methodName().stringValue(), descriptor)
                }
                if (COMPOSER !in descriptor) continue
                val calls = mutableListOf<Call>()
                var trace: String? = null
                // Use CodeModel's streaming visitor instead of materializing its instruction list.
                code.forEach(java.util.function.Consumer { instruction ->
                    when (instruction) {
                        is InvokeInstruction -> {
                            // Keep every possible surface call (including wrong opcodes) for uniqueness checks.
                            val signature = instruction.type().stringValue()
                            if (!signature.endsWith(SURFACE_SUFFIX) && signature != LOCAL && signature != "()Z") return@Consumer
                            calls += Call(Member(instruction.owner().asInternalName(),
                                instruction.name().stringValue(), signature), instruction.opcode())
                        }
                        is ConstantInstruction.LoadConstantInstruction -> {
                            val text = (instruction.constantEntry() as? StringEntry)?.stringValue() ?: return@Consumer
                            val role = when {
                                text.startsWith(ROOT_TRACE) -> ROOT_TRACE
                                text.startsWith(CONTENT_TRACE) -> CONTENT_TRACE
                                else -> return@Consumer
                            }
                            if (trace != null && trace != role) throw IOException("Conflicting surface markers")
                            if (!method.flags().has(AccessFlag.STATIC)) throw IOException("Non-static surface")
                            trace = role
                        }
                        else -> Unit
                    }
                })
                if (trace != null || calls.isNotEmpty()) {
                    bodies += Body(Member(owner, method.methodName().stringValue(), descriptor), calls, trace)
                }
            }
        }

        fun resolve(): HostPlayerTarget {
            val surface = bodies.filter { it.trace == ROOT_TRACE && it.member.descriptor.endsWith(SURFACE_SUFFIX) }
                .unique("main surface").member
            val content = bodies.filter { it.trace == CONTENT_TRACE && it.member.owner == surface.owner }
                .unique("main surface content")
            val local = sheetLocals.filter { Call(it, Opcode.INVOKESTATIC) in content.calls }.unique("player sheet local")
            val expanded = content.calls.filter { it.opcode == Opcode.INVOKEVIRTUAL }
                .map { it.target }.filter { it.owner == SHEET && it.descriptor == "()Z" }
                .distinct().unique("expanded player")
            val caller = bodies.filter { it.member.owner != surface.owner }
                .flatMap { body -> body.calls.filter { it.target == surface }.map {
                    if (it.opcode != Opcode.INVOKESTATIC) throw IOException("Invalid surface invocation")
                    body.member.owner
                } }
                .unique("main surface call site")
            return HostPlayerTarget(surface, caller, local, expanded)
        }

        private fun <T> List<T>.unique(role: String): T =
            singleOrNull() ?: throw IOException("$role: expected one match, found $size")
    }
}
