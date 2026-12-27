/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.connect

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.di.annotations.ApplicationContext

/** The address a service's page returns to. The manifest declares the same one, and gua.global vouches for this app there. */
interface ConnectReturnLink {
    /** Whether this phone opens the address in this app. When it does not, a code sent there would reach the browser or another app. */
    fun opensThisApp(): Boolean

    companion object {
        const val ADDRESS = "https://gua.global/connect/return"
        private val PARTS = ADDRESS.toUri()

        fun matches(uri: Uri): Boolean = uri.scheme == PARTS.scheme && uri.encodedAuthority == PARTS.encodedAuthority && uri.encodedPath == PARTS.encodedPath
    }
}

@ContributesBinding(AppScope::class)
class DefaultConnectReturnLink(@ApplicationContext private val context: Context) : ConnectReturnLink {
    override fun opensThisApp(): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, ConnectReturnLink.ADDRESS.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        // An address that is not verified resolves to the browser, or to the system's chooser on older versions.
        val resolved = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == context.packageName
    }
}
