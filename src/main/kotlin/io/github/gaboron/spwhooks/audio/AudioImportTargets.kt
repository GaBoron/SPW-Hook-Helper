package io.github.gaboron.spwhooks.audio

import io.github.gaboron.spwhooks.SpwHooks
import io.github.gaboron.spwhooks.AudioHooks
import java.io.File
import java.lang.classfile.ClassFile
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/** Resolve SPW's relocated methods from their stable callers, without initializing UI classes. */
open class AudioImportTargets(protected val loader: ClassLoader) {
    private fun load(name: String) = Class.forName(name, false, loader)

    private fun calls(owner: Class<*>, name: String): List<InvokeInstruction> {
        val resource = "/" + owner.name.replace('.', '/') + ".class"
        val bytes = checkNotNull(owner.getResourceAsStream(resource)).use { it.readBytes() }
        return ClassFile.of().parse(bytes).methods().single { it.methodName().equalsString(name) }
            .code().get().filterIsInstance<InvokeInstruction>()
    }

    private fun InvokeInstruction.target(vararg parameters: Class<*>): Method =
        load(owner().asInternalName().replace('/', '.')).getMethod(name().stringValue(), *parameters)
            .also { check(Modifier.isStatic(it.modifiers)) }

    // File picker, direct import, drag and drop, and folder scans share this filtered list.
    val extensions = calls(load("com.xuncorp.voxzen.desktop.LinuxPortalAppIdentity"), "<clinit>")
        .single { it.type().equalsString("()Ljava/util/List;") && it.owner().asInternalName().startsWith("androidx/") }
        .target().also { method ->
            check(method.returnType == List::class.java)
            check(method.declaringClass.declaredMethods.any {
                it.parameterTypes.contentEquals(arrayOf(File::class.java)) && it.returnType == Sequence::class.java
            })
        }

    val stream = SpwHooks(loader).resolve(AudioHooks.FILE_STREAM)
    protected val vri = load("com.xuncorp.spc.v.Vri")
    // SPW 1.21+ scans tracks through scanAudioTag; readAudioTag also delegates to it.
    val tag = load("com.xuncorp.voxzen.tag.TagParser").declaredMethods.single {
        it.name.substringBefore('$') == "scanAudioTag" &&
            it.parameterTypes.contentEquals(arrayOf(vri))
    }.apply { isAccessible = true }
    protected val path = calls(tag.declaringClass, tag.name).single {
        it.owner().asInternalName().startsWith("androidx/") &&
            it.type().equalsString("(Lcom/xuncorp/spc/v/Vri;)Ljava/lang/String;")
    }.target(vri)
    protected val scanTag = tag.returnType.getMethod("getTag")
    protected val tagType = scanTag.returnType
    protected val createScan = tag.returnType.getConstructor(tagType, Boolean::class.java)
    protected val duration = tagType.getMethod("getDuration")
    protected val replayGain = load("com.xuncorp.voxzen.data.entity.ReplayGain").getConstructor().newInstance()
    protected val createTag = tagType.getConstructor(
        String::class.java, String::class.java, String::class.java, String::class.java, String::class.java,
        Int::class.java, Int::class.java, Boolean::class.java,
        Long::class.java, Long::class.java, Long::class.java, Long::class.java,
        Int::class.java, Int::class.java, Float::class.java, replayGain.javaClass
    )
}
