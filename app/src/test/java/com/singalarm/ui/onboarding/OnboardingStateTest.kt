package com.singalarm.ui.onboarding

import com.singalarm.ui.AppPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {
    private class FakePreferences : OnboardingPreferences {
        private val map = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = map[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) {
            map[key] = value
        }
    }

    @Test
    fun pageMappingIncludesSevenCorePagesAndExcludesOthers() {
        assertEquals(OnboardingPageKey.ALARMS, AppPage.ALARMS.toOnboardingKey())
        assertEquals(OnboardingPageKey.EDITOR, AppPage.ADD_ALARM.toOnboardingKey())
        assertEquals(OnboardingPageKey.EDITOR, AppPage.EDIT_ALARM.toOnboardingKey())
        assertEquals(OnboardingPageKey.REPEAT, AppPage.REPEAT.toOnboardingKey())
        assertEquals(OnboardingPageKey.LIBRARY, AppPage.LIBRARY.toOnboardingKey())
        assertEquals(OnboardingPageKey.RECOGNITION, AppPage.RECOGNITION.toOnboardingKey())
        assertEquals(OnboardingPageKey.PREVIEW, AppPage.PREVIEW.toOnboardingKey())
        assertEquals(OnboardingPageKey.SETTINGS, AppPage.SETTINGS.toOnboardingKey())

        assertNull(AppPage.FIRST_PERMISSION.toOnboardingKey())
        assertNull(AppPage.PERMISSIONS.toOnboardingKey())
        assertNull(AppPage.ABOUT.toOnboardingKey())
        assertNull(AppPage.ABOUT_DOC.toOnboardingKey())
        assertNull(AppPage.DIAGNOSTICS.toOnboardingKey())
        assertNull(AppPage.RING_CALENDAR.toOnboardingKey())
    }

    @Test
    fun homePageAsksIntroConfirmationOnceBeforeShowingSpotlight() {
        val store = OnboardingStore(FakePreferences())
        assertTrue(store.shouldAskIntro(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        assertFalse(store.shouldShow(OnboardingPageKey.ALARMS, isBlockedByDialog = false))

        store.markIntroConfirmed()
        assertFalse(store.shouldAskIntro(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        assertTrue(store.shouldShow(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        // 其他页面不弹开场询问，直接展示
        assertFalse(store.shouldAskIntro(OnboardingPageKey.SETTINGS, isBlockedByDialog = false))
        assertTrue(store.shouldShow(OnboardingPageKey.SETTINGS, isBlockedByDialog = false))
    }

    @Test
    fun skipMarksOnlyCurrentPageSeen() {
        val store = OnboardingStore(FakePreferences())
        store.markIntroConfirmed()
        assertTrue(store.shouldShow(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        assertTrue(store.shouldShow(OnboardingPageKey.SETTINGS, isBlockedByDialog = false))

        store.markSeen(OnboardingPageKey.ALARMS)
        assertFalse(store.shouldShow(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        assertTrue(store.shouldShow(OnboardingPageKey.SETTINGS, isBlockedByDialog = false))
    }

    @Test
    fun editorGuideRepeatsUntilUserActuallySavesAnAlarm() {
        val store = OnboardingStore(FakePreferences())
        assertTrue(store.shouldShow(OnboardingPageKey.EDITOR, isBlockedByDialog = false))

        store.markSeen(OnboardingPageKey.EDITOR)
        assertTrue(store.shouldShow(OnboardingPageKey.EDITOR, isBlockedByDialog = false))

        store.markAlarmCreated()
        assertFalse(store.shouldShow(AppPage.ADD_ALARM.toOnboardingKey(), isBlockedByDialog = false))
        assertFalse(store.shouldShow(AppPage.EDIT_ALARM.toOnboardingKey(), isBlockedByDialog = false))

        store.resetAll()
        assertTrue(store.shouldShow(AppPage.ADD_ALARM.toOnboardingKey(), isBlockedByDialog = false))
    }

    @Test
    fun disableAllSuppressesEveryUnseenPageUntilReset() {
        val store = OnboardingStore(FakePreferences())
        store.disableAll()
        assertFalse(store.shouldAskIntro(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        OnboardingPageKey.entries.forEach { key ->
            assertFalse(store.shouldShow(key, isBlockedByDialog = false))
        }

        store.resetAll()
        assertFalse(store.isDisabledAll())
        assertTrue(store.shouldAskIntro(OnboardingPageKey.ALARMS, isBlockedByDialog = false))
        store.markIntroConfirmed()
        OnboardingPageKey.entries.forEach { key ->
            assertTrue(store.shouldShow(key, isBlockedByDialog = false))
        }
    }

    @Test
    fun resolveStepsSkipsCountdownWhenNoEnabledAlarmAndSplitsFabIntoTwoSteps() {
        val store = OnboardingStore(FakePreferences())
        val availableNoAlarms = setOf(OnboardingCatalog.TARGET_ALARMS_FAB)
        val resolved = store.resolveSteps(OnboardingPageKey.ALARMS, availableNoAlarms)
        assertEquals(
            listOf(OnboardingCatalog.STEP_ALARMS_FAB_DRAG, OnboardingCatalog.STEP_ALARMS_FAB_CLICK),
            resolved.map { it.stepId }
        )
    }

    @Test
    fun editorHasTwelveTopToBottomStepsWithSaveLast() {
        val steps = OnboardingCatalog.stepsFor(OnboardingPageKey.EDITOR)
        assertEquals(12, steps.size)
        assertEquals(OnboardingCatalog.TARGET_EDITOR_AM_PM, steps.first().stepId)
        assertEquals(OnboardingCatalog.TARGET_EDITOR_SAVE, steps.last().stepId)
    }

    @Test
    fun settingsHasTwelveIndividualRows() {
        val steps = OnboardingCatalog.stepsFor(OnboardingPageKey.SETTINGS)
        assertEquals(12, steps.size)
        assertEquals(OnboardingCatalog.TARGET_SETTINGS_RECOGNITION, steps.first().stepId)
        assertEquals(OnboardingCatalog.TARGET_SETTINGS_REPLAY, steps.last().stepId)
    }

    @Test
    fun labelPageHasTwoSteps() {
        val steps = OnboardingCatalog.stepsFor(OnboardingPageKey.LABEL)
        assertEquals(
            listOf(OnboardingCatalog.TARGET_LABEL_ADD, OnboardingCatalog.TARGET_LABEL_LIST),
            steps.map { it.stepId }
        )
    }
}
