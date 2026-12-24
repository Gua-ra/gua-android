/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.servicecards.api.payment.PaymentApp
import io.element.android.features.servicecards.api.payment.PaymentSheet
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.payment.PngLogo
import io.element.android.features.servicecards.api.ui.LabelValueRow
import io.element.android.features.servicecards.api.ui.ServiceCardColors
import io.element.android.features.servicecards.api.ui.ServiceErrorLine
import io.element.android.features.servicecards.api.ui.ServiceNotice
import io.element.android.features.servicecards.api.ui.scaledWithText
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** From this font scale on, the names of the apps and what to check need more room than half a line. */
private const val LARGE_FONT_SCALE = 1.3f
private const val HUGE_FONT_SCALE = 1.8f
private const val SMALL_SCREEN_HEIGHT_DP = 700
private val AppShape = RoundedCornerShape(12.dp)

@Composable
internal fun ColumnScope.PayStep(state: PaymentState, sheet: PaymentSheet, onPlaceAmount: (LayoutCoordinates) -> Unit) {
    PaymentAmountBox(
        sheet = sheet,
        label = PaymentSheetText.PayLabel,
        details = state.details,
        hasBalance = state.leavesBalance,
        widestBalance = state.maxMinor,
        modifier = Modifier.onPlaced(onPlaceAmount),
    )
    state.details?.note?.let { ServiceNotice(text = AnnotatedString(it), modifier = Modifier.padding(top = 10.dp)) }
    CopySection(state, sheet, Modifier.padding(top = 10.dp))
    OpenSection(state, sheet, Modifier.padding(top = 11.dp))
    if (state.code.fitsInQrCode()) {
        HorizontalDivider(color = ElementTheme.colors.borderInteractiveSecondary, modifier = Modifier.padding(top = 8.dp))
        OtherDeviceRow(state, sheet)
    }
    state.targetQuestion?.let { question -> PaymentTargetDialog(question, sheet, state.eventSink) }
}

@Composable
private fun StepTitle(number: Int, text: String, isCurrent: Boolean, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.semantics(mergeDescendants = true) { heading() },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(20.dp.scaledWithText() + 6.dp)
                .background(if (isCurrent) ElementTheme.colors.bgActionPrimaryRest else ServiceCardColors.box, CircleShape),
        ) {
            Text(
                text = number.toString(),
                style = ElementTheme.typography.fontBodyMdMedium.copy(fontWeight = FontWeight.Bold),
                color = if (isCurrent) ElementTheme.colors.textOnSolidPrimary else ServiceCardColors.stepNumber,
            )
        }
        Text(
            text = text,
            style = ElementTheme.typography.fontBodyLgMedium.copy(lineBreak = LineBreak.Heading),
            color = if (isCurrent) ElementTheme.colors.textPrimary else ServiceCardColors.secondaryText,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun CopySection(state: PaymentState, sheet: PaymentSheet, modifier: Modifier = Modifier) {
    val texts = sheet.texts
    Column(modifier = modifier) {
        StepTitle(number = 1, text = texts[PaymentSheetText.StepCopy], isCurrent = state.copy != CodeCopy.Copied, modifier = Modifier.padding(bottom = 6.dp))
        val warningModifier = Modifier.padding(bottom = 10.dp)
        state.earlierMinor?.let { minor -> Warning(texts.with(PaymentSheetText.Changed, sheet.format(minor)), sheet, warningModifier) }
        if (state.isCopyFirstShown) Warning(texts[PaymentSheetText.CopyFirst], sheet, warningModifier.comesIntoView(state.noticeCount))
        if (state.copy == CodeCopy.Copied) {
            CopiedRow(state, sheet)
        } else if (state.code == null) {
            CodeOnItsWay(texts[PaymentSheetText.Copying])
        } else {
            Button(
                text = texts[PaymentSheetText.Copy],
                onClick = { state.eventSink(PaymentEvent.CopyCode) },
                leadingIcon = IconSource.Vector(CompoundIcons.Copy()),
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.copy == CodeCopy.Failed) {
            ServiceErrorLine(texts[PaymentSheetText.CopyFailed], Modifier.padding(top = 9.dp))
            PaymentCodeByHand(state, sheet)
        }
    }
}

/** The app's own inactive button is too pale to read, and this one says what the person waits for. */
@Composable
private fun CodeOnItsWay(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(ElementTheme.colors.bgSubtleSecondary, CircleShape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 13.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                disabled()
            },
    ) {
        CircularProgressIndicator(
            modifier = Modifier
                .size(20.dp)
                .clearAndSetSemantics { },
            color = ServiceCardColors.secondaryText,
            strokeWidth = 2.dp,
        )
        Text(
            text = text,
            style = ElementTheme.typography.fontBodyLgMedium,
            color = ServiceCardColors.secondaryText,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun Warning(text: String, sheet: PaymentSheet, modifier: Modifier = Modifier, link: (@Composable () -> Unit)? = null) {
    ServiceNotice(
        text = rememberWithBoldStart(text, sheet.locale),
        isWarning = true,
        link = link,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Scrolls to a notice with each tap that it answers. Above it there is room for the amount that stays in place. */
@Composable
private fun Modifier.comesIntoView(noticeCount: Int): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val room = with(LocalDensity.current) { 64.dp.scaledWithText().toPx() }
    LaunchedEffect(noticeCount) {
        // A new notice only has its place after a frame.
        withFrameNanos { }
        requester.bringIntoView(Rect(left = 0f, top = -room, right = size.width.toFloat(), bottom = size.height.toFloat()))
    }
    return this
        .onSizeChanged { size = it }
        .bringIntoViewRequester(requester)
}

@Composable
private fun CopiedRow(state: PaymentState, sheet: PaymentSheet) {
    val shape = RoundedCornerShape(24.dp)
    LabelValueRow(
        label = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            ) {
                Icon(
                    imageVector = CompoundIcons.CheckCircleSolid(),
                    contentDescription = null,
                    tint = ServiceCardColors.positiveIcon,
                    modifier = Modifier.size(20.dp.scaledWithText()),
                )
                Text(
                    text = sheet.texts[PaymentSheetText.Copied],
                    style = ElementTheme.typography.fontBodyLgMedium,
                    color = ElementTheme.colors.textPrimary,
                )
            }
        },
        value = {
            PaymentLink(
                text = sheet.texts[PaymentSheetText.CopyAgain],
                onClick = { state.eventSink(PaymentEvent.CopyCode) },
                weight = FontWeight.SemiBold,
            )
        },
        stackedValueAtStart = true,
        modifier = Modifier
            .fillMaxWidth()
            .background(ServiceCardColors.positiveBackground, shape)
            .border(1.dp, ServiceCardColors.positiveIcon, shape)
            .padding(start = 15.dp, end = 19.dp),
    )
}

@Composable
private fun OpenSection(state: PaymentState, sheet: PaymentSheet, modifier: Modifier = Modifier) {
    val texts = sheet.texts
    val fontScale = LocalDensity.current.fontScale
    // Where the apps fill the screen, nobody would scroll to what comes after them.
    val hintsComeFirst = fontScale >= LARGE_FONT_SCALE || LocalConfiguration.current.screenHeightDp in 1 until SMALL_SCREEN_HEIGHT_DP
    Column(modifier = modifier) {
        StepTitle(number = 2, text = texts[PaymentSheetText.StepOpen], isCurrent = state.hasCodeToPaste)
        Text(
            text = texts[if (state.copy == CodeCopy.Failed && state.wasCodeShown) PaymentSheetText.PasteAfterManualCopy else PaymentSheetText.Paste],
            style = ElementTheme.typography.fontBodyLgRegular.copy(lineBreak = LineBreak.Heading),
            color = ElementTheme.colors.textPrimary,
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        if (hintsComeFirst) Hints(sheet, Modifier.padding(bottom = 12.dp))
        Apps(state, sheet, fontScale)
        state.appFailure?.let { AppFailure(it, state, sheet, Modifier.padding(top = 10.dp)) }
        sheet.apps.filter { state.chosenTarget(it) != null }.forEach { app ->
            PaymentLink(
                text = app.choice?.switchText ?: app.name,
                icon = CompoundIcons.ChevronRight(),
                onClick = { state.eventSink(PaymentEvent.ChangeTarget(app)) },
            )
        }
        if (!hintsComeFirst) Hints(sheet, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Hints(sheet: PaymentSheet, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = sheet.texts[PaymentSheetText.Check],
            style = ElementTheme.typography.fontBodyLgMedium.copy(lineBreak = LineBreak.Heading),
            color = ElementTheme.colors.textPrimary,
        )
        BodyText(sheet.texts[PaymentSheetText.After])
    }
}

@Composable
private fun AppFailure(failure: PaymentAppFailure, state: PaymentState, sheet: PaymentSheet, modifier: Modifier = Modifier) {
    val onOpenStore = { state.eventSink(PaymentEvent.OpenStore) }
    Warning(
        text = failure.text,
        sheet = sheet,
        modifier = modifier.comesIntoView(state.noticeCount),
        link = failure.storeTarget?.let {
            {
                // Next to a missing app the store is the quieter way out, so that nobody installs the wrong one.
                PaymentLink(
                    text = sheet.texts[PaymentSheetText.StoreAndroid],
                    icon = CompoundIcons.PopOut().takeIf { !failure.isMissing },
                    iconSize = 18.dp,
                    isQuiet = failure.isMissing,
                    onClick = onOpenStore,
                )
            }
        },
    )
}

@Composable
private fun Apps(state: PaymentState, sheet: PaymentSheet, fontScale: Float) {
    val columns = if (fontScale >= HUGE_FONT_SCALE) 1 else 2
    val isTagInside = fontScale >= LARGE_FONT_SCALE
    val minHeight = when {
        fontScale >= LARGE_FONT_SCALE -> 84.dp
        sheet.apps.any { state.chosenTarget(it) != null } -> 80.dp
        else -> 72.dp
    }
    // The tag of an app in a later row stands in the space above it.
    val hasTagAbove = !isTagInside && sheet.apps.take(columns).any { it.id == state.lastAppId }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(top = if (hasTagAbove) 5.dp else 0.dp),
    ) {
        sheet.apps.chunked(columns).forEach { apps ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.height(IntrinsicSize.Max),
            ) {
                apps.forEach { app ->
                    PaymentAppButton(
                        app = app,
                        targetName = state.chosenTarget(app)?.name,
                        lastOpenedText = sheet.texts[PaymentSheetText.LastOpened].takeIf { app.id == state.lastAppId },
                        isTagInside = isTagInside,
                        logoScale = if (columns == 1) 1.35f else 1f,
                        minHeight = minHeight,
                        onClick = { state.eventSink(PaymentEvent.OpenApp(app)) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                repeat(columns - apps.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A logo on the colour its service gives. No app is preselected, and the tag only says which one was opened last. */
@Composable
private fun PaymentAppButton(
    app: PaymentApp,
    targetName: String?,
    lastOpenedText: String?,
    isTagInside: Boolean,
    logoScale: Float,
    minHeight: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLight = ElementTheme.isLightTheme
    val pngLogo = if (isLight) app.logo else app.darkLogo ?: app.logo
    val logo = rememberLogo(pngLogo)
    val background = app.background?.let { Color(it) }
        // A logo without a dark version was made for a light background.
        ?: if (pngLogo != null && pngLogo == app.logo) Color.White else ElementTheme.colors.bgCanvasDefault
    val textColor = if (background.luminance() < DARK_BACKGROUND_LUMINANCE) Color.White else Color.Black
    val description = listOfNotNull(app.name, targetName, lastOpenedText).joinToString()
    // A colour that stands out from the sheet is its own outline.
    val borderColor = if (background.contrastWith(ElementTheme.colors.bgCanvasDefault) < MIN_OUTLINE_CONTRAST) ServiceCardColors.trackBorder else background
    Box(modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clip(AppShape)
                .background(background)
                .border(1.dp, borderColor, AppShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .defaultMinSize(minHeight = minHeight)
                .padding(horizontal = 8.dp, vertical = if (isTagInside) 10.dp else 8.dp),
        ) {
            if (isTagInside) lastOpenedText?.let { LastOpenedTag(it, Modifier.padding(bottom = 3.dp)) }
            if (logo != null) {
                Image(
                    bitmap = logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(logo.shownSize() * logoScale),
                )
            } else {
                Text(
                    text = app.name,
                    style = ElementTheme.typography.fontBodyLgMedium,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
            targetName?.let {
                Text(
                    text = it,
                    style = ElementTheme.typography.fontBodySmMedium,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
        if (!isTagInside) {
            lastOpenedText?.let {
                LastOpenedTag(
                    text = it,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = (-12).dp),
                )
            }
        }
    }
}

/** Wide and square logos look equally large when they cover the same area. */
private fun ImageBitmap.shownSize(): DpSize {
    val ratio = width.toFloat() / height
    val shownHeight = sqrt(LOGO_AREA / ratio).coerceAtMost(MAX_LOGO_HEIGHT)
    return DpSize(width = (shownHeight * ratio).dp, height = shownHeight.dp)
}

private const val LOGO_AREA = 3000f
private const val MAX_LOGO_HEIGHT = 48f

private fun Color.contrastWith(other: Color): Float {
    val (darker, lighter) = listOf(luminance(), other.luminance()).sorted()
    return (lighter + 0.05f) / (darker + 0.05f)
}

private const val MIN_OUTLINE_CONTRAST = 3f

/** Where white and black text have the same contrast. */
private const val DARK_BACKGROUND_LUMINANCE = 0.179f

@Composable
private fun LastOpenedTag(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ElementTheme.typography.fontBodySmMedium,
        color = ElementTheme.colors.textPrimary,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(ElementTheme.colors.bgCanvasDefault, CircleShape)
            .border(1.dp, ServiceCardColors.trackBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 1.dp)
            // The button already says it.
            .clearAndSetSemantics { },
    )
}

/** Null while it is decoded, and when it is not a picture after all: the name is shown then. */
@Composable
private fun rememberLogo(logo: PngLogo?): ImageBitmap? {
    val image by produceState<ImageBitmap?>(initialValue = null, logo) {
        value = logo?.let {
            withContext(Dispatchers.Default) {
                val png = it.toByteArray()
                BitmapFactory.decodeByteArray(png, 0, png.size)?.asImageBitmap()
            }
        }
    }
    return image
}

@Composable
private fun OtherDeviceRow(state: PaymentState, sheet: PaymentSheet) {
    val isEnabled = state.code != null
    val color = if (isEnabled) ElementTheme.colors.textLinkExternal else ElementTheme.colors.textDisabled
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isEnabled, role = Role.Button) { state.eventSink(PaymentEvent.PayWithOtherDevice) }
            .heightIn(min = 50.dp)
            .padding(vertical = 4.dp),
    ) {
        Icon(
            imageVector = CompoundIcons.QrCode(),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp.scaledWithText()),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sheet.texts[PaymentSheetText.OtherDevice],
                style = ElementTheme.typography.fontBodyLgMedium,
                color = color,
            )
            Text(
                text = sheet.texts[PaymentSheetText.OtherDeviceDetail],
                style = ElementTheme.typography.fontBodyMdRegular.copy(lineBreak = LineBreak.Heading),
                color = ServiceCardColors.secondaryText,
            )
        }
        Icon(
            imageVector = CompoundIcons.ChevronRight(),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(22.dp),
        )
    }
}
