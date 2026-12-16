package com.drclaude.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The reading line on the glucose chart snaps to the closest REAL reading, never to a value made up
 *  between two of them. */
class NearestReadingTest {
    private val min = 60_000L
    // Readings every 5 minutes, then a 40-minute gap (the sensor said nothing), then two more.
    private val ts = longArrayOf(0, 5 * min, 10 * min, 15 * min, 55 * min, 60 * min)

    @Test fun before_the_first_reading_takes_the_first() = assertEquals(0, nearestReadingIndex(ts, -30 * min))
    @Test fun after_the_last_reading_takes_the_last() = assertEquals(5, nearestReadingIndex(ts, 90 * min))
    @Test fun on_a_reading_takes_it() = assertEquals(2, nearestReadingIndex(ts, 10 * min))
    @Test fun between_two_takes_the_closer() {
        assertEquals(1, nearestReadingIndex(ts, 6 * min))
        assertEquals(2, nearestReadingIndex(ts, 9 * min))
    }
    @Test fun a_tie_takes_the_earlier() = assertEquals(0, nearestReadingIndex(ts, 2 * min + 30_000))
    @Test fun inside_a_gap_takes_the_closer_edge() {
        assertEquals(3, nearestReadingIndex(ts, 30 * min))
        assertEquals(4, nearestReadingIndex(ts, 40 * min))
    }
    @Test fun a_single_reading_is_always_the_one() = assertEquals(0, nearestReadingIndex(longArrayOf(7 * min), 0))
}
