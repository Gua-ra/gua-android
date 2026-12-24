/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.servicecards.impl.payment

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.features.servicecards.api.payment.PaymentSheetText
import io.element.android.features.servicecards.api.payment.PaymentWarning
import io.element.android.tests.testutils.EventsRecorder
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.setSafeContent
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
class PaymentViewTest : RobolectricTest() {
    private val events = EventsRecorder<PaymentEvent>()

    @Test
    fun `a row selects its option`() = runAndroidComposeUiTest<ComponentActivity> {
        setPayment(aPaymentState(step = PaymentStep.Choose, eventSink = events))
        events.assertEmpty()
        onNodeWithText("Child tickets", substring = true).performClick()
        events.assertSingle(PaymentEvent.SelectOption(aChildTicket()))
    }

    @Test
    fun `a receipt can only be sent where the conversation takes messages`() {
        val offer = aPaymentOffer(warning = PaymentWarning("A warning.", "Send a receipt"))
        val state = aPaymentState(step = PaymentStep.Choose, offer = offer, eventSink = events)
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(state, canSendReceipt = false)
            onAllNodesWithText("Send a receipt").assertCountEquals(0)
        }
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(state)
            onNodeWithText("Send a receipt").performClick()
            events.assertSingle(PaymentEvent.SendReceipt)
        }
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(aPaymentStateToPay().copy(step = PaymentStep.Return), canSendReceipt = false)
            onAllNodesWithText("Send the receipt").assertCountEquals(0)
        }
    }

    @Test
    fun `an amount is typed and confirmed`() = runAndroidComposeUiTest<ComponentActivity> {
        setPayment(aPaymentState(step = PaymentStep.Amount, option = AN_OPTION_TO_TYPE, eventSink = events))
        onNodeWithText("Continue").assertIsNotEnabled()
        onNodeWithContentDescription("How much do you want to pay?").performTextInput("10")
        events.assertSingle(PaymentEvent.ChangeAmount("10"))
    }

    @Test
    fun `the code is copied by the button, and written out only when that failed`() {
        val code = anIssuedCode().code
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(aPaymentStateToPay(eventSink = events))
            onAllNodesWithText(code).assertCountEquals(0)
            onAllNodesWithText("Show the code").assertCountEquals(0)
            // The title of the step has the same words.
            onAllNodesWithText("Copy the code")[1].performClick()
            events.assertSingle(PaymentEvent.CopyCode)
        }
        events.clear()
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(aPaymentStateToPay(eventSink = events).copy(copy = CodeCopy.Failed))
            onNodeWithText("Couldn’t copy. Try again.").assertExists()
            onNodeWithText(PASTE).assertExists()
            onNodeWithText("Show the code").performScrollTo().performClick()
            events.assertSingle(PaymentEvent.ToggleCode)
        }
        runAndroidComposeUiTest<ComponentActivity> {
            setPayment(aPaymentStateToPay().copy(copy = CodeCopy.Failed, isCodeShown = true, wasCodeShown = true))
            onNodeWithText(code).assertExists()
            onNodeWithText("After you copy the code, open the app and paste it.").assertExists()
        }
    }

    @Test
    fun `a changed amount names the earlier one, and an amount the person chose has its own text`() {
        val changed = "The amount changed. Copy the new code. Don’t use the earlier one, of R$\u00A04.350,00."
        val selectedOther = "You chose another amount. Copy the new code before you open the bank."
        val expectedTexts = mapOf<AmountNotice?, String?>(
            null to null,
            AmountNotice.Changed(earlierMinor = 435_000) to changed,
            AmountNotice.SelectedOther to selectedOther,
        )
        for ((notice, expectedText) in expectedTexts) {
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(aPaymentStateToPay().copy(amountNotice = notice))
                for (text in listOf(changed, selectedOther)) {
                    onAllNodesWithText(text).assertCountEquals(if (text == expectedText) 1 else 0)
                }
            }
        }
    }

    @Test
    fun `without a text for it, another amount that the person chose is not mentioned`() = runAndroidComposeUiTest<ComponentActivity> {
        val sheet = aPaymentSheet()
        val state = aPaymentStateToPay().copy(
            sheet = sheet.copy(texts = sheet.texts.copy(selectedOther = null)),
            amountNotice = AmountNotice.SelectedOther,
        )
        setPayment(state)
        onAllNodesWithText("Copy the new code", substring = true).assertCountEquals(0)
        onNodeWithText(PASTE).assertExists()
    }

    @Test
    fun `an amount in a sentence stands out with its currency sign`() {
        for (text in listOf("Now it is R$\u00A0590,00.", "Now it is 590,00\u00A0€, not more.")) {
            val bold = text.withBoldAmounts().spanStyles.single()
            assertThat(text.substring(bold.start, bold.end)).isAnyOf("R$\u00A0590,00", "590,00\u00A0€")
        }
        assertThat("The amounts changed.".withBoldAmounts().spanStyles).isEmpty()
    }

    @Test
    fun `an app is a button with its name and what is known about it`() = runAndroidComposeUiTest<ComponentActivity> {
        setPayment(aPaymentStateToPay(eventSink = events).copy(copy = CodeCopy.Copied, lastAppId = "app2"))
        onNodeWithContentDescription("Other Bank, Opened last time").performScrollTo().performClick()
        events.assertSingle(PaymentEvent.OpenApp(somePaymentApps()[1]))
        onNodeWithContentDescription("Third Bank").assertExists()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the tag of the last opened app has its room inside the tile at every text size, and the tile beside it is as high`() {
        for ((fontScale, hasTileBeside) in listOf(1f to true, 1.3f to true, 2f to false)) {
            runAndroidComposeUiTest<ComponentActivity> {
                val state = mutableStateOf(aPaymentStateToPay())
                setSafeContent(clearAndroidUiDispatcher = true) {
                    CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                        // Too narrow for the tag in one line, so that it needs more than the least height of a tile.
                        PaymentView(state = state.value, canSendReceipt = true, modifier = Modifier.width(200.dp))
                    }
                }
                fun heightOf(description: String) = onNodeWithContentDescription(description).fetchSemanticsNode().size.height
                val heightWithoutTag = heightOf("Other Bank")
                state.value = aPaymentStateToPay().copy(lastAppId = "app2")
                val heightWithTag = heightOf("Other Bank, Opened last time")
                assertWithMessage("font scale $fontScale").that(heightWithTag).isGreaterThan(heightWithoutTag)
                if (hasTileBeside) assertWithMessage("font scale $fontScale").that(heightOf("Example Bank")).isEqualTo(heightWithTag)
            }
        }
    }

    @Test
    fun `a notice comes into view after each tap it answers, below the amount that stays in place`() = runAndroidComposeUiTest<ComponentActivity> {
        val app = somePaymentApps()[2]
        val toPay = aPaymentStateToPay()
        val copyFirst = toPay.copy(isCopyFirstShown = true, noticeCount = 1)
        val failure = PaymentAppFailure(app.missingText, isMissing = true, storeTarget = app.targets.first())
        val state = mutableStateOf(toPay)
        setSafeContent(clearAndroidUiDispatcher = true) {
            PaymentView(state = state.value, canSendReceipt = true, modifier = Modifier.height(320.dp))
        }
        val lastApp = onNodeWithContentDescription("Fourth Bank")
        lastApp.performScrollTo()
        for (count in 1..2) {
            state.value = copyFirst.copy(noticeCount = count)
            val notice = onNodeWithText("Copy the code before you open the app.").assertIsDisplayed().fetchSemanticsNode()
            val header = onNodeWithText(checkNotNull(toPay.sheet).texts[PaymentSheetText.Title]).fetchSemanticsNode()
            assertThat(notice.boundsInRoot.top).isAtLeast(header.boundsInRoot.bottom + with(density) { 40.dp.toPx() })
            lastApp.performScrollTo()
        }

        onAllNodesWithText("Copy the code")[0].performScrollTo()
        state.value = toPay.copy(copy = CodeCopy.Copied, appFailure = failure, noticeCount = 3)
        onNodeWithText(app.missingText).assertIsDisplayed()
        onNodeWithText("See it in the store").assertIsDisplayed()
    }

    @Test
    fun `there is no amount and no button to copy until the service has answered`() = runAndroidComposeUiTest<ComponentActivity> {
        setPayment(aPaymentState(step = PaymentStep.Pay, option = aChildTicket()))
        onAllNodesWithText("1.590,00", substring = true).assertCountEquals(0)
        onNodeWithText("Getting the code…").assertIsNotEnabled()
    }

    @Test
    fun `the store only opens from its own button`() = runAndroidComposeUiTest<ComponentActivity> {
        val app = somePaymentApps()[2]
        val failure = PaymentAppFailure(app.missingText, isMissing = true, storeTarget = app.targets.first())
        setPayment(aPaymentStateToPay(eventSink = events).copy(copy = CodeCopy.Copied, appFailure = failure))
        events.assertEmpty()
        onNodeWithText("See it in the store").performScrollTo().performClick()
        events.assertSingle(PaymentEvent.OpenStore)
    }

    @Test
    fun `the question about two apps sends the answer`() = runAndroidComposeUiTest<ComponentActivity> {
        val state = aPaymentStateWithQuestion().copy(eventSink = events)
        setPayment(state)
        onNodeWithText("Example Bank Business").performClick()
        events.assertSingle(PaymentEvent.ChooseTarget(somePaymentApps()[0].targets[1]))
    }

    @Test
    fun `a smaller payment stands between what is open and what stays open`() {
        for (step in listOf(PaymentStep.Pay, PaymentStep.OtherDevice)) {
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(aSmallerPaymentState().copy(step = step))
                val tops = listOf(
                    hasSpokenTexts("Current balance", "R$\u00A01.590,00"),
                    hasSpokenTexts("To pay", "R$\u00A0500,00"),
                    hasSpokenTexts("Balance after this payment", "R$\u00A01.090,00"),
                    hasSpokenTexts("This balance only counts once the payment is made and recorded."),
                    hasSpokenTexts("Recipient", "Craft Studio", "Example Bank"),
                ).map { onNode(it).fetchSemanticsNode().boundsInRoot.top }
                assertThat(tops).isInStrictOrder()
            }
        }
    }

    @Test
    fun `the balance is not said once the person is back, nor when nothing stays open`() {
        val balanceTexts = listOf("Current balance", "Balance after this payment", "This balance only counts once the payment is made and recorded.")
        val states = listOf(
            aSmallerPaymentState().copy(step = PaymentStep.Return),
            aSmallerPaymentState().copy(step = PaymentStep.Expired, code = null),
            aPaymentStateToPay(),
            aPaymentStateToPay().copy(step = PaymentStep.OtherDevice),
        )
        for (state in states) {
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(state)
                onNode(hasSpokenTexts("Recipient", "Craft Studio", "Example Bank")).assertExists()
                balanceTexts.forEach { onAllNodesWithText(it).assertCountEquals(0) }
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the box of a smaller payment keeps its height when the code arrives`() {
        val nextStepTops = mutableListOf<Float>()
        for (state in listOf(aSmallerPaymentState(details = null), aSmallerPaymentState())) {
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(state)
                nextStepTops += onNodeWithText("Open your bank’s app", substring = true).fetchSemanticsNode().positionInRoot.y
            }
        }
        assertThat(nextStepTops[1]).isEqualTo(nextStepTops[0])
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w400dp-h1600dp")
    fun `the box of a smaller payment keeps its height when the code arrives, also at a large text size`() {
        // Font scales go through the nonlinear conversion of the platform, as on a phone.
        for ((fontScale, width) in listOf(1f to 320.dp, 1.3f to 360.dp, 2f to 400.dp)) {
            val boxHeights = mutableListOf<Float>()
            for (state in listOf(aSmallerPaymentState(details = null), aSmallerPaymentState())) {
                runAndroidComposeUiTest<ComponentActivity> {
                    setSafeContent(clearAndroidUiDispatcher = true) {
                        CompositionLocalProvider(LocalDensity provides Density(density = LocalDensity.current.density, fontScale = fontScale)) {
                            PaymentView(state = state, canSendReceipt = true, modifier = Modifier.width(width))
                        }
                    }
                    // The box is hidden from a screen reader while the code is requested, so its first row is found in the unmerged tree.
                    val boxTop = onNodeWithText("Current balance", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
                    val nextTop = onAllNodesWithText("Copy the code", useUnmergedTree = true).onFirst().fetchSemanticsNode().positionInRoot.y
                    boxHeights += nextTop - boxTop
                }
            }
            assertWithMessage("font scale $fontScale, width $width").that(boxHeights[1]).isEqualTo(boxHeights[0])
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a balance row keeps its height when its amount arrives, at any width and text size`() = runAndroidComposeUiTest<ComponentActivity> {
        val sheet = aPaymentSheet()
        val widest = aSmallerPaymentState().maxMinor
        // A short balance after the payment fits beside its label where a placeholder as wide as the largest one may not.
        val amounts = listOf(PaymentSheetText.BalanceLabel to widest, PaymentSheetText.AfterLabel to 109_000L, PaymentSheetText.AfterLabel to 9_000L)
        val rows = listOf(1f, 1.3f, 2f).flatMap { fontScale ->
            (200..440 step 4).flatMap { width ->
                amounts.flatMap { (label, minor) -> listOf(false, true).map { hasArrived -> BalanceRowCase(fontScale, width, label, minor, hasArrived) } }
            }
        }
        val heights = mutableMapOf<BalanceRowCase, Int>()
        setSafeContent(clearAndroidUiDispatcher = true) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (row in rows) {
                    CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = row.fontScale)) {
                        Box(Modifier.width(row.width.dp).onSizeChanged { heights[row] = it.height }) {
                            BalanceRow(sheet = sheet, label = row.label, minor = row.minor.takeIf { row.hasArrived }, widest = widest)
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertThat(heights).hasSize(rows.size)
        assertThat(rows.filter { !it.hasArrived && heights[it] != heights[it.copy(hasArrived = true)] }).isEmpty()
    }

    @Test
    fun `nothing in the box is read while the code is requested`() {
        val boxTexts = listOf(
            "Current balance",
            "To pay",
            "Balance after this payment",
            "This balance only counts once the payment is made and recorded.",
            "Recipient",
        )
        for (state in listOf(aSmallerPaymentState(details = null), aPaymentState(step = PaymentStep.Pay, option = aChildTicket()))) {
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(state)
                // What a screen reader reads is the merged tree.
                boxTexts.forEach { onAllNodesWithText(it).assertCountEquals(0) }
                onNodeWithText("Getting the code…").assertIsNotEnabled()
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at a large text size nothing in the box is cut, and the amount to pay stays the largest`() = runAndroidComposeUiTest<ComponentActivity> {
        setSafeContent(clearAndroidUiDispatcher = true) {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 2f)) {
                PaymentView(state = aSmallerPaymentState(), canSendReceipt = true, modifier = Modifier.width(320.dp))
            }
        }
        val texts = listOf("R$\u00A0500,00", "R$\u00A01.590,00", "R$\u00A01.090,00", "Balance after this payment", "Craft Studio")
        val layouts = texts.map { text ->
            val results = mutableListOf<TextLayoutResult>()
            onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            results.single()
        }
        assertThat(layouts.none { it.hasVisualOverflow }).isTrue()
        val (toPay, before, after) = layouts
        // The two others have more digits.
        assertThat(toPay.size.width).isGreaterThan(maxOf(before.size.width, after.size.width))
        assertThat(listOf(toPay, before, after).map { it.lineCount }).containsExactly(1, 1, 1)
    }

    @Test
    fun `the return and the end of a code have their own ways on`() {
        val expectedEvents = mapOf(
            PaymentStep.Return to ("I haven’t paid yet" to PaymentEvent.NotPaid),
            PaymentStep.Expired to ("Get a new code" to PaymentEvent.RequestNewCode),
        )
        for ((step, button) in expectedEvents) {
            events.clear()
            runAndroidComposeUiTest<ComponentActivity> {
                setPayment(aPaymentStateToPay(eventSink = events).copy(step = step))
                onNodeWithText(button.first).performClick()
                events.assertSingle(button.second)
            }
        }
    }

    private companion object {
        const val PASTE = "Choose the option to pay with a code and paste it."
    }

    /** What a screen reader says as one element, in this order. */
    private fun hasSpokenTexts(vararg texts: String) = SemanticsMatcher("says ${texts.joinToString()}") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } == texts.toList()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setPayment(state: PaymentState, canSendReceipt: Boolean = true) {
        setSafeContent(clearAndroidUiDispatcher = true) { PaymentView(state = state, canSendReceipt = canSendReceipt) }
    }
}

private data class BalanceRowCase(val fontScale: Float, val width: Int, val label: PaymentSheetText, val minor: Long, val hasArrived: Boolean)
