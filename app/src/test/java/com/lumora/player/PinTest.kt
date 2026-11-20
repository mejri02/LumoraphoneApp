package com.lumora.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinTest {
    @Test fun hashedPinVerifiesAndIsNotClearText() {
        val stored = Pin.hash("1234")
        assertTrue(Pin.isHashed(stored))
        assertFalse(stored.contains("1234"))
        assertTrue(Pin.verify("1234", stored))
        assertFalse(Pin.verify("1235", stored))
    }

    @Test fun sameStoredPinUsesDifferentSalts() {
        assertNotEquals(Pin.hash("1234"), Pin.hash("1234"))
    }

    @Test fun legacyClearTextPinStillWorks() {
        assertTrue(Pin.verify("4321", "4321"))
        assertFalse(Pin.verify("0000", "4321"))
    }

    @Test fun emptyStoredPinMeansNoPin() {
        assertEquals("", Pin.hash(""))
        assertTrue(Pin.verify("anything", ""))
    }

    @Test fun storedFormatValidation() {
        assertTrue(Pin.isValidStored(""))
        assertTrue(Pin.isValidStored("1234"))
        assertTrue(Pin.isValidStored(Pin.hash("9876")))
        assertFalse(Pin.isValidStored("12"))
        assertFalse(Pin.isValidStored("pin1:zz:zz"))
        assertFalse(Pin.isValidStored("pin1:abcd"))
        assertFalse(Pin.isValidStored("pin1:abcd:".padEnd(72, '0')))
        assertFalse(Pin.isValidStored("pin1:${"00".repeat(16)}:${"00".repeat(31)}"))
    }

    @Test fun lockoutGrowsAfterFiveFailures() {
        assertEquals(0L, Pin.lockSeconds(4))
        assertEquals(30L, Pin.lockSeconds(5))
        assertEquals(60L, Pin.lockSeconds(6))
        assertEquals(3600L, Pin.lockSeconds(50))
    }
}
