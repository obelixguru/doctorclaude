package com.drclaude.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-app update follows an announcement only if it is for this build, newer, from our storage
 *  and fingerprinted — anything else is ignored (no banner, no download). */
class UpdateRulesTest {
    private val id = "com.drclaude.debug"
    private val ok = UpdateInfo(
        applicationId = id, versionCode = 44, versionName = "4.4",
        url = UpdateRules.STORAGE + "update/com.drclaude.debug-44.apk",
        sha256 = "a".repeat(64), size = 23_000_000,
    )

    @Test fun accepts_a_newer_build_of_this_app_from_our_storage() = assertTrue(UpdateRules.accept(ok, id, 43))
    @Test fun ignores_the_same_or_an_older_version() {
        assertFalse(UpdateRules.accept(ok, id, 44))
        assertFalse(UpdateRules.accept(ok, id, 45))
    }
    @Test fun ignores_another_build_of_the_app() = assertFalse(UpdateRules.accept(ok, "com.drclaude", 43))
    @Test fun ignores_an_apk_from_anywhere_else() {
        assertFalse(UpdateRules.accept(ok.copy(url = "https://evil.example/app.apk"), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(url = UpdateRules.STORAGE.replace("https://", "http://") + "x.apk"), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(url = UpdateRules.STORAGE + "../other/x.apk"), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(url = UpdateRules.STORAGE + "x.apk?redirect=https://evil"), id, 43))
    }
    @Test fun needs_a_real_fingerprint_and_size() {
        assertFalse(UpdateRules.accept(ok.copy(sha256 = ""), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(sha256 = "A".repeat(64)), id, 43)) // parse() lowercases first
        assertFalse(UpdateRules.accept(ok.copy(sha256 = "a".repeat(63)), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(size = 0), id, 43))
        assertFalse(UpdateRules.accept(ok.copy(size = UpdateRules.MAX_SIZE + 1), id, 43))
    }
    @Test fun manifest_lives_next_to_the_apks() =
        assertEquals(UpdateRules.STORAGE + "update/com.drclaude.debug.json", UpdateRules.manifestUrl(id))
    /** 5.0 is kept as build 53 for the phones on 5.1 (52): offered there, gone once on it or past it. */
    @Test fun the_way_back_is_a_higher_build_of_the_previous_version() {
        val back = ok.copy(versionCode = 53, versionName = "5.0")
        assertEquals(UpdateRules.STORAGE + "update/com.drclaude.debug.back.json", UpdateRules.backUrl(id))
        assertTrue(UpdateRules.accept(back, id, 52))
        assertFalse(UpdateRules.accept(back, id, 53))
        assertFalse(UpdateRules.accept(back, id, 54))
    }
    @Test fun percent_stays_between_0_and_100() {
        assertEquals(0, UpdateRules.percent(0, 100))
        assertEquals(45, UpdateRules.percent(45, 100))
        assertEquals(100, UpdateRules.percent(150, 100))
        assertEquals(0, UpdateRules.percent(10, 0))
    }
}
