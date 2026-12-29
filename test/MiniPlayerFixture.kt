package io.github.gaboron.spwhooks

import io.github.gaboron.spwhooks.compose.MiniPlayerTree

private class Node(
    vararg items: Node,
    val text: String? = null,
    val fill: Boolean = false,
    val icon: Boolean = false
) {
    val children = items.toMutableList()
}

fun checkMiniPlayer() {
    val tree = MiniPlayerTree<Node>({ it.children }, Node::text, Node::fill, Node::icon)
    val artist = Node(text = "artist")
    val title = Node(text = "title")
    val slot = Node(artist)
    val animated = Node(slot, fill = true)
    val column = Node(animated, Node(), Node(), title, fill = true)
    val info = Node(Node(Node(column)), fill = true)
    val cover = Node(Node(), info, Node())
    val row = Node(Node(), cover, Node())
    fun match() = checkNotNull(tree.locate(row))
    check(match().column === info && match().title === title)
    check(match().artist === artist && match().expanded == false)

    val hints = Node(Node(icon = true), Node(text = "menu"))
    animated.children.add(Node(hints))
    check(match().hints === hints && match().artist === artist)
    slot.children.clear()
    check(match().artist == null && match().hints === hints)
    animated.children.removeLast()
    val replacement = Node(text = "artist")
    slot.children.add(replacement)
    check(match().artist === replacement)
    slot.children.add(artist)
    check(match().artist == null && match().title === title)
    slot.children.clear()

    val lyrics = Node(Node(Node(text = "fallback")), fill = true)
    slot.children.add(lyrics)
    check(match().lyricsContainer === slot && match().artist == null)
    lyrics.children[0] = Node(Node(text = "next"))
    check(match().lyricsContainer === slot)

    val time = Node(Node(text = "1:02:03"), Node(text = "/"), Node(text = "2:10:00"))
    slot.children.clear()
    slot.children.addAll(listOf(time, replacement))
    check(match().expanded == true && match().timeRow === time)
    check(match().artist == null && match().hints == null && tree.timeRow(slot) === time)
    info.children.add(Node(Node(Node(animated, title, fill = true))))
    check(match().title == null && match().expanded == null)
    info.children.removeLast()
    cover.children.add(Node(column, fill = true))
    check(tree.locate(row) == null)
}
