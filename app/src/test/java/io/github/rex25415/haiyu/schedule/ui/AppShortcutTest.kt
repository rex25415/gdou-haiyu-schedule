package io.github.rex25415.haiyu.schedule.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppShortcutTest {

    @Test
    fun manifestKeysMapToTheirDestinations() {
        assertEquals(AppShortcut.ADD_DDL, AppShortcut.fromIntentKey("ddl"))
        assertEquals(AppShortcut.EMPTY_CLASSROOM, AppShortcut.fromIntentKey("empty_classroom"))
        assertEquals(AppShortcut.REFRESH_SCHEDULE, AppShortcut.fromIntentKey("refresh_schedule"))
    }

    @Test
    fun parserToleratesOuterWhitespaceAndCase() {
        assertEquals(AppShortcut.ADD_DDL, AppShortcut.fromIntentKey("  DDL  "))
        assertEquals(AppShortcut.EMPTY_CLASSROOM, AppShortcut.fromIntentKey("EMPTY_CLASSROOM"))
        assertEquals(AppShortcut.REFRESH_SCHEDULE, AppShortcut.fromIntentKey("Refresh_Schedule\n"))
    }

    @Test
    fun missingOrUnknownKeyIsIgnoredInsteadOfGuessNavigating() {
        assertNull(AppShortcut.fromIntentKey(null))
        assertNull(AppShortcut.fromIntentKey(""))
        assertNull(AppShortcut.fromIntentKey("   "))
        assertNull(AppShortcut.fromIntentKey("settings"))
        assertNull(AppShortcut.fromIntentKey("ddl_extra"))
    }

    @Test
    fun intentContractConstantsAreStableForManifestReview() {
        assertEquals(
            "io.github.rex25415.haiyu.schedule.action.APP_SHORTCUT",
            AppShortcut.ACTION
        )
        assertEquals("shortcut_destination", AppShortcut.EXTRA_KEY)
    }
}
