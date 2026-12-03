package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppThemeTest {
    @Test fun invalidOrMissingPreferenceUsesMidnight() {
        listOf(null, true, 1, "unknown").forEach {
            assertEquals(AppTheme.Midnight, AppTheme.parse(it))
        }
    }

    @Test fun storedIdentifiersRoundTrip() {
        mapOf("graphite_mint" to AppTheme.Graphite, "midnight_teal" to AppTheme.Midnight).forEach { (id, theme) ->
            assertEquals(id, theme.id)
            assertEquals(theme, AppTheme.parse(id))
        }
    }
}
