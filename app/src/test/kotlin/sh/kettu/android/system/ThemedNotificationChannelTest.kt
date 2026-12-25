package sh.kettu.android.system

import android.app.NotificationManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThemedNotificationChannelTest {

    private val baseId = KettuNotificationManager.CHANNEL_ATTENTION
    private val oldThemedId = "${baseId}_kettu-theme-approval-old111"
    private val newThemedId = "${baseId}_kettu-theme-approval-new222"

    @Test
    fun `falls back to muted or low-importance base channel instead of creating an audible themed channel`() {
        val mutedByImportance = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_LOW,
            soundMuted = false,
            shouldVibrate = false,
            canShowBadge = false,
        )
        val planLow = resolveThemedChannelPlan(
            defaultChannelId = baseId,
            themedChannelId = newThemedId,
            defaultImportance = NotificationManager.IMPORTANCE_HIGH,
            defaultVibrate = true,
            baseChannel = mutedByImportance,
            existingThemedChannel = null,
            outdatedThemedChannels = emptyList(),
        )
        assertEquals(ThemedChannelPlan.UseExisting(baseId), planLow)

        val mutedBySoundNone = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_HIGH,
            soundMuted = true,
            shouldVibrate = true,
            canShowBadge = true,
        )
        val planSilentSound = resolveThemedChannelPlan(
            defaultChannelId = baseId,
            themedChannelId = newThemedId,
            defaultImportance = NotificationManager.IMPORTANCE_HIGH,
            defaultVibrate = true,
            baseChannel = mutedBySoundNone,
            existingThemedChannel = null,
            outdatedThemedChannels = emptyList(),
        )
        assertEquals(ThemedChannelPlan.UseExisting(baseId), planSilentSound)
    }

    @Test
    fun `inherits lowered non-silent importance, disabled vibration, and disabled badge from base channel`() {
        val base = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            soundMuted = false,
            shouldVibrate = false,
            canShowBadge = false,
        )
        val plan = resolveThemedChannelPlan(
            defaultChannelId = baseId,
            themedChannelId = newThemedId,
            defaultImportance = NotificationManager.IMPORTANCE_HIGH,
            defaultVibrate = true,
            baseChannel = base,
            existingThemedChannel = null,
            outdatedThemedChannels = emptyList(),
        ) as ThemedChannelPlan.Create

        assertEquals(newThemedId, plan.channelId)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, plan.importance)
        assertTrue(plan.useCustomSound)
        assertFalse(plan.shouldVibrate)
        assertFalse(plan.canShowBadge)
    }

    @Test
    fun `preserves mute, importance, vibration, and badge settings when rotating an outdated themed channel`() {
        val untouchedBase = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_HIGH,
            soundMuted = false,
            shouldVibrate = true,
            canShowBadge = true,
        )
        val userMutedOldThemed = ChannelSettingsSnapshot(
            id = oldThemedId,
            importance = NotificationManager.IMPORTANCE_LOW,
            soundMuted = true,
            shouldVibrate = false,
            canShowBadge = false,
        )
        val plan = resolveThemedChannelPlan(
            defaultChannelId = baseId,
            themedChannelId = newThemedId,
            defaultImportance = NotificationManager.IMPORTANCE_HIGH,
            defaultVibrate = true,
            baseChannel = untouchedBase,
            existingThemedChannel = null,
            outdatedThemedChannels = listOf(userMutedOldThemed),
        ) as ThemedChannelPlan.Create

        assertEquals(newThemedId, plan.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, plan.importance)
        assertFalse(plan.useCustomSound)
        assertFalse(plan.shouldVibrate)
        assertFalse(plan.canShowBadge)
        assertEquals(listOf(oldThemedId), plan.deleteChannelIds)
    }

    @Test
    fun `keeps blocked outdated themed channel blocked even if base channel is only lowered to low`() {
        val lowBase = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_LOW,
            soundMuted = false,
            shouldVibrate = false,
            canShowBadge = true,
        )
        val blockedOldThemed = ChannelSettingsSnapshot(
            id = oldThemedId,
            importance = NotificationManager.IMPORTANCE_NONE,
            soundMuted = true,
            shouldVibrate = false,
            canShowBadge = false,
        )
        val plan = resolveThemedChannelPlan(
            defaultChannelId = baseId,
            themedChannelId = newThemedId,
            defaultImportance = NotificationManager.IMPORTANCE_HIGH,
            defaultVibrate = true,
            baseChannel = lowBase,
            existingThemedChannel = null,
            outdatedThemedChannels = listOf(blockedOldThemed),
        ) as ThemedChannelPlan.Create

        assertEquals(NotificationManager.IMPORTANCE_NONE, plan.importance)
        assertFalse(plan.useCustomSound)
        assertFalse(plan.canShowBadge)
        assertEquals(listOf(oldThemedId), plan.deleteChannelIds)
    }

    @Test
    fun `respects base channel mute or lowered importance even when themed channel already exists`() {
        val mutedBase = ChannelSettingsSnapshot(
            id = baseId,
            importance = NotificationManager.IMPORTANCE_LOW,
            soundMuted = false,
            shouldVibrate = false,
            canShowBadge = true,
        )
        val activeThemed = ChannelSettingsSnapshot(
            id = newThemedId,
            importance = NotificationManager.IMPORTANCE_HIGH,
            soundMuted = false,
            shouldVibrate = true,
            canShowBadge = true,
        )
        assertEquals(
            ThemedChannelPlan.UseExisting(baseId),
            resolveThemedChannelPlan(
                defaultChannelId = baseId,
                themedChannelId = newThemedId,
                defaultImportance = NotificationManager.IMPORTANCE_HIGH,
                defaultVibrate = true,
                baseChannel = mutedBase,
                existingThemedChannel = activeThemed,
                outdatedThemedChannels = emptyList(),
            ),
        )

        val untouchedBase = mutedBase.copy(importance = NotificationManager.IMPORTANCE_HIGH, shouldVibrate = true)
        val userMutedThemed = activeThemed.copy(importance = NotificationManager.IMPORTANCE_NONE, soundMuted = true)
        assertEquals(
            ThemedChannelPlan.UseExisting(newThemedId),
            resolveThemedChannelPlan(
                defaultChannelId = baseId,
                themedChannelId = newThemedId,
                defaultImportance = NotificationManager.IMPORTANCE_HIGH,
                defaultVibrate = true,
                baseChannel = untouchedBase,
                existingThemedChannel = userMutedThemed,
                outdatedThemedChannels = emptyList(),
            ),
        )
    }

    @Test
    fun `preserves raised importance and enabled vibration on updates channel`() {
        val updatesBase = ChannelSettingsSnapshot(
            id = KettuNotificationManager.CHANNEL_UPDATES,
            importance = NotificationManager.IMPORTANCE_HIGH,
            soundMuted = false,
            shouldVibrate = true,
            canShowBadge = true,
        )
        val plan = resolveThemedChannelPlan(
            defaultChannelId = KettuNotificationManager.CHANNEL_UPDATES,
            themedChannelId = "${KettuNotificationManager.CHANNEL_UPDATES}_kettu-theme-turnEnded-abc123",
            defaultImportance = NotificationManager.IMPORTANCE_DEFAULT,
            defaultVibrate = false,
            baseChannel = updatesBase,
            existingThemedChannel = null,
            outdatedThemedChannels = emptyList(),
        ) as ThemedChannelPlan.Create

        assertEquals(NotificationManager.IMPORTANCE_HIGH, plan.importance)
        assertTrue(plan.useCustomSound)
        assertTrue(plan.shouldVibrate)
        assertTrue(plan.canShowBadge)
    }
}
