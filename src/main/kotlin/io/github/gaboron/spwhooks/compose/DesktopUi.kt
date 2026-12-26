package io.github.gaboron.spwhooks.compose

import androidx.compose.runtime.Composer
import io.github.gaboron.spwhooks.HookPointCache
import java.lang.classfile.ClassFile
import java.lang.classfile.MethodModel
import java.lang.classfile.instruction.ConstantInstruction
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.invoke.MethodType
import java.lang.reflect.Method
import java.net.JarURLConnection
import java.util.jar.JarFile

class Site(val method: Method, val caller: String) {
    val parameters = method.parameterTypes.takeWhile { it != Composer::class.java }.map { it.name }
}

class DesktopUi @JvmOverloads constructor(
    host: Class<*>,
    private val section: String = "main",
    cache: HookPointCache = HookPointCache.disabled(),
) {
    private val loader = host.classLoader
    val methods: List<MethodModel>

    init {
        val resource = checkNotNull(host.getResource("/" + host.name.replace('.', '/') + ".class"))
        val connection = resource.openConnection() as JarURLConnection
        connection.useCaches = false
        val identity = cache.identityOf(host)
        methods = connection.jarFile.use { jar -> desktopMethods(jar, cache, identity) }
    }

    fun marked(name: String): MethodModel {
        val marker = "com.xuncorp.voxzen.ui.$section.$name ("
        return methods.singleOrNull { method ->
            method.code().get().any { it is ConstantInstruction && it.constantValue().toString().startsWith(marker) }
        } ?: error("找不到唯一的 SPW 界面入口 $name")
    }

    private fun resolve(owner: String, name: String, descriptor: String): Method {
        val type = MethodType.fromMethodDescriptorString(descriptor, loader)
        return Class.forName(owner.replace('/', '.'), false, loader)
            .getDeclaredMethod(name, *type.parameterArray()).also { check(it.trySetAccessible()) }
    }
    fun MethodModel.target() = resolve(owner(), methodName().stringValue(), methodType().stringValue())
    fun InvokeInstruction.target() = resolve(owner().asInternalName(), name().stringValue(), type().stringValue())

    fun MethodModel.owner() = parent().get().thisClass().asInternalName()
    fun MethodModel.calls() = code().get().filterIsInstance<InvokeInstruction>()

    private fun desktopMethods(
        jar: JarFile,
        cache: HookPointCache,
        identity: HookPointCache.HostIdentity?,
    ): List<MethodModel> {
        val parser = ClassFile.of()
        val prefix = "com.xuncorp.voxzen.ui.$section."
        val pointId = "compose.desktopUi.$section"
        if (identity != null) {
            val cachedEntries = cache.read(identity, pointId, ENTRY_LIST_CODEC)
            if (cachedEntries != null) {
                val parsed = parseCachedEntries(jar, parser, prefix, cachedEntries)
                if (parsed != null) return parsed
                cache.invalidate(pointId)
            }
        }
        // These desktop surfaces are relocated into Compose UI in SPW.
        val directory = when (section) {
            "main", "player.popup", "player.queue", "screen.audioengine",
            "screen.track", "screen.artist", "screen.album" -> "androidx/compose/ui/"
            else -> prefix.replace('.', '/')
        }
        val matchedEntries = mutableListOf<String>()
        val result = mutableListOf<MethodModel>()
        for (entry in jar.entries()) {
            if (!entry.name.startsWith(directory) || !entry.name.endsWith(".class") ||
                entry.name.lastIndexOf('/') != directory.lastIndex || '$' in entry.name) continue
            val bytes = jar.getInputStream(entry).use { it.readBytes() }
            if (prefix in bytes.toString(Charsets.ISO_8859_1)) {
                matchedEntries += entry.name
                result += parser.parse(bytes).methods().filter { it.code().isPresent }
            }
        }
        if (identity != null && matchedEntries.isNotEmpty()) {
            cache.write(identity, pointId, ENTRY_LIST_CODEC, matchedEntries)
        }
        return result
    }

    private fun parseCachedEntries(
        jar: JarFile,
        parser: ClassFile,
        prefix: String,
        entries: List<String>,
    ): List<MethodModel>? {
        val result = mutableListOf<MethodModel>()
        for (name in entries) {
            val entry = jar.getJarEntry(name) ?: return null
            val bytes = jar.getInputStream(entry).use { it.readBytes() }
            if (prefix !in bytes.toString(Charsets.ISO_8859_1)) return null
            result += parser.parse(bytes).methods().filter { it.code().isPresent }
        }
        return result
    }

    private companion object {
        val ENTRY_LIST_CODEC = object : HookPointCache.Codec<List<String>> {
            override fun encode(value: List<String>, out: MutableMap<String, String>) =
                HookPointCache.putStringList(out, "entries", value)

            override fun decode(input: Map<String, String>): List<String> =
                HookPointCache.readStringList(input, "entries", 1, 256).also { entries ->
                    require(entries.all { it.endsWith(".class") && it.length <= 1024 })
                }
        }
    }
}
