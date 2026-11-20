package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class BackupCryptoTest {
    private val sample = "{\"app\":\"lumora\",\"sources\":[{\"pass\":\"secret ÄÖ\"}]}"

    @Test fun roundTrip() {
        val enc = BackupCrypto.encrypt(sample, "hunter2")
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(enc.contains("secret"))
        assertEquals(sample, BackupCrypto.decrypt(enc, "hunter2"))
    }

    @Test fun wrongPasswordIsRejected() {
        val enc = BackupCrypto.encrypt(sample, "right")
        try {
            BackupCrypto.decrypt(enc, "wrong")
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("Wrong password", e.message)
        }
    }

    @Test fun tamperedFileIsRejected() {
        val lines = BackupCrypto.encrypt(sample, "pw").lines().toMutableList()
        val ct = lines[4]
        lines[4] = (if (ct[0] == '0') "1" else "0") + ct.substring(1)
        try {
            BackupCrypto.decrypt(lines.joinToString("\n"), "pw")
            fail("expected IOException")
        } catch (_: IOException) {
        }
    }

    @Test fun plainJsonIsNotDetectedAsEncrypted() {
        assertFalse(BackupCrypto.isEncrypted(sample))
    }

    @Test fun garbageIsReportedAsDamaged() {
        try {
            BackupCrypto.decrypt("lumora-enc1\nx", "pw")
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("The backup file is damaged", e.message)
        }
    }
    @Test fun malformedSaltAndNonceLengthsAreRejected() {
        val lines = BackupCrypto.encrypt(sample, "pw").lines().toMutableList()
        lines[2] = "00"
        try {
            BackupCrypto.decrypt(lines.joinToString("\n"), "pw")
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("The backup file is damaged", e.message)
        }
    }

}
