/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class ChatThemeContentTest {
    private val fixtures = Json.parseToJsonElement(
        ChatThemeContentTest::class.java.classLoader!!.getResource("chat-theme-edit-fixtures.json")!!.readText()
    ).jsonObject

    @Test
    fun `every shared edit case writes the expected content`() {
        val cases = fixtures.getValue("cases").jsonArray.map { it.jsonObject }

        assertThat(cases).isNotEmpty()
        cases.forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val current = case["current_json"]?.jsonPrimitive?.content ?: case["current"]?.takeUnless { it is JsonNull }?.toString()
            val edit = case.getValue("edit").jsonObject.toEdit()
            val expected = ChatThemeContent.canonical(case.getValue("expected"))
            val room = ChatThemeEditTarget.Room(ChatThemeDefaultContent(case["default"]?.takeUnless { it is JsonNull }?.toString()))
            val targets = when (case["target"]?.jsonPrimitive?.contentOrNull) {
                "room" -> listOf(room)
                null -> listOf(room, ChatThemeEditTarget.AccountData)
                else -> error("Unknown target in $name")
            }
            targets.forEach { target ->
                assertWithMessage("$name ($target)").that(ChatThemeContent.applyEdit(current, edit, target)).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `every shared identity case matches`() {
        val cases = fixtures.getValue("identity_cases").jsonArray.map { it.jsonObject }

        assertThat(cases).isNotEmpty()
        cases.forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val identity = case["content_json"]?.jsonPrimitive?.content?.let { ChatThemeContent.identity(it) }
                ?: ChatThemeContent.identity(case.getValue("content"))
            case["expected"]?.let { assertWithMessage(name).that(identity).isEqualTo(it.jsonPrimitive.content) }
            case["same_as"]?.let { assertWithMessage("$name, same as").that(identity).isEqualTo(ChatThemeContent.identity(it)) }
            case["differs_from"]?.let { assertWithMessage("$name, differs from").that(identity).isNotEqualTo(ChatThemeContent.identity(it)) }
        }
    }

    @Test
    fun `the default's photo seen only on this device is not copied into a chat`() {
        val default = ChatThemeDefaultContent("""{"bubble":"blue","kind":"preset","preset":"sky","v":1}""", showsLocalPhoto = true)

        val written = ChatThemeContent.applyEdit(null as String?, ChatThemeEdit.Bubbles(ChatBubbleColor.Green, null), ChatThemeEditTarget.Room(default))

        assertThat(written).isEqualTo("""{"bubble":"green","kind":"none","v":1}""")
    }

    @Test
    fun `content that shows no theme is a chat's own, and a default photo is one even where it cannot show`() {
        assertThat(ChatThemeContent.hasContent(null)).isFalse()
        assertThat(ChatThemeContent.hasContent("{}")).isFalse()
        assertThat(ChatThemeContent.hasContent("""{"kind":"hologram","v":1}""")).isTrue()

        assertThat(ChatThemeContent.hasPhoto(ChatThemeDefaultContent())).isFalse()
        assertThat(ChatThemeContent.hasPhoto(ChatThemeDefaultContent("""{"bubble":"blue","kind":"preset","preset":"sky","v":1}"""))).isFalse()
        assertThat(ChatThemeContent.hasPhoto(ChatThemeDefaultContent("""{"kind":"preset","preset":"sky","v":1}""", showsLocalPhoto = true))).isTrue()
        assertThat(ChatThemeContent.hasPhoto(ChatThemeDefaultContent("""{"fallback_preset":"sky","kind":"photo","v":2}"""))).isTrue()
        assertThat(ChatThemeContent.hasPhoto(ChatThemeDefaultContent("""{"kind":"preset","photo":{},"preset":"sky","v":1}"""))).isTrue()
    }

    @Test
    fun `no wallpaper and no bubbles is written as empty content, also when the version was written with a decimal point`() {
        val current = """{"bubble":"green","kind":"none","v":1.0}"""

        val written = ChatThemeContent.applyEdit(current, ChatThemeEdit.Bubbles(null, null), ChatThemeEditTarget.AccountData)

        assertThat(written).isEqualTo("{}")
    }

    @Test
    fun `a full theme is written as the encoder writes it, and removing writes empty content`() {
        val theme = ChatTheme(ChatBackground.Preset(ChatBackgroundPreset.Dawn), ChatBubbleColor.Blue)
        val current = """{"art":"future-artwork","kind":"art","v":1}"""

        val asTheme = ChatThemeContent.applyEdit(current, ChatThemeEdit.Theme(theme), ChatThemeEditTarget.AccountData)
        val removed = ChatThemeContent.applyEdit(current, ChatThemeEdit.Remove, ChatThemeEditTarget.AccountData)

        assertThat(asTheme).isEqualTo(ChatBackgroundCodec.encode(theme))
        assertThat(removed).isEqualTo("{}")
    }

    @Test
    fun `only a photo on the server can be written`() {
        assertThat(ChatThemeContent.isWritable("{}")).isTrue()
        assertThat(ChatThemeContent.isWritable(ChatBackgroundCodec.encode(ChatTheme(aPhoto("mxc://gua.global/photo"))))).isTrue()
        assertThat(ChatThemeContent.isWritable(ChatBackgroundCodec.encode(ChatTheme(aPhoto("file:///data/photo.jpg"))))).isFalse()
        assertThat(ChatThemeContent.isWritable("""{"kind":"photo","photo":{"url":"https://example.org/photo.jpg"},"v":1}""")).isFalse()
        assertThat(ChatThemeContent.isWritable("""{"kind":"photo","photo":"mxc://gua.global/photo","v":1}""")).isFalse()
    }

    @Test
    fun `content shown otherwise than stored is not understood`() {
        assertThat(ChatBackgroundCodec.isUnderstood(null)).isTrue()
        assertThat(ChatBackgroundCodec.isUnderstood("{}")).isTrue()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"bubble":"magenta","kind":"none","v":1}""")).isTrue()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"kind":"preset","preset":"sky","v":1.0}""")).isTrue()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"art":"photo-yukon-sun","fallback_preset":"sky","kind":"art","v":1}""")).isTrue()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"art":"photo-yukon-sun","fallback_preset":"sky","kind":"art","v":2}""")).isFalse()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"art":"river-bends","fallback_preset":"mint","kind":"art","v":1}""")).isFalse()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"art":"future-artwork","fallback_preset":"night","kind":"art","v":1}""")).isFalse()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"kind":"hologram","v":1}""")).isFalse()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"kind":"preset","preset":"sky","v":2}""")).isFalse()
        assertThat(ChatBackgroundCodec.isUnderstood("""{"kind":"photo","photo":{"url":"https://example.org/photo.jpg"},"v":1}""")).isFalse()
    }
}

private fun JsonObject.toEdit(): ChatThemeEdit {
    get("bubbles")?.jsonObject?.let { bubbles ->
        return ChatThemeEdit.Bubbles(bubbles.bubble("bubble"), bubbles.bubble("bubble_dark"))
    }
    val wallpaper = getValue("wallpaper").jsonObject
    val background = ChatBackgroundCodec.decode(JsonObject(wallpaper + ("v" to JsonPrimitive(1))).toString()).background
    check(wallpaper["kind"]?.jsonPrimitive?.content == "none" || background != ChatBackground.None) { "Unknown wallpaper $wallpaper" }
    return ChatThemeEdit.Wallpaper(background)
}

private fun JsonObject.bubble(key: String): ChatBubbleColor? {
    val id = get(key)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content ?: return null
    return checkNotNull(ChatBubbleColor.fromId(id)) { "Unknown bubble $id" }
}

private fun aPhoto(url: String) = ChatBackground.Photo(
    url = url,
    mimetype = "image/jpeg",
    width = 800,
    height = 600,
    size = 1_000,
    blurhash = null,
)
