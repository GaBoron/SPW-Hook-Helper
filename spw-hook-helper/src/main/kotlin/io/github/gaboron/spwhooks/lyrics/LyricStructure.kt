package io.github.gaboron.spwhooks.lyrics

import io.github.gaboron.spwhooks.ModelFields
import java.lang.reflect.Field
import java.lang.reflect.ParameterizedType
import kotlin.metadata.isSecondary
import kotlin.metadata.jvm.KotlinClassMetadata

enum class LyricRole { Main, Translation, Romanization, Background, Unknown }

data class LyricSegment(
    val startTime: Long,
    val endTime: Long,
    val text: String,
    val syllables: List<LyricSegment> = emptyList(),
)

data class StructuredLyricLine(
    val startTime: Long,
    val endTime: Long,
    val cells: List<LyricSegment>,
    val role: LyricRole,
    val agent: String?,
    val language: String?,
    val secondaryLines: List<StructuredLyricLine>,
    val pureSubText: String?,
)

/** Constructor metadata survives renaming. Require a complete, unique argument-to-field mapping. */
private fun properties(type: Class<*>): Map<String, Field> {
    val metadata = KotlinClassMetadata.readLenient(type.getAnnotation(Metadata::class.java))
        as KotlinClassMetadata.Class
    val names = metadata.kmClass.constructors.single { !it.isSecondary }.valueParameters.map { it.name }
    val fields = ModelFields.constructorFields(type, null)
    check(names.size == fields.size && names.distinct().size == names.size)
    return names.zip(fields).toMap()
}

private fun Map<String, Field>.member(name: String, type: Class<*>) =
    getValue(name).also { check(it.type == type && it.trySetAccessible()) }

private fun Field.element() = (genericType as ParameterizedType).actualTypeArguments.single() as Class<*>

private class SegmentReader(type: Class<*>, cell: Boolean) {
    private val fields = properties(type)
    private val start = fields.member("startTime", Long::class.java)
    private val end = fields.member("endTime", Long::class.java)
    private val text = fields.member("text", String::class.java)
    private val syllables = if (cell) fields.member("syllables", List::class.java) else null
    private val child: SegmentReader? = syllables?.let { SegmentReader(it.element(), false) }

    fun read(value: Any): LyricSegment = LyricSegment(
        start.getLong(value), end.getLong(value), text.get(value) as String,
        if (child == null) emptyList() else (syllables!!.get(value) as List<*>).map { child.read(checkNotNull(it)) },
    )
}

class LyricStructure(lineType: Class<*>) {
    private val fields = properties(lineType)
    private val start = fields.member("startTime", Long::class.java)
    private val end = fields.member("endTime", Long::class.java)
    private val cells = fields.member("lyricsCells", List::class.java)
    private val segment = SegmentReader(cells.element(), true)
    private val sub = fields.member("pureSubText", String::class.java)
    private val agent = fields.member("agent", String::class.java)
    private val language = fields.member("language", String::class.java)
    private val secondary = fields.member("secondaryLines", List::class.java).also {
        check(it.element() == lineType)
    }
    private val role = fields.getValue("role").also { field ->
        check(field.type.isEnum && field.trySetAccessible())
        val names = field.type.enumConstants.map { (it as Enum<*>).name }
        check(names.containsAll(listOf("Main", "Translation", "Romanization", "Background")))
    }

    fun read(line: Any): StructuredLyricLine = read(line, 0)

    private fun read(line: Any, depth: Int): StructuredLyricLine {
        require(depth < 32)
        val name = (role.get(line) as Enum<*>).name
        return StructuredLyricLine(
            start.getLong(line), end.getLong(line),
            (cells.get(line) as List<*>).map { segment.read(checkNotNull(it)) },
            LyricRole.entries.find { it.name == name } ?: LyricRole.Unknown,
            agent.get(line) as String?, language.get(line) as String?,
            (secondary.get(line) as List<*>).map { read(checkNotNull(it), depth + 1) },
            sub.get(line) as String?,
        )
    }
}
