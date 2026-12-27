/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.expressions.impl.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.expressions.impl.R
import io.element.android.features.expressions.impl.panel.PanelEvent
import io.element.android.features.expressions.impl.panel.StickerEditorState
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Button
import io.element.android.libraries.designsystem.theme.components.CircularProgressIndicator
import io.element.android.libraries.designsystem.theme.components.OutlinedButton
import io.element.android.libraries.designsystem.theme.components.Surface
import io.element.android.libraries.designsystem.theme.components.Switch
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.designsystem.theme.components.TextButton
import io.element.android.libraries.designsystem.theme.components.TextField
import io.element.android.libraries.ui.strings.CommonStrings

private val TEXT_OUTLINE_COLOR = Color(0xE6000000)
private val SCREEN_PADDING = 16.dp
private val SPACING = 16.dp
private val MIN_CANVAS_SIZE = 120.dp

@Composable
internal fun StickerEditorView(
    editor: StickerEditorState,
    eventSink: (PanelEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var frame by remember { mutableStateOf(EditorFrame.Initial) }
    Surface(modifier = modifier.fillMaxSize(), color = ElementTheme.colors.bgCanvasDefault) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
        ) {
            EditorLayout(
                viewportHeight = maxHeight - SCREEN_PADDING * 2,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(SCREEN_PADDING),
                title = { Text(text = stringResource(R.string.gua_stickers_create), style = ElementTheme.typography.fontHeadingSmMedium) },
                canvas = { EditorCanvas(editor = editor, frame = frame, onFrameChange = { frame = it }) },
                controls = { EditorControls(editor = editor, frame = frame, eventSink = eventSink) },
            )
        }
    }
}

/** The canvas gets the height the title and controls leave, so the note stays in view; below its minimum the editor scrolls. */
@Composable
private fun EditorLayout(
    viewportHeight: Dp,
    title: @Composable () -> Unit,
    canvas: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(title, canvas, controls), modifier = modifier) { (titleMeasurables, canvasMeasurables, controlsMeasurables), constraints ->
        val width = constraints.maxWidth
        val spacing = SPACING.roundToPx()
        val titlePlaceable = titleMeasurables.single().measure(Constraints(maxWidth = width))
        val controlsPlaceable = controlsMeasurables.single().measure(Constraints(maxWidth = width))
        val available = viewportHeight.roundToPx() - titlePlaceable.height - controlsPlaceable.height - 2 * spacing
        val side = available.coerceIn(minOf(MIN_CANVAS_SIZE.roundToPx(), width), width)
        val canvasPlaceable = canvasMeasurables.single().measure(Constraints.fixed(side, side))
        layout(width, titlePlaceable.height + side + controlsPlaceable.height + 2 * spacing) {
            titlePlaceable.place(0, 0)
            canvasPlaceable.place((width - side) / 2, titlePlaceable.height + spacing)
            controlsPlaceable.place(0, titlePlaceable.height + side + 2 * spacing)
        }
    }
}

@Composable
private fun EditorControls(
    editor: StickerEditorState,
    frame: EditorFrame,
    eventSink: (PanelEvent) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(SPACING)) {
        if (editor.cutOut != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = editor.isCutOutOn,
                        role = Role.Switch,
                        onValueChange = { eventSink(PanelEvent.SetCutOut(it)) },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = stringResource(R.string.gua_stickers_editor_cut_out), modifier = Modifier.weight(1f))
                Switch(checked = editor.isCutOutOn, onCheckedChange = null)
            }
        }
        TextField(
            value = editor.text,
            onValueChange = { eventSink(PanelEvent.UpdateStickerText(it)) },
            label = stringResource(R.string.gua_stickers_editor_text),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        editor.errorResId?.let { errorResId ->
            Text(
                text = stringResource(errorResId),
                style = ElementTheme.typography.fontBodySmRegular,
                color = ElementTheme.colors.textCriticalPrimary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val canSave = editor.shownPicture != null && !editor.isSaving
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(text = stringResource(CommonStrings.action_cancel), onClick = { eventSink(PanelEvent.DismissOverlay) })
            OutlinedButton(
                text = stringResource(CommonStrings.action_save),
                onClick = { eventSink(PanelEvent.SaveCreatedSticker(frame, send = false)) },
                enabled = canSave,
                modifier = Modifier.weight(1f),
            )
            Button(
                text = stringResource(CommonStrings.action_send),
                onClick = { eventSink(PanelEvent.SaveCreatedSticker(frame, send = true)) },
                enabled = canSave,
                modifier = Modifier.weight(1f),
            )
        }
        if (editor.showsNote) {
            Text(
                text = stringResource(R.string.gua_stickers_editor_note),
                style = ElementTheme.typography.fontBodySmRegular,
                color = ElementTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
internal fun EditorCanvas(
    editor: StickerEditorState,
    frame: EditorFrame,
    onFrameChange: (EditorFrame) -> Unit,
) {
    val currentFrame by rememberUpdatedState(frame)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(ElementTheme.colors.bgSubtleSecondary, RoundedCornerShape(16.dp)),
    ) {
        val side = constraints.maxWidth.toFloat()
        val picture = editor.shownPicture
        if (picture == null) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            // Drawn rather than laid out: a layout keeps the picture within the canvas and mirrors it in right-to-left languages.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { it.nativeCanvas.drawFramed(picture, side, frame) }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(side) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        onFrameChange(EditorGeometry.transformed(currentFrame, zoom, pan.x, pan.y, side))
                    }
                },
        )
        if (editor.text.isNotBlank()) {
            EditorText(text = editor.text.trim(), side = side, modifier = Modifier.align(Alignment.BottomCenter))
        }
        if (editor.isSaving) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }
    }
}

/** Matches the text the 512 px render draws, scaled to the preview. */
@Composable
private fun EditorText(text: String, side: Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val scale = side / EditorGeometry.CANVAS_SIZE
    val fullSize = with(density) { (EditorGeometry.TEXT_SIZE * scale).toSp() }
    val base = TextStyle(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, fontSize = fullSize)
    val measured = measurer.measure(text, base, softWrap = false).size.width.toFloat()
    val style = base.copy(fontSize = with(density) { EditorGeometry.textSize(measured, side).toSp() })
    val bottom = with(density) { (EditorGeometry.TEXT_MARGIN * scale).toDp() }
    Box(modifier = modifier.padding(bottom = bottom)) {
        Text(
            text = text,
            style = style.copy(color = TEXT_OUTLINE_COLOR, drawStyle = Stroke(width = EditorGeometry.TEXT_STROKE_WIDTH * scale)),
            maxLines = 1,
            softWrap = false,
        )
        Text(text = text, style = style.copy(color = Color.White), maxLines = 1, softWrap = false)
    }
}

@PreviewsDayNight
@Composable
internal fun StickerEditorViewPreview(@PreviewParameter(StickerEditorStatePreviewParam::class) editor: StickerEditorState) = ElementPreview {
    StickerEditorView(editor = editor, eventSink = {})
}
