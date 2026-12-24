/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.core.mimetype

private val gifExtension = Regex("(?<=.)\\.(webp|gif)\\z", RegexOption.IGNORE_CASE)

/** The name of a GIF to show or speak. The extension is there for apps that need it to tell a picture from another file. */
fun String.withoutGifExtension(): String = replace(gifExtension, "")
