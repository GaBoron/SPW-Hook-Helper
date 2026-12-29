package io.github.gaboron.spwhooks

import io.github.gaboron.spwhooks.lyrics.LyricRole
import io.github.gaboron.spwhooks.lyrics.LyricStructure

private enum class Voice { Translation, Background, Romanization, Main, Extra }
private class Syllable(val text: String, val startTime: Long, val endTime: Long)
private class Cell(val endTime: Long, val text: String, val syllables: List<Syllable>, val startTime: Long)
private class Line(
    val language: String?,
    val role: Voice,
    val endTime: Long,
    val lyricsCells: List<Cell>,
    val startTime: Long,
    val secondaryLines: List<Line>,
    val pureSubText: String?,
    val agent: String?,
)

fun checkLyricStructure() {
    val cell = Cell(45, "ab", listOf(Syllable("a", 10, 25), Syllable("b", 30, 45)), 10)
    val children = Voice.entries.map { Line("en", it, 50, listOf(cell), 5, emptyList(), null, "b") }
    val source = Line("ja", Voice.Main, 60, emptyList(), 1, children, "sub", "a")
    val row = LyricStructure(Line::class.java).read(source)
    check(row.agent == "a" && row.language == "ja" && row.pureSubText == "sub")
    check(row.startTime == 1L && row.endTime == 60L)
    check(row.secondaryLines.map { it.role } == listOf(
        LyricRole.Translation, LyricRole.Background, LyricRole.Romanization, LyricRole.Main, LyricRole.Unknown,
    ))
    val segment = row.secondaryLines.first().cells.single()
    check(segment.text == "ab" && segment.startTime == 10L && segment.endTime == 45L)
    check(segment.syllables.last().startTime == 30L)
    check(runCatching { LyricStructure(Cell::class.java) }.isFailure)
}
