/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.timeline.actions

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

private val CONTAINER_TAGS = setOf("p", "div", "span")

/** The element this one ends with, looking inside plain containers and past line breaks and White_Space text. */
internal fun Element.trailingElement(): Element? {
    var last = lastContent()
    while (last != null && last.normalName() in CONTAINER_TAGS) last = last.lastContent()
    return last
}

/** Removes this element from the end of [body] with the line breaks and spaces around it. */
internal fun Element.removeFromEndOf(body: Element) {
    var node: Node? = this
    while (node != null) {
        val parent = node.parent()
        node.removeIgnorableSiblings()
        node.remove()
        // A container left with only line breaks and spaces would still take a line, so it goes too.
        node = parent?.takeIf { it != body && it.childNodes().all { child -> child.isIgnorable() } }
    }
}

// The last child other than line breaks and White_Space text, when that child is an element.
private fun Element.lastContent(): Element? = childNodes().lastOrNull { !it.isIgnorable() } as? Element

private fun Node.removeIgnorableSiblings() {
    generateSequence { nextSibling()?.takeIf { it.isIgnorable() } }.forEach { it.remove() }
    generateSequence { previousSibling()?.takeIf { it.isIgnorable() } }.forEach { it.remove() }
    (previousSibling() as? TextNode)?.let { it.text(it.wholeText.trimEndWhiteSpace()) }
}

private fun Node.isIgnorable(): Boolean = this is TextNode && wholeText.isWhiteSpaceOnly() || this is Element && normalName() == "br"
