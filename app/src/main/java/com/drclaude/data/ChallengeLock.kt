package com.drclaude.data

/**
 * THE GAME WAITS FOR A GREEN GLUCOSE. The challenge page, its quiz and the window of a finished challenge
 * open, on every phone, only while the big number of the home page is green: a fresh reading between 70 and
 * 170. Not in a low, not in a high, not without a signal. Only the DOOR is closed: what is already open stays open, and once
 * closed it opens again when the number is green again.
 *
 * It changes nothing to an alarm or a dose.
 */
enum class ChallengeLock {
    LOW, HIGH,
    /** Orange: not a high any more, or not yet, and not green either. */
    NEARLY,
    /** No reading, or none lately: nothing says the glucose is fine. */
    NO_SIGNAL;

    companion object {
        /** The green of the home page (ui/theme/Color.kt, statusOf). */
        const val GREEN_FROM = 70
        const val GREEN_TO = 170

        /** Why it stays closed, or null when it may open. */
        fun of(reading: GlucoseReading?, now: Long): ChallengeLock? = when {
            reading == null || now - reading.timestampMs > GlucoseAlert.FRESHNESS_WINDOW_MS -> NO_SIGNAL
            reading.valueMgDl < GREEN_FROM -> LOW
            reading.valueMgDl > ChallengeEngine.HIGH -> HIGH
            reading.valueMgDl > GREEN_TO -> NEARLY
            else -> null
        }
    }
}
