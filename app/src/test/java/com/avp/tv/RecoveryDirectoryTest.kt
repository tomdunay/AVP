package com.avp.tv

import com.avp.tv.player.*
import com.avp.tv.ui.iptv.*
import com.avp.tv.data.iptv.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RecoveryDirectoryTest {
    @Test fun modernFireAutoKeepsTheHardwareSurface() {
        val profile = DevicePlaybackProfile(false, true, 30)
        assertFalse(profile.disableDirectRendering(com.avp.tv.data.model.HwDecodingMode.AUTO))
        assertTrue(profile.disableDirectRendering(com.avp.tv.data.model.HwDecodingMode.DECODING_ONLY))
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

    @Test fun skipsToNearbyChapterOrClampedFallback() {
        val chapters = listOf(0L to "Start", 44000L to "Act 1", 600000L to "Act 2")
        assertEquals(44000L, introTarget(1000, 700000, chapters))
        assertEquals(140000L, introTarget(50000, 700000, chapters))
        assertEquals(69000L, introTarget(50000, 70000, emptyList()))
    }

    @Test fun numbersAreUniqueAndRemovable() {
        val labels = mapOf("a" to ChannelLabel("Sports", 8))
        assertNull(labels.assign("b", ChannelLabel("News", 8)))
        assertNull(labels.assign("a", ChannelLabel("", 0)))
        assertTrue(labels.assign("a", ChannelLabel("", null))!!.isEmpty())
    }

    @Test fun groupsAndNumbersCrossSourcesAndRespectPrivacy() = runBlocking {
        val labels = mapOf("a" to ChannelLabel("TV", 12), "b" to ChannelLabel("tv", 3))
        val index = ChannelSearch(listOf(IptvCountryGroup("US", listOf(IptvChannel("a","A","a","US")))))
            .extend(listOf(IptvCountryGroup("UK", listOf(IptvChannel("b","B","b","UK")))))
        assertEquals(listOf("b","a"), index.find("group:TV", emptySet(), emptySet(), labels).map { it.streamUrl })
        assertEquals("a", index.find("#12", emptySet(), emptySet(), labels).single().streamUrl)
        assertTrue(index.find("#12", setOf("a"), emptySet(), labels).isEmpty())
    }
}
