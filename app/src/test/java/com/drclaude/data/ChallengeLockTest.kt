package com.drclaude.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The challenge page opens in range only; a lost signal never counts as a way out of a high or a low. */
class ChallengeLockTest {

    private val now = 1_700_000_000_000L
    private fun at(value: Int, minAgo: Long = 1) = ChallengeLock.of(GlucoseReading(now - minAgo * 60_000L, value), now)

    @Test fun opensInRange() {
        for (v in listOf(70, 71, 120, 175, 180)) assertNull("$v", at(v))
    }

    @Test fun closedInAHypoAndInAHyper() {
        for (v in listOf(40, 59, 60, 69)) assertEquals("$v", ChallengeLock.LOW, at(v))
        for (v in listOf(181, 250, 400)) assertEquals("$v", ChallengeLock.HIGH, at(v))
    }

    @Test fun losingTheSignalDoesNotOpenIt() {
        assertEquals(ChallengeLock.NO_SIGNAL, at(250, minAgo = 60))
        assertEquals(ChallengeLock.NO_SIGNAL, at(55, minAgo = 16))
        assertNull(at(120, minAgo = 60))
    }

    @Test fun opensWithoutAnyReading() = assertNull(ChallengeLock.of(null, now))
}
