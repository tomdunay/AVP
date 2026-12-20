package com.avp.tv

import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.PortableSettings
import com.avp.tv.player.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class IntroMatchTest {
    @Test fun onlySkipANamedChapterWithAKnownEnd() {
        val chapters = listOf(0L to "Cold open", 23500L to "Opening Credits", 87400L to "Part 1")
        val intro = chapterIntro(chapters)!!
        assertEquals(Intro(23500, 87400), intro)
        assertFalse(intro.available(22000, 1200000))
        assertTrue(intro.available(24000, 1200000))
        assertFalse(intro.available(87000, 1200000))
        assertFalse(intro.available(26000, 80000))
        assertNull(chapterIntro(listOf(0L to "Chapter 1", 60000L to "Chapter 2")))
        assertNull(chapterIntro(listOf(0L to "Intro")))
        assertNull(chapterIntro(listOf(0L to "Intro", 600000L to "Credits")))
    }

    @Test fun seasonIdentityIgnoresEpisodeAndLoginButSeparatesShows() {
        fun id(name: String, user: String = "one") =
            seasonKey("smb://$user@nas/TV/$name", name, "TV")
        assertNotNull(id("Show.S01E01.mkv"))
        assertEquals(id("Show.S01E01.mkv"), id("Show.S01E02.mp4", "two"))
        assertNotEquals(id("Show.S01E01.mkv"), id("Show.S02E01.mkv"))
        assertNotEquals(id("Show.S01E01.mkv"), id("Other.S01E01.mkv"))
        assertNull(id("Unrelated movie.mp4"))
    }

    @Test fun themeAfterDifferentColdOpensIsRecognizedWithNoise() {
        val rng = Random(42)
        fun episode() = IntArray(IntroMatch.FRAMES) { rng.nextInt() }
        val a = episode()
        val b = episode()
        val c = episode()
        for (i in 0 until 110) {
            b[97+i] = a[25+i] xor rng.nextInt(256)
            c[180+i] = a[25+i] xor rng.nextInt(256)
        }
        val song = IntroMatch.learn(a,b)!!
        val found = (24..c.size).firstNotNullOfOrNull { IntroMatch.recognize(song, c, it) }!!
        assertTrue(found.start in 87000..94000)
        assertTrue(found.end in 139000..146000)
        assertNull(IntroMatch.learn(a, episode()))
        assertNull(IntroMatch.recognize(song, c, 12))
    }

    @Test fun silenceConstantTonesAndBriefMatchesAreRejected() {
        val silent = IntArray(480)
        val constant = IntArray(480) { 0x11111111 }
        assertNull(IntroMatch.learn(silent, silent))
        assertNull(IntroMatch.learn(constant, constant))
        val rng = Random(88)
        val a = IntArray(480) { rng.nextInt() }
        val b = IntArray(480) { rng.nextInt() }
        a.copyInto(b, 40, 0, 15)
        assertNull(IntroMatch.learn(a, b))
    }

    @Test fun fingerprintsFromSimilarSpectraSurviveSmallVariations() {
        fun frames(seed: Int): IntArray {
            val spectrum = IntroSpectrum()
            val track = Random(22)
            val noise = Random(seed)
            return IntArray(100) {
                val bins = IntArray(512) { track.nextInt(-80, 80) }
                repeat(5) { spectrum.add(ByteArray(512) { (bins[it] + noise.nextInt(-4,5)).toByte() }) }
                spectrum.finish()
            }
        }
        assertNotNull(IntroMatch.learn(frames(1), frames(2)))
    }

    @Test fun disablingSurvivesExportWithoutTransferringAudioConsent() {
        val restored = PortableSettings.decode(PortableSettings.encode(AppSettings(skipIntro = false, learnIntros = true)))
        assertFalse(restored.skipIntro)
        assertFalse(restored.learnIntros)
        assertFalse(AppSettings().learnIntros)
    }
}
