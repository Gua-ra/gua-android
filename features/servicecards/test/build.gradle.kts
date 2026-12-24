/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

plugins {
    id("io.element.android-compose-library")
}

android {
    namespace = "io.element.android.features.servicecards.test"
}

dependencies {
    api(projects.features.servicecards.api)
    implementation(projects.libraries.matrix.api)
    implementation(projects.tests.testutils)
    implementation(libs.coroutines.core)
}
