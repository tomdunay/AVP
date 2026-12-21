package com.avp.tv

import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.data.prefs.PasswordHasher
import java.security.NoSuchAlgorithmException
import javax.crypto.SecretKeyFactory
import org.junit.Assert.*
import org.junit.Test

class PasswordHasherTest {
    private fun check(stored: String) {
        assertTrue(PasswordHasher.isHashed(stored))
        assertTrue(PasswordHasher.verify("p\u00e4ss$1", stored))
        assertFalse(PasswordHasher.verify("wrong", stored))
    }

    @Test fun hashesAndVerifies() {
        val stored = PasswordHasher.hash("p\u00e4ss$1")
        assertTrue(stored.startsWith("pbkdf2$"))
        check(stored)
    }

    @Test fun android7FallsBackToSha1() {
        val stored = PasswordHasher.hash("p\u00e4ss$1") { name ->
            if (name.endsWith("SHA256")) throw NoSuchAlgorithmException(name)
            SecretKeyFactory.getInstance(name)
        }
        assertTrue(stored.startsWith("pbkdf2-sha1$"))
        check(stored)
    }

    @Test fun acceptsOldPlainTextAndRejectsDamagedValues() {
        assertTrue(PasswordHasher.verify("1234", "1234"))
        assertFalse(PasswordHasher.isHashed("1234"))
        assertFalse(PasswordHasher.verify("", ""))
        assertFalse(PasswordHasher.verify("1234", "pbkdf2$120000$???$???"))
    }
}

class SavedPlaylistTest {
    private fun use(age: Long, force: Boolean = false, stale: Boolean = false) =
        IptvRepository.canUseSaved(age, 100, force, stale)

    @Test fun oldListIsUsedOnlyWhenTheCallerAcceptsIt() {
        assertTrue(use(50))
        assertFalse(use(150))
        assertTrue(use(150, stale = true))
        assertFalse(use(150, force = true, stale = true))
    }
}
