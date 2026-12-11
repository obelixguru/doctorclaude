package com.drclaude.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where a phone was: degrees, precision in metres, and its battery (0-100, -1 unknown). */
data class Place(val lat: Double, val lon: Double, val precisionM: Int, val battery: Int, val atMs: Long)

/**
 * A place, closed before it leaves the phone. The key comes from the person's id in the CGM account, which both phones
 * know and the database does not hold: a copy of the database shows nothing. AES-256-GCM, a new nonce each time.
 */
object PlaceBox {
    private const val NONCE = 12
    private const val TAG_BITS = 128

    private fun key(patientId: String) = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest("drclaude-place-v1:$patientId".toByteArray(Charsets.UTF_8)), "AES",
    )

    fun seal(p: Place, patientId: String): String {
        val nonce = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }
        val text = String.format(Locale.US, "%.6f;%.6f;%d;%d;%d", p.lat, p.lon, p.precisionM, p.battery, p.atMs)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, key(patientId), GCMParameterSpec(TAG_BITS, nonce)) }
        return Base64.getEncoder().encodeToString(nonce + c.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** Null for what was not closed for this person. */
    fun open(box: String, patientId: String): Place? = runCatching {
        val raw = Base64.getDecoder().decode(box)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key(patientId), GCMParameterSpec(TAG_BITS, raw, 0, NONCE)) }
        val f = String(c.doFinal(raw, NONCE, raw.size - NONCE), Charsets.UTF_8).split(';')
        Place(f[0].toDouble(), f[1].toDouble(), f[2].toInt(), f[3].toInt(), f[4].toLong())
            .takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    }.getOrNull()
}
