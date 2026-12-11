package ai.ocinfinity.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DayBucketTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = System.currentTimeMillis()

    @Test
    fun `recent sessions are today`() {
        assertEquals("today", dayBucket(now - 60_000))
    }

    @Test
    fun `one day back is yesterday`() {
        assertEquals("yesterday", dayBucket(now - day - 60_000))
    }

    @Test
    fun `within a week is this week`() {
        assertEquals("this week", dayBucket(now - 3 * day))
    }

    @Test
    fun `older than a week is earlier`() {
        assertEquals("earlier", dayBucket(now - 30 * day))
    }

    @Test
    fun `missing timestamps are earlier`() {
        assertEquals("earlier", dayBucket(0))
    }
}
