/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.element.android.libraries.push.impl.notifications

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.featureflag.test.FakeFeatureFlagService
import io.element.android.libraries.matrix.api.room.RoomNotificationMode
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.notificationsettings.FakeNotificationSettingsService
import io.element.android.libraries.matrix.test.roomlist.FakeRoomListService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DefaultStickerPushRulesTest {
    private data class Written(val ruleId: String, val eventType: String, val isOneToOne: Boolean, val isNotifying: Boolean)

    private val written = mutableListOf<Written>()
    private var storedRules: String? = null
    private var writeResult = Result.success(Unit)
    private val notificationSettingsService = FakeNotificationSettingsService(
        initialOneToOneDefaultMode = RoomNotificationMode.ALL_MESSAGES,
        initialGroupDefaultMode = RoomNotificationMode.MENTIONS_AND_KEYWORDS_ONLY,
        getRawPushRulesResult = { Result.success(storedRules) },
        setEventTypePushRuleResult = { ruleId, eventType, isOneToOne, isNotifying ->
            written += Written(ruleId, eventType, isOneToOne, isNotifying)
            writeResult
        },
    )

    private val oneToOneNotifying = Written("global.gua.sticker_one_to_one", "m.sticker", isOneToOne = true, isNotifying = true)
    private val groupSilent = Written("global.gua.sticker_group", "m.sticker", isOneToOne = false, isNotifying = false)

    @Test
    fun `an account without the rules gets both, each as its default asks`() = runTest {
        listOf(null, "{}", rules()).forEach { rules ->
            storedRules = rules
            written.clear()

            createStickerPushRules().update()
            runCurrent()

            assertThat(written).containsExactly(oneToOneNotifying, groupSilent)
        }
    }

    @Test
    fun `rules that are as they should be are not written again`() = runTest {
        listOf("2", "==2").forEach { two ->
            storedRules = rules(
                rule("global.gua.sticker_one_to_one", memberCount = two, actions = NOTIFY_WITH_SOUND),
                rule("global.gua.sticker_group", memberCount = ">2", actions = "[]"),
            )

            createStickerPushRules().update()
            runCurrent()
        }

        assertThat(written).isEmpty()
    }

    @Test
    fun `only the rule that differs is written`() = runTest {
        storedRules = rules(
            rule("global.gua.sticker_one_to_one", memberCount = "2", actions = NOTIFY_WITH_SOUND),
            rule("global.gua.sticker_group", memberCount = ">2", actions = NOTIFY_WITH_SOUND),
        )

        createStickerPushRules().update()
        runCurrent()

        assertThat(written).containsExactly(groupSilent)
    }

    @Test
    fun `a default that is changed back before the first change is synced is written again`() = runTest {
        storedRules = rules(
            rule("global.gua.sticker_one_to_one", memberCount = "2", actions = NOTIFY_WITH_SOUND),
            rule("global.gua.sticker_group", memberCount = ">2", actions = "[]"),
        )
        val stickerPushRules = createStickerPushRules()

        listOf(RoomNotificationMode.MENTIONS_AND_KEYWORDS_ONLY, RoomNotificationMode.ALL_MESSAGES, RoomNotificationMode.ALL_MESSAGES).forEach { mode ->
            setOneToOneDefaults(encrypted = mode, unencrypted = mode)
            stickerPushRules.update()
            runCurrent()
        }

        assertThat(written).containsExactly(oneToOneNotifying.copy(isNotifying = false), oneToOneNotifying).inOrder()
    }

    @Test
    fun `a rule notifies when encrypted chats, other chats or both notify about all messages`() = runTest {
        val all = RoomNotificationMode.ALL_MESSAGES
        val mentions = RoomNotificationMode.MENTIONS_AND_KEYWORDS_ONLY
        listOf(
            Triple(all, all, true),
            Triple(all, mentions, true),
            Triple(mentions, all, true),
            Triple(mentions, mentions, false),
        ).forEach { (encrypted, unencrypted, isNotifying) ->
            written.clear()
            setOneToOneDefaults(encrypted, unencrypted)

            createStickerPushRules().update()
            runCurrent()

            assertWithMessage("encrypted $encrypted, unencrypted $unencrypted")
                .that(written)
                .containsExactly(oneToOneNotifying.copy(isNotifying = isNotifying), groupSilent)
        }
    }

    @Test
    fun `nothing is written while stickers are off`() = runTest {
        createStickerPushRules(isStickersEnabled = false).update()
        runCurrent()

        assertThat(written).isEmpty()
    }

    @Test
    fun `nothing is written before the account has synced`() = runTest {
        val roomListService = FakeRoomListService()
        createStickerPushRules(roomListService = roomListService).update()
        runCurrent()
        assertThat(written).isEmpty()

        roomListService.postState(RoomListService.State.Running)
        runCurrent()
        assertThat(written).containsExactly(oneToOneNotifying, groupSilent)
    }

    @Test
    fun `a rule that cannot be written is left until the next update`() = runTest {
        writeResult = Result.failure(AN_EXCEPTION)
        val stickerPushRules = createStickerPushRules()
        stickerPushRules.update()
        runCurrent()
        assertThat(written).containsExactly(oneToOneNotifying, groupSilent)

        writeResult = Result.success(Unit)
        written.clear()
        stickerPushRules.update()
        runCurrent()
        assertThat(written).containsExactly(oneToOneNotifying, groupSilent)
    }

    private suspend fun setOneToOneDefaults(encrypted: RoomNotificationMode, unencrypted: RoomNotificationMode) {
        notificationSettingsService.setDefaultRoomNotificationMode(isEncrypted = true, mode = encrypted, isDM = true)
        notificationSettingsService.setDefaultRoomNotificationMode(isEncrypted = false, mode = unencrypted, isDM = true)
    }

    private suspend fun TestScope.createStickerPushRules(
        isStickersEnabled: Boolean = true,
        roomListService: FakeRoomListService? = null,
    ) = DefaultStickerPushRules(
        featureFlagService = FakeFeatureFlagService(initialState = mapOf(FeatureFlags.StickersAndGifs.key to isStickersEnabled)),
        notificationSettingsService = notificationSettingsService,
        roomListService = roomListService ?: FakeRoomListService().apply { postState(RoomListService.State.Running) },
        sessionCoroutineScope = backgroundScope,
    )

    private fun rules(vararg stickerRules: String): String {
        val messages = """{"rule_id":".m.rule.message","default":true,"enabled":true,"conditions":[],"actions":$NOTIFY_WITH_SOUND}"""
        return """{"global":{"override":[],"underride":[${(listOf(messages) + stickerRules).joinToString()}]}}"""
    }

    private fun rule(id: String, memberCount: String, actions: String): String {
        val isSticker = """{"kind":"event_match","key":"type","pattern":"m.sticker"}"""
        val hasMembers = """{"kind":"room_member_count","is":"$memberCount"}"""
        return """{"rule_id":"$id","default":false,"enabled":true,"conditions":[$isSticker,$hasMembers],"actions":$actions}"""
    }

    private companion object {
        const val NOTIFY_WITH_SOUND = """["notify",{"set_tweak":"sound","value":"default"}]"""
    }
}
