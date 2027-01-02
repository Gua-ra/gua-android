/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.chatbackground.api

import androidx.annotation.StringRes

/** Must match the credit that bake.mjs writes to manifest.json. */
data class ChatPhotoCredit(
    val author: String,
    val licence: ChatPhotoLicence,
    val sourceUrl: String?,
    /** Credit line prescribed by the licence. Must be displayed verbatim and must not be translated. */
    val text: String? = null,
    val notice: ChatPhotoLicenceNotice? = null,
)

enum class ChatPhotoLicence(val manifestName: String, val deedUrl: String?, @StringRes val nameRes: Int? = null) {
    Cc0(manifestName = "CC0 1.0", deedUrl = "https://creativecommons.org/publicdomain/zero/1.0/"),
    CcBy4(manifestName = "CC BY 4.0", deedUrl = "https://creativecommons.org/licenses/by/4.0/"),
    AllRightsReserved(
        manifestName = "All rights reserved",
        deedUrl = null,
        nameRes = R.string.gua_chat_theme_photo_licence_all_rights_reserved,
    ),
}

/** [manifestId] is the value of `licence_notice` in manifest.json. */
enum class ChatPhotoLicenceNotice(val manifestId: String, val copyright: String) {
    GabrielBonfaPhoto(manifestId = "LicenseRef-Gabriel-Bonfa-Photo", copyright = "Copyright 2025 Gabriel Bonfa"),
}
