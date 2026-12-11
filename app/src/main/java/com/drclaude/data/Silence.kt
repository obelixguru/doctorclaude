package com.drclaude.data

/**
 * Why no reading arrives, when the phone can tell: the NO SIGNAL card then names the cause instead of the sensor.
 * Looked at only while the readings are late; nothing here touches an alarm, a dose or the analysis.
 */
sealed interface Silence {
    /** This phone has no working internet: nothing new can come in. */
    data object HereOffline : Silence

    /** The person's phone has not answered the server since [sinceMs] (this phone's clock): no internet, or off. */
    data class PhoneGone(val sinceMs: Long) : Silence

    /** The person's phone answers the server: LibreLink on it sends nothing. */
    data object PhoneOnline : Silence

    /** This is the person's own phone, and it is online: LibreLink sends nothing. */
    data object OwnOnline : Silence

    companion object {
        /** A child's phone answers every two minutes: past this, it is gone. */
        const val GONE_MS = 10 * 60_000L

        /**
         * [seenAgeMs]: how long ago the person's phone last answered, null when unknown or never asked.
         * Null result: nothing known, the card keeps its general words.
         */
        fun of(hereOnline: Boolean, ownPhone: Boolean, seenAgeMs: Long?, nowMs: Long): Silence? = when {
            !hereOnline -> HereOffline
            ownPhone -> OwnOnline
            seenAgeMs == null -> null
            seenAgeMs > GONE_MS -> PhoneGone(nowMs - seenAgeMs)
            else -> PhoneOnline
        }
    }
}
