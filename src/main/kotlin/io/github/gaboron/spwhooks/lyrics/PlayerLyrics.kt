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

    private val hooks = SpwHooks(loader)
    private val mediaId by lazy { hooks.resolve(SpwHooks.MEDIA_ID) }
    private val mediaTitle by lazy { hooks.resolve(SpwHooks.TITLE) }
    private val mediaArtist by lazy { hooks.resolve(SpwHooks.ARTIST) }
    private fun stringGetter(instance: Any, expected: String) = instance.javaClass.declaredMethods.single {
        !Modifier.isStatic(it.modifiers) &&
            it.parameterCount == 0 &&
            it.returnType == String::class.java &&
            it.invoke(instance) == expected
    }

    private val documentFactory: (String, List<Any>) -> Any by lazy {
        val type = document.returnType
        val simple = type.declaredConstructors.singleOrNull {
            it.parameterTypes.toList() == listOf(String::class.java, List::class.java)
        }
        if (simple != null) {
            simple.isAccessible = true
            return@lazy { text: String, rows: List<Any> -> simple.newInstance(text, rows) }
        }
        val defaultCtor = type.declaredConstructors.single { ctor ->
            val params = ctor.parameterTypes
            val maskIndex = defaultMaskIndex(params)
            maskIndex != null && maskIndex >= 2 &&
                params[0] == String::class.java && params[1] == List::class.java
        }
        defaultCtor.isAccessible = true
        val params = defaultCtor.parameterTypes
        val maskIndex = defaultMaskIndex(params)!!
        val mask = defaultMask(maskIndex, provided = 2)
        return@lazy { text: String, rows: List<Any> ->
            val args = arrayOfNulls<Any?>(params.size)
            args[0] = text
            args[1] = rows
            for (i in 2 until maskIndex) args[i] = defaultPrimitive(params[i])
            args[maskIndex] = mask
            defaultCtor.newInstance(*args)
        }
    }
    private val empty by lazy {
        val blank = documentFactory("", emptyList())
        val plain = documentFactory("text", emptyList())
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
        val cellCtor = cellType.declaredConstructors.singleOrNull {
            it.parameterTypes.toList() == listOf(
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                String::class.java,
            )
        } ?: cellType.constructors.single()
        cellCtor.isAccessible = true
        val cell = cellCtor.newInstance(10L, 20L, "main-text")
        val ctor = lineType.constructors.singleOrNull() ?: lineType.declaredConstructors.single { candidate ->
            val params = candidate.parameterTypes
            val maskIndex = defaultMaskIndex(params)
            maskIndex != null && maskIndex >= 4 &&
                params[0] == Long::class.javaPrimitiveType &&
                params[1] == Long::class.javaPrimitiveType &&
                params[2] == List::class.java &&
                params[3] == String::class.java
        }
        ctor.isAccessible = true
        val params = ctor.parameterTypes
        val maskIndex = defaultMaskIndex(params)
        val args = params.mapIndexed { index, param ->
            when {
                index == 0 -> 1L
                index == 1 -> 7L
                index == 2 -> listOf(cell)
                index == 3 -> "translation"
                index == maskIndex -> defaultMask(maskIndex, provided = 4)
                param == List::class.java -> emptyList<Any>()
                param == Boolean::class.javaPrimitiveType -> false
                param == Int::class.javaPrimitiveType -> 0xFFFF0
                else -> defaultPrimitive(param)
            }
        }
        ctor.newInstance(*args.toTypedArray())
    }
    private val lines by lazy {
        val probe = documentFactory("", listOf(sampleLine))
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

private fun defaultMaskIndex(params: Array<Class<*>>): Int? = when {
    params.size >= 2 &&
        params.last().name == "kotlin.jvm.internal.DefaultConstructorMarker" &&
        params[params.lastIndex - 1] == Int::class.javaPrimitiveType -> params.lastIndex - 1
    params.isNotEmpty() && params.last() == Int::class.javaPrimitiveType -> params.lastIndex
    else -> null
}

private fun defaultMask(maskIndex: Int, provided: Int): Int {
    val allBits = if (maskIndex >= 31) -1 else (1 shl maskIndex) - 1
    val providedBits = (1 shl provided) - 1
    return allBits and providedBits.inv()
}

private fun defaultPrimitive(type: Class<*>): Any? = when (type) {
    Boolean::class.javaPrimitiveType -> false
    Byte::class.javaPrimitiveType -> 0.toByte()
    Short::class.javaPrimitiveType -> 0.toShort()
    Int::class.javaPrimitiveType -> 0
    Long::class.javaPrimitiveType -> 0L
    Float::class.javaPrimitiveType -> 0f
    Double::class.javaPrimitiveType -> 0.0
    Char::class.javaPrimitiveType -> '\u0000'
    else -> null
}
