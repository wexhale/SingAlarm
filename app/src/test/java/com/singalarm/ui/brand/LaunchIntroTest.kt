package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchIntroTest {
    @Test fun emptyInstallationCreatesPending() {
        assertEquals(IntroEntry.CreatePending, introEntry(null, false))
    }

    @Test fun interruptedInstallationOnlyPrompts() {
        assertEquals(IntroEntry.Prompt, introEntry("pending", true))
    }

    @Test fun completedAndUnknownStatesOpenApp() {
        for (state in listOf("done", "future")) {
            assertEquals(IntroEntry.OpenApp, introEntry(state, false))
        }
    }

    @Test fun existingInstallationMigratesToDone() {
        assertEquals(IntroEntry.Migrate, introEntry(null, true))
    }

    @Test fun animationIsOptIn() {
        assertEquals(false, DEFAULT_BRAND_ANIMATION)
    }
}
