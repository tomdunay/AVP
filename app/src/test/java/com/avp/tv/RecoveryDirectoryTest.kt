package com.avp.tv

import com.avp.tv.data.iptv.*
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.player.*
import com.avp.tv.ui.iptv.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RecoveryDirectoryTest {
    @Test fun modernFireAutoKeepsTheHardwareSurface() {
        val profile = DevicePlaybackProfile(false, true, 30)
        assertFalse(profile.disableDirectRendering(HwDecodingMode.AUTO))
        assertTrue(profile.disableDirectRendering(HwDecodingMode.DECODING_ONLY))
    }

    @Test fun liveRecoveryNeedsBothVideoAndTimeToStop() {
        val progress = LiveProgress()
        assertFalse(progress.frozen(0, 0, 0))
        assertFalse(progress.frozen(20000, 0, 0))
        assertFalse(progress.frozen(21000, 500, 1))
        assertFalse(progress.frozen(36000, 500, 2))
        assertFalse(progress.frozen(51000, 550, 2))
        assertFalse(progress.frozen(65000, 550, 2))
        assertTrue(progress.frozen(66000, 550, 2))
    }

    @Test fun cacheIsBoundedAndRelaxesOnNextItem() {
        val policy = StreamRecovery()
        policy.stall()
        assertEquals(1500, policy.cache(1500))
        policy.stall()
        assertEquals(2500, policy.cache(1500))
        repeat(25) { policy.increaseCache() }
        policy.open(true)
        assertEquals(5500, policy.cache(1500))
        repeat(10) { policy.open(false) }
        assertEquals(1500, policy.cache(1500))
    }

    @Test fun decoderRetryIsLimitedToOnePerItem() {
        val policy = StreamRecovery()
        assertFalse(policy.recoverDecoder(false))
        assertTrue(policy.recoverDecoder(true))
        policy.open(true)
        assertFalse(policy.recoverDecoder(true))
        policy.open(false)
        assertTrue(policy.recoverDecoder(true))
    }

    @Test fun droppedFileIsNotMistakenForItsEnd() {
        val policy = StreamRecovery()
        policy.open(false)
        policy.onOpened()
        assertEquals(StopAction.RECONNECT, policy.onEnd(600_000, 3_600_000, true))
        assertEquals(StopAction.FINISHED, policy.onEnd(3_590_000, 3_600_000, true))
        assertEquals(StopAction.FINISHED, policy.onEnd(600_000, 0, true))
        assertEquals(StopAction.FINISHED, policy.onEnd(600_000, 3_600_000, false))
    }

    @Test fun fileThatAlwaysStopsAtOnePlaceIsFinished() {
        val policy = StreamRecovery()
        policy.open(false)
        policy.onOpened()
        assertEquals(StopAction.RECONNECT, policy.onEnd(600_000, 3_600_000, true))
        policy.open(true)
        // The server is still away: this says nothing about the file.
        repeat(5) { assertEquals(StopAction.RECONNECT, policy.onEnd(600_000, 3_600_000, true)) }
        policy.onOpened()
        assertEquals(StopAction.RECONNECT, policy.onEnd(601_000, 3_600_000, true))
        assertEquals(StopAction.FINISHED, policy.onEnd(602_000, 3_600_000, true))
    }

    @Test fun networkErrorsKeepHardwareDecoding() {
        val policy = StreamRecovery()
        policy.open(false)
        assertEquals(StopAction.RECONNECT, policy.onError(remote = true, hardware = true))
        policy.onOpened()
        policy.onAdvanced()
        assertEquals(StopAction.RECONNECT, policy.onError(remote = true, hardware = true))
        assertFalse(policy.software)
        policy.open(true)
        policy.onOpened()
        assertEquals(StopAction.SOFTWARE_DECODER, policy.onError(remote = true, hardware = true))
        assertTrue(policy.software)
        policy.startOver()
        assertFalse(policy.software)
        policy.open(false)
        assertEquals(StopAction.SOFTWARE_DECODER, policy.onError(remote = false, hardware = true))
        assertEquals(StopAction.GIVE_UP, policy.onError(remote = false, hardware = true))
    }

    @Test fun onlyStreamsThatPlayedGetALongRetry() {
        val policy = StreamRecovery()
        policy.open(false)
        assertEquals(3, policy.maxAttempts(live = true))
        assertEquals(2, policy.maxAttempts(live = false))
        policy.onAdvanced()
        policy.open(true)
        assertEquals(12, policy.maxAttempts(live = true))
        assertTrue((1..12).sumOf { StreamRecovery.retryDelayMs(it) } in 50_000L..75_000L)
        policy.open(false)
        assertEquals(3, policy.maxAttempts(live = true))
    }

    @Test fun skipsToNearbyChapterOrClampedFallback() {
        val chapters = listOf(0L to "Start", 44000L to "Act 1", 600000L to "Act 2")
        assertEquals(44000L, introTarget(1000, 700000, chapters))
        assertEquals(140000L, introTarget(50000, 700000, chapters))
        assertEquals(69000L, introTarget(50000, 70000, emptyList()))
    }

    @Test fun numbersAreUniqueAndRemovable() {
        val labels = mapOf("a" to 8)
        assertNull(labels.assign("b", 8))
        assertNull(labels.assign("a", 0))
        assertTrue(labels.assign("a", null)!!.isEmpty())
    }

    @Test fun numbersCrossSourcesAndRespectPrivacy() = runBlocking {
        val labels = mapOf("a" to 12, "b" to 3)
        val index = ChannelSearch(listOf(IptvCountryGroup("US", listOf(IptvChannel("a","A","a","US")))))
            .extend(listOf(IptvCountryGroup("UK", listOf(IptvChannel("b","B","b","UK")))))
        assertEquals("b", index.find("#3", emptySet(), emptySet(), labels).single().streamUrl)
        assertEquals("a", index.find("#12", emptySet(), emptySet(), labels).single().streamUrl)
        assertTrue(index.find("#12", setOf("a"), emptySet(), labels).isEmpty())
    }
}
