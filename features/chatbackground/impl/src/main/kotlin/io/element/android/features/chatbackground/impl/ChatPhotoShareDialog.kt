/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.chatbackground.impl

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.libraries.designsystem.components.dialogs.ListDialog
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.ui.strings.CommonStrings

private val PRIVACY_POINTS = listOf(
    R.string.gua_chat_theme_photo_share_link,
    R.string.gua_chat_theme_photo_share_admins,
    R.string.gua_chat_theme_photo_share_members,
    R.string.gua_chat_theme_photo_share_retention,
)

@Composable
internal fun ChatPhotoShareDialog(
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showsPrivacy by remember { mutableStateOf(false) }
    val privacyState = stringResource(if (showsPrivacy) CommonStrings.a11y_state_expanded else CommonStrings.a11y_state_collapsed)
    ListDialog(
        title = stringResource(R.string.gua_chat_theme_photo_share_title),
        submitText = stringResource(R.string.gua_chat_theme_photo_share_confirm),
        onSubmit = onShare,
        onDismissRequest = onDismiss,
        applyPaddingToContents = false,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { DialogText(R.string.gua_chat_theme_photo_share_message) }
        item {
            ListItem(
                modifier = Modifier.semantics {
                    role = Role.Button
                    stateDescription = privacyState
                },
                content = { Text(stringResource(R.string.gua_chat_theme_photo_share_about), style = ElementTheme.typography.fontBodyMdMedium) },
                trailingContent = ListItemContent.Icon(
                    IconSource.Vector(if (showsPrivacy) CompoundIcons.ChevronUp() else CompoundIcons.ChevronDown())
                ),
                onClick = { showsPrivacy = !showsPrivacy },
            )
        }
        if (showsPrivacy) {
            items(PRIVACY_POINTS) { DialogText(it) }
        }
    }
}

@Composable
private fun DialogText(@StringRes textRes: Int) {
    Text(
        text = stringResource(textRes),
        // Lines up with the list item, which brings its own padding.
        modifier = Modifier.padding(horizontal = 16.dp),
        style = ElementTheme.typography.fontBodyMdRegular,
    )
}
