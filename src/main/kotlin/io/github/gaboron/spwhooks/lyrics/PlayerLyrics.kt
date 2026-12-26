package io.github.gaboron.spwhooks.lyrics

import java.lang.classfile.ClassFile
import java.lang.classfile.Opcode
import java.lang.classfile.Instruction
import java.lang.classfile.instruction.FieldInstruction
import java.lang.classfile.instruction.LoadInstruction

import io.github.gaboron.spwhooks.SpwHooks
import com.xuncorp.spw.workshop.api.WorkshopApi
import kotlinx.coroutines.flow.StateFlow
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType

/** SPW keeps the previous song's lyrics available while loading the next document. */
object PlayerLyrics {
    private val loader = WorkshopApi::class.java.classLoader
    private val monitor = loader.loadClass("com.xuncorp.voxzen.service.PlaybackMonitor")
    private val controller = loader.loadClass(SpwHooks.CONTROLLER)
    private val service = controller.methods.single { it.name.substringBefore('$') == "getService" }
    private val lyrics = service.returnType.methods.single { it.name.substringBefore('$') == "getLyricsContent" }
    private val contentType = loader.loadClass("com.xuncorp.voxzen.service.PlaybackLyricsContent")
    private val sourceId = contentType.getMethod("getSourceId")
    private val document = contentType.getMethod("getDocument")

    // SPW renames these getters between builds. Probe with distinct constructor arguments.
    private val itemType = loader.loadClass("com.xuncorp.pisces.PiscesMediaItem")
    private val sample = itemType.constructors.single().newInstance("source", "title", "artist", "", "", "")
    private val mediaId = stringGetter(sample, "source")
    private val mediaTitle by lazy { stringGetter(sample, "title") }
    private val mediaArtist by lazy { stringGetter(sample, "artist") }
    private fun stringGetter(instance: Any, expected: String) = instance.javaClass.declaredMethods.single {
        !Modifier.isStatic(it.modifiers) &&
            it.parameterCount == 0 &&
            it.returnType == String::class.java &&
            it.invoke(instance) == expected
    }

    private val documentCtor by lazy {
        document.returnType.getConstructor(String::class.java, List::class.java)
    }
    private val empty by lazy {
        val blank = documentCtor.newInstance("", emptyList<Any>())
        val plain = documentCtor.newInstance("text", emptyList<Any>())
        document.returnType.declaredMethods.single {
            !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 0 &&
                it.returnType == Boolean::class.java &&
                it.invoke(blank) == true &&
                it.invoke(plain) == false
        }
    }
    private val lineType by lazy {
        (monitor.getMethod("getLyricsLine").genericReturnType as ParameterizedType)
            .actualTypeArguments.single() as Class<*>
    }
    private val sampleLine by lazy {
        val typedCtor = lineType.declaredConstructors.single {
            it.genericParameterTypes.size >= 3 && it.genericParameterTypes[2] is ParameterizedType
        }
        val cellType = (typedCtor.genericParameterTypes[2] as ParameterizedType)
            .actualTypeArguments.single() as Class<*>
        val cell = cellType.constructors.single().newInstance(10L, 20L, "main-text")
        val ctor = lineType.constructors.single()
        val args = ctor.parameterTypes.mapIndexed { index, param ->
            when {
                index == 0 -> 1L
                index == 1 -> 7L
                index == 2 -> listOf(cell)
                index == 3 -> "translation"
                param == List::class.java -> emptyList<Any>()
                param == Boolean::class.javaPrimitiveType -> false
                param == Int::class.javaPrimitiveType -> 0xFFFF0
                else -> null
            }
        }
        ctor.newInstance(*args.toTypedArray())
    }
    private val lines by lazy {
        val probe = documentCtor.newInstance("", listOf(sampleLine))
        document.returnType.declaredMethods.single {
            !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 0 &&
                it.returnType == List::class.java &&
                (it.invoke(probe) as? List<*>)?.singleOrNull() === sampleLine
        }
    }
    // Some lines expose both source and derived timestamps with identical sample values.
    // Only trust direct writes from the two constructor arguments.
    private val timestamps by lazy {
        val owner = lineType.name.replace('.', '/')
        val bytes = checkNotNull(loader.getResourceAsStream("$owner.class")).use { it.readBytes() }
        val assignments = ClassFile.of().parse(bytes).methods()
            .filter { it.methodName().equalsString("<init>") && it.methodType().stringValue().startsWith("(JJ") }
            .flatMap { it.code().orElseThrow().elementList().filterIsInstance<Instruction>().windowed(3) }
        fun timestamp(slot: Int, expected: Long): java.lang.reflect.Field {
            val write = assignments.single { (receiver, value, field) ->
                receiver is LoadInstruction && receiver.slot() == 0 &&
                    value is LoadInstruction && value.slot() == slot &&
                    field is FieldInstruction && field.opcode() == Opcode.PUTFIELD &&
                    field.owner().asInternalName() == owner && field.type().equalsString("J")
            }.last() as FieldInstruction
            return lineType.getDeclaredField(write.name().stringValue()).apply {
                check(trySetAccessible() && getLong(sampleLine) == expected)
            }
        }
        timestamp(1, 1L) to timestamp(3, 7L)
    }
    private val mainText by lazy { stringGetter(sampleLine, "main-text") }

    fun media() = observe("getMediaItem")
    fun lyricsTime() = observe("getLyricsTime")
    fun currentLine() = observe("getLyricsLine")
    private fun observe(name: String) = monitor.getMethod(name).invoke(monitor.getField("INSTANCE").get(null)) as StateFlow<*>

    // Access the controller only once media is present, so we don't start the audio service.
    fun content() = lyrics.invoke(service.invoke(controller.getField("INSTANCE").get(null))) as StateFlow<*>

    fun trackId(item: Any) = mediaId.invoke(item) as String
    fun title(item: Any) = mediaTitle.invoke(item) as String
    fun artist(item: Any) = mediaArtist.invoke(item) as String

    private fun documentFor(id: String, result: Any?): Any? =
        if (result != null && sourceId.invoke(result) == id) document.invoke(result) else null

    fun isEmpty(id: String, result: Any?): Boolean? =
        documentFor(id, result)?.let { empty.invoke(it) as Boolean }

    fun currentText(item: Any, result: Any?, line: Any?): String? {
        if (line == null) return null
        val loaded = documentFor(trackId(item), result) ?: return null
        // The document and active line are published separately, including on lyrics reload.
        if (line !in lines.invoke(loaded) as List<*>) return null
        return (mainText.invoke(line) as String).trim().takeIf { it.isNotEmpty() }
    }

    fun timedLines(id: String, result: Any?): List<TimedLyricLine> {
        val loaded = documentFor(id, result) ?: return emptyList()
        val items = lines.invoke(loaded) as List<*>
        return items.mapNotNull { item ->
            if (item == null) return@mapNotNull null
            TimedLyricLine(
                startTime = timestamps.first.getLong(item),
                endTime = timestamps.second.getLong(item),
                text = (mainText.invoke(item) as String).trim(),
            )
        }.sortedBy { it.startTime }
    }
}

data class TimedLyricLine(val startTime: Long, val endTime: Long, val text: String)
