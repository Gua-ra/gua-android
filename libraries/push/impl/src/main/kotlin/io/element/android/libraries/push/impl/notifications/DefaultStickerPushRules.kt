/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.push.impl.notifications

import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.SessionScope
import io.element.android.libraries.di.annotations.SessionCoroutineScope
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.notificationsettings.NotificationSettingsService
import io.element.android.libraries.matrix.api.room.RoomNotificationMode
import io.element.android.libraries.matrix.api.roomlist.RoomListService
import io.element.android.libraries.push.api.notifications.StickerPushRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import timber.log.Timber

/** The ids and conditions are shared with Gua's iPhone app, so that both keep the same two rules. */
private enum class StickerPushRule(val id: String, val isOneToOne: Boolean, val memberCounts: Set<String>) {
    // Two ways to write the same condition.
    OneToOne(id = "global.gua.sticker_one_to_one", isOneToOne = true, memberCounts = setOf("2", "==2")),
    Group(id = "global.gua.sticker_group", isOneToOne = false, memberCounts = setOf(">2")),
}

@SingleIn(SessionScope::class)
@ContributesBinding(SessionScope::class)
class DefaultStickerPushRules(
    private val featureFlagService: FeatureFlagService,
    private val notificationSettingsService: NotificationSettingsService,
    private val roomListService: RoomListService,
    @SessionCoroutineScope private val sessionCoroutineScope: CoroutineScope,
) : StickerPushRules {
    private val lock = Mutex()

    /** Whether each rule notifies as this session last wrote it: the stored rules show that only after the next sync. */
    private val written = mutableMapOf<StickerPushRule, Boolean>()

    override fun update() {
        sessionCoroutineScope.launch {
            if (!featureFlagService.isFeatureEnabled(FeatureFlags.StickersAndGifs)) return@launch
            // Before the first sync of an account the SDK answers with the defaults of a new one.
            roomListService.state.first { it == RoomListService.State.Running }
            lock.withLock {
                StickerPushRule.entries.forEach { rule ->
                    runCatchingExceptions { updateRule(rule) }
                        .onFailure { Timber.w(it, "Could not update the push rule ${rule.id}") }
                }
            }
        }
    }

    private suspend fun updateRule(rule: StickerPushRule) {
        // The defaults for encrypted and other chats can differ. Gua's iPhone app decides in the same way, or each app would undo the other's rule.
        val isNotifying = listOf(true, false).any { isEncrypted ->
            notificationSettingsService.getDefaultRoomNotificationMode(isEncrypted, rule.isOneToOne).getOrThrow() == RoomNotificationMode.ALL_MESSAGES
        }
        val rawPushRules = notificationSettingsService.getRawPushRules().getOrThrow()
        val lastWritten = written[rule] ?: isNotifying
        if (isStored(rawPushRules, rule, isNotifying) && lastWritten == isNotifying) return
        notificationSettingsService.setEventTypePushRule(rule.id, STICKER_EVENT_TYPE, rule.isOneToOne, isNotifying).getOrThrow()
        written[rule] = isNotifying
    }

    private fun isStored(rawPushRules: String?, rule: StickerPushRule, isNotifying: Boolean): Boolean {
        val rules = rawPushRules?.let { Json.parseToJsonElement(it) }.child("global").child("underride") as? JsonArray
        val stored = rules?.firstOrNull { it.child("rule_id") == JsonPrimitive(rule.id) } ?: return false
        val storedConditions = (stored.child("conditions") as? JsonArray)?.toSet()
        return stored.child("actions") == actions(isNotifying) && rule.memberCounts.any { storedConditions == conditions(it) }
    }

    private fun JsonElement?.child(key: String): JsonElement? = (this as? JsonObject)?.get(key)

    private fun actions(isNotifying: Boolean): JsonArray = buildJsonArray {
        if (isNotifying) {
            add("notify")
            addJsonObject {
                put("set_tweak", "sound")
                put("value", "default")
            }
        }
    }

    private fun conditions(memberCount: String): Set<JsonElement> = setOf(
        buildJsonObject {
            put("kind", "event_match")
            put("key", "type")
            put("pattern", STICKER_EVENT_TYPE)
        },
        buildJsonObject {
            put("kind", "room_member_count")
            put("is", memberCount)
        },
    )

    private companion object {
        const val STICKER_EVENT_TYPE = "m.sticker"
    }
}
