package com.drclaude.data

import com.drclaude.ui.theme.GlucoseStatus
import com.drclaude.ui.theme.statusOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The quiz opens while the number on the home page is green, and at no other moment. */
class ChallengeLockTest {

    private val now = 1_700_000_000_000L
    private fun at(value: Int, minAgo: Long = 1) = ChallengeLock.of(GlucoseReading(now - minAgo * 60_000L, value), now)

    @Test fun opensExactlyWhenTheHomeNumberIsGreen() {
        for (v in 20..500) assertEquals("$v", statusOf(v) == GlucoseStatus.GOOD, at(v) == null)
    }

    @Test fun saysWhyItIsClosed() {
        for (v in listOf(40, 59, 60, 69)) assertEquals("$v", ChallengeLock.LOW, at(v))
        for (v in listOf(181, 250, 400)) assertEquals("$v", ChallengeLock.HIGH, at(v))
        for (v in listOf(171, 180)) assertEquals("$v", ChallengeLock.NEARLY, at(v))
    }

    @Test fun closedWithoutAFreshReading() {
        for (v in listOf(55, 120, 250)) assertEquals("$v", ChallengeLock.NO_SIGNAL, at(v, minAgo = 16))
        assertEquals(ChallengeLock.NO_SIGNAL, ChallengeLock.of(null, now))
        assertNull(at(120, minAgo = 15))
    }
}
