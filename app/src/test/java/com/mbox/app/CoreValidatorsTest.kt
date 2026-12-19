package com.mbox.app

import com.mbox.app.models.UserProfile
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.M3uParser
import com.mbox.app.utils.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreValidatorsTest {

    @Test
    fun usernameValidation_rejectsInvalidAndReserved() {
        assertFalse(InputValidator.validateUsernameFormat("").isValid)
        assertFalse(InputValidator.validateUsernameFormat("ab").isValid)
        assertFalse(InputValidator.validateUsernameFormat("bad user!").isValid)
        assertFalse(InputValidator.validateUsernameFormat("admin").isValid)
        assertFalse(InputValidator.validateUsernameFormat("MBOX").isValid)
        assertTrue(InputValidator.validateUsernameFormat("Stream_Master01").isValid)
        assertEquals("stream_master01", InputValidator.normalizeUsername("  Stream_Master01 "))
    }

    @Test
    fun streamAndWebUrls_validateSchemesSafely() {
        assertTrue(InputValidator.isSafeStreamUrl("http://192.26.219.10:8080/live/channel.ts"))
        assertTrue(InputValidator.isSafeStreamUrl("https://example.com/live/index.m3u8"))
        assertFalse(InputValidator.isSafeStreamUrl("javascript:alert(1)"))
        assertFalse(InputValidator.isSafeStreamUrl("file:///etc/passwd"))
        assertFalse(InputValidator.isSafeWebUrl("intent://evil#Intent;end"))
    }

    @Test
    fun imageMagicBytes_rejectsNonImagePayloads() {
        val svg = "<svg onload=alert(1)>".toByteArray()
        assertFalse(InputValidator.isImageMagicBytes(svg))
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        assertTrue(InputValidator.isImageMagicBytes(jpeg))
    }

    @Test
    fun m3uParser_parsesChannelsAndSkipsInvalidUrls() {
        val raw = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://cdn.example.com/logo.png" group-title="Sports",MBOX Sports HD
            #EXTVLCOPT:http-user-agent=CustomUA/1.0
            https://stream.example.com/sports/index.m3u8
            #EXTINF:-1,Bad Entry
            javascript:alert(1)
            #EXTINF:-1 group-title="Cinema",Action Film
            http://192.168.1.10:8080/movie.mp4
        """.trimIndent()

        val result = M3uParser.parse(raw)
        assertEquals(2, result.items.size)
        assertEquals(1, result.skippedCount)
        assertEquals("MBOX Sports HD", result.items[0].title)
        assertEquals("Sports", result.items[0].group)
        assertEquals("CustomUA/1.0", result.items[0].userAgent)
        assertEquals("live", result.items[0].type)
        assertEquals("movie", result.items[1].type)
    }

    @Test
    fun userProfile_completenessAndBanFlags() {
        val incomplete = UserProfile(uid = "u1", name = "Test", username = "", profileCompleted = true)
        assertFalse(incomplete.isComplete)
        val complete = UserProfile(uid = "u1", name = "Test", username = "test_user", profileCompleted = true)
        assertTrue(complete.isComplete)
        assertFalse(complete.isBanned)
        val banned = complete.copy(accountStatus = "banned")
        assertTrue(banned.isBanned)
    }

    @Test
    fun timeUtils_formatsDurations() {
        assertEquals("01:05", TimeUtils.formatDurationMs(65_000L))
        assertEquals("1:01:05", TimeUtils.formatDurationMs(3_665_000L))
    }
}
