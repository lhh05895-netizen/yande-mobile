package app.yandemobile.client.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RankingKeyTest {

    private fun key(
        period: RankingPeriod,
        year: Int,
        month: Int,
        day: Int = 1,
    ) = RankingKey(period, year, month, day)

    @Test
    fun `daily label is the date`() {
        assertEquals("2026-12-03", key(RankingPeriod.DAY, 2026, 12, 3).displayLabel())
    }

    @Test
    fun `monthly label has no day`() {
        assertEquals("2026-11", key(RankingPeriod.MONTH, 2026, 11).displayLabel())
    }

    @Test
    fun `weekly label spans monday to sunday`() {
        // 2026-12-03 is a Thursday; the week runs from 11-30 (Mon) to 12-06 (Sun).
        val range = key(RankingPeriod.WEEK, 2026, 12, 3).weekRange()

        assertEquals(2026, range.startYear)
        assertEquals(11, range.startMonth)
        assertEquals(30, range.startDay)
        assertEquals(12, range.endMonth)
        assertEquals(6, range.endDay)
    }

    @Test
    fun `weekly range puts sunday at the end of its own week`() {
        // 2026-12-06 is a Sunday and must stay in the week starting 11-30, not start a new one.
        val range = key(RankingPeriod.WEEK, 2026, 12, 6).weekRange()

        assertEquals(11, range.startMonth)
        assertEquals(30, range.startDay)
    }

    @Test
    fun `previous day crosses a month boundary`() {
        val previous = RankingKey.previous(key(RankingPeriod.DAY, 2026, 12, 1))

        assertEquals(key(RankingPeriod.DAY, 2026, 11, 30), previous)
    }

    @Test
    fun `previous day crosses a year boundary`() {
        val previous = RankingKey.previous(key(RankingPeriod.DAY, 2026, 1, 1))

        assertEquals(key(RankingPeriod.DAY, 2025, 12, 31), previous)
    }

    @Test
    fun `previous month from january lands in the prior december`() {
        val previous = RankingKey.previous(key(RankingPeriod.MONTH, 2026, 1, 1))

        assertEquals(RankingPeriod.MONTH, previous.period)
        assertEquals(2025, previous.year)
        assertEquals(12, previous.month)
    }

    @Test
    fun `previous month handles february correctly`() {
        val previous = RankingKey.previous(key(RankingPeriod.MONTH, 2026, 3, 1))

        // Calendar arithmetic, not a fixed 30-day offset, so February is 28/29 days.
        assertEquals(2, previous.month)
    }

    @Test
    fun `previous week steps back seven days`() {
        val previous = RankingKey.previous(key(RankingPeriod.WEEK, 2026, 12, 3))

        assertEquals(2026, previous.year)
        assertEquals(11, previous.month)
        assertEquals(26, previous.day)
    }

    @Test
    fun `next is null for the current period`() {
        val current = RankingKey.current(RankingPeriod.DAY)

        assertNull(RankingKey.next(current))
    }

    @Test
    fun `next is available for a past period`() {
        val past = RankingKey.previous(RankingKey.current(RankingPeriod.MONTH))

        assertTrue(RankingKey.next(past) != null)
    }

    @Test
    fun `next refuses to go past the current period`() {
        // Two months ago can step forward; today cannot.
        val twoAgo = RankingKey.previous(
            RankingKey.previous(RankingKey.current(RankingPeriod.MONTH)),
        )
        val oneAgo = RankingKey.next(twoAgo)!!

        assertEquals(RankingKey.previous(RankingKey.current(RankingPeriod.MONTH)), oneAgo)
    }

    @Test
    fun `gallery keys differ per period and date`() {
        val a = key(RankingPeriod.DAY, 2026, 12, 3).galleryKey
        val b = key(RankingPeriod.DAY, 2026, 12, 4).galleryKey
        val c = key(RankingPeriod.MONTH, 2026, 12, 3).galleryKey

        assertNotEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun `current period reports itself as current`() {
        val now = RankingKey.current(RankingPeriod.DAY)

        assertTrue(now.isCurrent())
        assertFalse(RankingKey.previous(now).isCurrent())
    }
}
