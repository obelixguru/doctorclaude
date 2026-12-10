package com.drclaude.data

/**
 * THE GAME WAITS FOR A NORMAL GLUCOSE. On the child's phone the challenge page (and its quiz) does not
 * open during a low or a high: first the glucose, then the game. Only the DOOR is closed — a page
 * already open stays open, and once closed it opens again when the glucose is back in range.
 *
 * The range is the one of the challenge itself, 70 to 180. It changes nothing to an alarm or a dose.
 */
enum class ChallengeLock {
    LOW, HIGH,
    /** The last reading was out of range and no newer one came: nothing says it is over. */
    NO_SIGNAL;

    companion object {
        /** Why the page stays closed, or null when it may open. Without any reading, it may. */
        fun of(reading: GlucoseReading?, now: Long): ChallengeLock? {
            val v = reading?.valueMgDl ?: return null
            return when {
                v in ChallengeEngine.LOW..ChallengeEngine.HIGH -> null
                now - reading.timestampMs > GlucoseAlert.FRESHNESS_WINDOW_MS -> NO_SIGNAL
                v < ChallengeEngine.LOW -> LOW
                else -> HIGH
            }
        }
    }
}
