package io.github.rex25415.haiyu.schedule

import io.github.rex25415.haiyu.schedule.util.MAX_CRASH_STACK_CHARS
import io.github.rex25415.haiyu.schedule.util.formatCrashRecord
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {

    @Test
    fun crashRecordContainsVersionTimeAndExceptionType() {
        val record = formatCrashRecord(
            versionName = "9.9.9-test",
            versionCode = 999,
            timestampMs = 1_800_000_000_000L,
            throwable = IllegalStateException("boom")
        )
        assertTrue(record.contains("9.9.9-test"))
        assertTrue(record.contains("999"))
        assertTrue(record.contains("IllegalStateException"))
        assertTrue(record.contains("boom"))
    }

    @Test
    fun hugeStackTraceIsTruncatedAndNeverExceedsLimit() {
        val deep = generateSequence<Throwable>(IllegalStateException("root")) { cause ->
            RuntimeException("wrapper", cause)
        }.take(700).last()
        val record = formatCrashRecord("3.7.1", 371, 1_800_000_000_000L, deep)
        assertTrue(record.length < 8_100)
        assertTrue(record.length <= MAX_CRASH_STACK_CHARS + 100)
        assertFalse(record.endsWith("wrapper"))
    }
}
