/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.tests.testutils

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every text and accessibility label drawn now, in every window, as a screen reader gets them.
 * Texts under clearAndSetSemantics are not in the tree: screen readers get the description that replaces them.
 */
fun SemanticsNodeInteractionsProvider.drawnTexts(): List<String> = buildList {
    val nodes = onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true)
        .fetchSemanticsNodes(atLeastOneRootRequired = false)
    for (node in nodes) {
        val config = node.config
        config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
        config.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
        config.getOrNull(SemanticsProperties.ContentDescription)?.let { addAll(it) }
        config.getOrNull(SemanticsProperties.StateDescription)?.let { add(it) }
        config.getOrNull(SemanticsProperties.PaneTitle)?.let { add(it) }
        config.getOrNull(SemanticsProperties.Error)?.let { add(it) }
        config.getOrNull(SemanticsActions.OnClick)?.label?.let { add(it) }
        config.getOrNull(SemanticsActions.OnLongClick)?.label?.let { add(it) }
        config.getOrNull(SemanticsActions.CustomActions)?.forEach { add(it.label) }
    }
}.filter { it.isNotBlank() }

/**
 * Finds what was left in English on a screen that should be in another language, by the app's own texts in the resource files of
 * every module. A text the app has in English and differently or not at all in the language, an English month or weekday, a 12-hour
 * time or an amount written the English way is English.
 */
class AppLanguageCheck private constructor(
    private val englishTexts: Set<String>,
    private val englishTemplates: List<Pair<String, Regex>>,
    private val englishPhrases: List<String>,
) {
    /** Why [text] is English, or null when it is not. */
    fun englishIn(text: String): String? {
        val parts = listOf(text) + text.lines().filter { it.isNotBlank() && it != text }
        parts.firstOrNull { it in englishTexts }?.let { return "the app's English text \"$it\"" }
        for (part in parts) {
            englishTemplates.firstOrNull { (_, regex) -> regex.matches(part) }?.let { return "the app's English text \"${it.first}\"" }
        }
        englishPhrases.firstOrNull { text.containsWords(it) }?.let { return "contains the app's English text \"$it\"" }
        ENGLISH_DATE.find(text)?.let { return "an English date or time, \"${it.value}\"" }
        ENGLISH_AMOUNT.find(text)?.let { return "an amount written the English way, \"${it.value}\"" }
        return null
    }

    companion object {
        /** Brazilian Portuguese, the language these tests give the cards. Android takes a text missing in values-pt-rBR from values-pt. */
        val brazilianPortuguese: AppLanguageCheck by lazy { load(setOf("values-pt-rBR", "values-pt"), baselineLocale = "pt-rBR") }

        private val FORMAT = Regex("""%(\d+\$)?[-#+0,(]*\d*(\.\d+)?[sdfxXeEgGcbo@]|%%""")

        // Jan, Mar, Jun, Jul and Nov are left out, as Portuguese abbreviates those months the same way.
        private val ENGLISH_DATE = Regex(
            """\b(January|February|March|April|May|June|July|August|September|October|November|December|""" +
                """Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday|Feb|Apr|Aug|Sept?|Oct|Dec|Mon|Tue|Wed|Thu|Fri|Sat|Sun)\b|""" +
                """\d[\s\u00A0\u202F]?[AP]M\b"""
        )

        // A comma between thousands, or a point before cents, as in 1,234.50.
        private val ENGLISH_AMOUNT = Regex("""\d,\d{3}(?!\d)|\d\.\d{2}(?![\d.])""")
        private val SKIPPED_FOLDERS = setOf("build", ".git", ".gradle", ".idea", ".kotlin", "node_modules", "screenshots", "tmp")
        private const val PHRASE_WORDS = 3

        /** The keys tools/scripts/translations-baseline.txt records as the same word or a name in [locale], which then keep the English text. */
        private fun sameInLanguage(root: File, locale: String): Set<String> =
            File(root, "tools/scripts/translations-baseline.txt").readLines()
                .map { it.trim() }
                .filter { it.startsWith("$locale:") }
                .map { it.removePrefix("$locale:") }
                .toSet()

        private fun load(folders: Set<String>, baselineLocale: String): AppLanguageCheck {
            val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
            val english = HashMap<String, MutableSet<String>>()
            val translated = HashMap<String, MutableSet<String>>()
            root.walkTopDown()
                .onEnter { it.name !in SKIPPED_FOLDERS }
                .filter { it.isFile && it.extension == "xml" && it.parentFile?.parentFile?.name == "res" }
                .forEach { file ->
                    when (file.parentFile?.name) {
                        "values" -> readStrings(file, english)
                        in folders -> readStrings(file, translated)
                    }
                }
            check(english.isNotEmpty() && translated.isNotEmpty()) { "No texts found under $root" }
            // A text that is also one of the translations is correct in the language too, such as a name or a borrowed word.
            val translatedValues = translated.values.flatten().toSet()
            val sameWords = sameInLanguage(root, baselineLocale)
            // A key the language lacks falls back to English.
            val englishOnly = english
                .filterKeys { it !in sameWords }
                .flatMap { (key, values) -> values.filter { value -> translated[key]?.contains(value) != true } }
                .filter { it !in translatedValues && FORMAT.replace(it, "").count(Char::isLetter) >= 2 }
                .toSet()
            val (templates, texts) = englishOnly.partition { FORMAT.containsMatchIn(it) }
            return AppLanguageCheck(
                englishTexts = texts.toSet(),
                englishTemplates = templates.map { it to templateRegex(it) },
                englishPhrases = texts.filter { it.split(' ').size >= PHRASE_WORDS },
            )
        }

        private fun readStrings(file: File, into: MutableMap<String, MutableSet<String>>) {
            val children = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
            for (index in 0 until children.length) {
                val element = children.item(index) as? Element ?: continue
                val values = into.getOrPut(element.getAttribute("name"), ::HashSet)
                when {
                    element.tagName == "string" && element.getAttribute("translatable") != "false" -> values += androidText(element.textContent)
                    element.tagName == "plurals" -> element.getElementsByTagName("item").let { items ->
                        for (item in 0 until items.length) values += androidText(items.item(item).textContent)
                    }
                }
            }
        }

        /** A resource text as Android shows it: quotes removed, escapes resolved and spaces outside quotes collapsed. */
        private fun androidText(raw: String): String {
            val text = StringBuilder()
            var isQuoted = false
            var index = 0
            while (index < raw.length) {
                val char = raw[index]
                when {
                    char == '\\' && index + 1 < raw.length -> {
                        index += 1
                        when (val escaped = raw[index]) {
                            'n' -> text.append('\n')
                            't' -> text.append('\t')
                            'u' -> raw.substring(index + 1, minOf(index + 5, raw.length)).toIntOrNull(16)?.let {
                                text.append(it.toChar())
                                index += 4
                            }
                            else -> text.append(escaped)
                        }
                    }
                    char == '"' -> isQuoted = !isQuoted
                    !isQuoted && char.isWhitespace() -> if (text.isNotEmpty() && !text.last().isWhitespace()) text.append(' ')
                    else -> text.append(char)
                }
                index += 1
            }
            return text.toString().trim()
        }

        private fun templateRegex(template: String): Regex {
            val pattern = StringBuilder()
            var start = 0
            for (match in FORMAT.findAll(template)) {
                pattern.append(Regex.escape(template.substring(start, match.range.first)))
                pattern.append(if (match.value == "%%") Regex.escape("%") else "(.+?)")
                start = match.range.last + 1
            }
            pattern.append(Regex.escape(template.substring(start)))
            return Regex(pattern.toString(), RegexOption.DOT_MATCHES_ALL)
        }

        private fun String.containsWords(phrase: String): Boolean {
            var index = indexOf(phrase)
            while (index >= 0) {
                val isWholeWords = getOrNull(index - 1)?.isLetter() != true && getOrNull(index + phrase.length)?.isLetter() != true
                if (isWholeWords) return true
                index = indexOf(phrase, index + 1)
            }
            return false
        }
    }
}

/** What a test drew in each of its cases, failing once at the end with every English text in every case. */
class DrawnLanguageReport(private val check: AppLanguageCheck) {
    private val findings = mutableListOf<String>()
    private val counts = mutableListOf<String>()

    fun add(case: String, texts: List<String>) {
        counts += "$case: ${texts.size}"
        if (texts.isEmpty()) findings += "$case: nothing was drawn"
        texts.distinct().forEach { text -> check.englishIn(text)?.let { findings += "$case: \"$text\" is $it" } }
    }

    fun assertNoEnglish() {
        check(counts.isNotEmpty()) { "No case was drawn" }
        if (findings.isNotEmpty()) {
            throw AssertionError(
                "${findings.size} English texts or empty cases:\n" + findings.joinToString("\n") +
                    "\n\nTexts drawn per case:\n" + counts.joinToString("\n")
            )
        }
    }
}
