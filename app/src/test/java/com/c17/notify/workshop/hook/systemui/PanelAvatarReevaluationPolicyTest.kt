package com.c17.notify.workshop.hook.systemui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelAvatarReevaluationPolicyTest {
    @Test
    fun forceReevaluateOnlyBypassesAnAlreadyAppliedThemedIcon() {
        // Ordinary refresh: the module's own icon is still on screen, so do not write it again.
        assertTrue(
            PanelAvatarReevaluationPolicy.shouldSkipAppliedIcon(
                skipIfAlreadyApplied = true,
                forceReevaluate = false,
                claimed = true,
                hostComposed = false,
            )
        )
        // Unlock path: the claimed icon is the themed one, so the avatar must be re-checked.
        assertFalse(
            PanelAvatarReevaluationPolicy.shouldSkipAppliedIcon(
                skipIfAlreadyApplied = true,
                forceReevaluate = true,
                claimed = true,
                hostComposed = false,
            )
        )
        // Once the slot holds a host-composed avatar, a forced pass still must not overwrite it.
        assertTrue(
            PanelAvatarReevaluationPolicy.shouldSkipAppliedIcon(
                skipIfAlreadyApplied = true,
                forceReevaluate = true,
                claimed = true,
                hostComposed = true,
            )
        )
        // Without a claim there is nothing to skip, forced or not.
        assertFalse(
            PanelAvatarReevaluationPolicy.shouldSkipAppliedIcon(
                skipIfAlreadyApplied = true,
                forceReevaluate = false,
                claimed = false,
                hostComposed = true,
            )
        )
    }

    @Test
    fun unlockReevaluationBypassesTheThemedHoldWindowOnly() {
        assertTrue(
            PanelAvatarReevaluationPolicy.shouldHonorThemedHold(
                forceReevaluate = false,
                sameKeyHeld = true,
            )
        )
        assertFalse(
            PanelAvatarReevaluationPolicy.shouldHonorThemedHold(
                forceReevaluate = true,
                sameKeyHeld = true,
            )
        )
        assertFalse(
            PanelAvatarReevaluationPolicy.shouldHonorThemedHold(
                forceReevaluate = false,
                sameKeyHeld = false,
            )
        )
    }

    @Test
    fun deferredUnlockPassesRejectStaleRowsAndReturnToHiddenContent() {
        val base = PanelAvatarReevaluationPolicy.canReapplyAfterLeavingPublicForm(
            snapshotCurrent = true,
            attached = true,
            showingPublic = false,
            initialKey = "row-a",
            currentKey = "row-a",
        )
        assertTrue(base)
        assertFalse(
            PanelAvatarReevaluationPolicy.canReapplyAfterLeavingPublicForm(
                snapshotCurrent = false,
                attached = true,
                showingPublic = false,
                initialKey = "row-a",
                currentKey = "row-a",
            )
        )
        assertFalse(
            PanelAvatarReevaluationPolicy.canReapplyAfterLeavingPublicForm(
                snapshotCurrent = true,
                attached = false,
                showingPublic = false,
                initialKey = "row-a",
                currentKey = "row-a",
            )
        )
        assertFalse(
            PanelAvatarReevaluationPolicy.canReapplyAfterLeavingPublicForm(
                snapshotCurrent = true,
                attached = true,
                showingPublic = true,
                initialKey = "row-a",
                currentKey = "row-a",
            )
        )
        // The view was recycled for a different notification before the 256 ms post fired.
        assertFalse(
            PanelAvatarReevaluationPolicy.canReapplyAfterLeavingPublicForm(
                snapshotCurrent = true,
                attached = true,
                showingPublic = false,
                initialKey = "row-a",
                currentKey = "row-b",
            )
        )
    }
}
