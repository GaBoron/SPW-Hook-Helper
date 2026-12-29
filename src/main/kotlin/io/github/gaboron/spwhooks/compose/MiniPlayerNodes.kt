package io.github.gaboron.spwhooks.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/** Live references for one layout pass. A null expanded flag means the state is unresolved. */
class MiniPlayerNodes<T : Any> internal constructor(
    val column: T,
    val title: T?,
    val artist: T?,
    val lyricsContainer: T?,
    val hints: T?,
    val timeRow: T?,
    val expanded: Boolean?
)

/** Read on the Compose UI thread after applyChanges. Never retains or modifies a host node. */
class MiniPlayerLocator : LayoutNodes() {
    private val fill = Modifier.fillMaxWidth()
    private val painter = Modifier.paint(ColorPainter(Color.Black)).javaClass
    private val tree = MiniPlayerTree<LayoutInfo>(
        children = { parent ->
            (children.invoke(parent) as List<*>).filterIsInstance<LayoutInfo>().filter { it.active }
        },
        text = {
            (semantics.invoke(it) as? SemanticsConfiguration)
                ?.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text
        },
        fills = { (read.invoke(it) as Modifier).any { element -> element == fill } },
        painted = { (read.invoke(it) as Modifier).any(painter::isInstance) }
    )

    private val LayoutInfo.active get() = isAttached && !isDeactivated

    fun locate(row: LayoutInfo): MiniPlayerNodes<LayoutInfo>? =
        if (row.active) tree.locate(row) else null

    /** Parent supplied by the MiniTimeText composable hook. */
    fun expandedTimeRow(parent: LayoutInfo): LayoutInfo? =
        if (parent.active) tree.timeRow(parent) else null
}

internal class MiniPlayerTree<T : Any>(
    private val children: (T) -> List<T>,
    private val text: (T) -> String?,
    private val fills: (T) -> Boolean,
    private val painted: (T) -> Boolean
) {
    private val clock = Regex("""\d+(?::\d{2})+""")

    private fun isTime(row: T): Boolean {
        val labels = children(row).mapNotNull(text)
        return labels.count { it == "/" } == 1 && labels.count(clock::matches) == 2 &&
            labels.all { it == "/" || clock.matches(it) }
    }

    fun timeRow(parent: T): T? = children(parent).singleOrNull(::isTime)

    // The cover owns a full-width info area. Follow layout wrappers up to the
    // title column, stopping before subtitle content (which may itself contain text).
    private fun columns(root: T): List<T> {
        val items = children(root)
        if (items.any { text(it) != null }) {
            return if (fills(root) && items.any { fills(it) && children(it).isNotEmpty() }) {
                listOf(root)
            } else emptyList()
        }
        return items.flatMap(::columns)
    }

    fun locate(row: T): MiniPlayerNodes<T>? {
        val (info, column) = children(row).flatMap(children).filter(fills).mapNotNull { area ->
            val matches = columns(area)
            if (matches.isEmpty()) null else area to matches.singleOrNull()
        }.singleOrNull() ?: return null
        // During a sheet transition keep only the stable observation point.
        if (column == null) return MiniPlayerNodes(info, null, null, null, null, null, null)

        val items = children(column)
        val title = items.singleOrNull { text(it) != null }
        // Keep the AnimatedContent slot itself: the lyric renderer replaces its
        // own subtree and modifier chain on each line change.
        val slots = items.filter { fills(it) && text(it) == null }.flatMap(children)
        val content = slots.flatMap(children)
        val time = content.filter(::isTime)
        val artists = content.filter { text(it) != null }
        val lyrics = content.filter { fills(it) && text(it) == null && children(it).isNotEmpty() }
        val container = lyrics.singleOrNull()?.let { line ->
            slots.singleOrNull { slot -> children(slot).any { it === line } }
        }
        val hints = content.singleOrNull { candidate ->
            val parts = children(candidate)
            !fills(candidate) && parts.any(painted) && parts.any { text(it) != null }
        }
        val expanded = when {
            time.isNotEmpty() && lyrics.isEmpty() -> true
            time.isEmpty() && (artists.isNotEmpty() || lyrics.isNotEmpty() || hints != null) -> false
            else -> null
        }
        return MiniPlayerNodes(
            info, title, artists.singleOrNull().takeIf { expanded == false },
            container, hints, time.singleOrNull(), expanded
        )
    }
}
