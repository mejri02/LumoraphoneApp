package com.lumora.player

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Brute-force-protected PIN policy. It owns only the policy and persistence boundary; the
 * ViewModel remains responsible for exposing Compose state and adult-category navigation state.
 */
@Singleton
class ParentalControl @Inject constructor(
    private val settings: SettingsRepository
) {
    fun loadPin(): String {
        val raw = settings.getString("pin")
        if (raw.isNotEmpty() && !Pin.isHashed(raw)) {
            val upgraded = if (raw.length == 4 && raw.all(Char::isDigit)) Pin.hash(raw) else ""
            settings.putString("pin", upgraded)
            return upgraded
        }
        return raw
    }

    fun pinLockLeft(nowMillis: Long = System.currentTimeMillis()): Long {
        val until = settings.getString("pinLockUntil", "0").toLongOrNull() ?: 0L
        return if (until <= nowMillis) 0L else (until - nowMillis + 999L) / 1000L
    }

    fun tryPin(entered: String, storedPin: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (storedPin.isEmpty()) return true
        if (pinLockLeft(nowMillis) > 0L) return false
        if (Pin.verify(entered, storedPin)) {
            settings.putString("pinFails", "0")
            return true
        }
        val fails = settings.getString("pinFails", "0").toIntOrNull()?.plus(1) ?: 1
        settings.putString("pinFails", fails.toString())
        val wait = Pin.lockSeconds(fails)
        if (wait > 0L) settings.putString("pinLockUntil", (nowMillis + wait * 1000L).toString())
        return false
    }

    fun changePin(value: String): String {
        val stored = if (value.isEmpty() || Pin.isHashed(value)) value else Pin.hash(value)
        settings.putString("pin", stored)
        settings.putString("pinFails", "0")
        return stored
    }
}
