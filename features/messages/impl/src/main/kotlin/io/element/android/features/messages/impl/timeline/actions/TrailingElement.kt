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

internal fun Element.trailingElement(): Element? {
    var last = lastContent()
    while (last != null && last.normalName() in CONTAINER_TAGS) last = last.lastContent()
    return last
}

internal fun Element.removeFromEndOf(body: Element) {
    var node: Node? = this
    while (node != null) {
        val parent = node.parent()
        node.removeIgnorableSiblings()
        node.remove()
        // Remove containers left with only whitespace and line breaks. They would render as empty lines.
        node = parent?.takeIf { it != body && it.childNodes().all { child -> child.isIgnorable() } }
    }
}

private fun Element.lastContent(): Element? = childNodes().lastOrNull { !it.isIgnorable() } as? Element

private fun Node.removeIgnorableSiblings() {
    generateSequence { nextSibling()?.takeIf { it.isIgnorable() } }.forEach { it.remove() }
    generateSequence { previousSibling()?.takeIf { it.isIgnorable() } }.forEach { it.remove() }
    (previousSibling() as? TextNode)?.let { it.text(it.wholeText.trimEndWhiteSpace()) }
}

private fun Node.isIgnorable(): Boolean = this is TextNode && wholeText.isWhiteSpaceOnly() || this is Element && normalName() == "br"
