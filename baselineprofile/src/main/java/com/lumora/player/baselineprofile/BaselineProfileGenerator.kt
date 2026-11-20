package com.lumora.player.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startupAndCatalogNavigation() {
        baselineProfileRule.collect("com.lumora.player") {
            pressHome()
            startActivityAndWait()
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val catalogTab = device.wait(Until.findObject(By.text("Catalog")), 15_000)
                ?: throw AssertionError("Catalog tab did not become available after startup")
            catalogTab.click()
            device.waitForIdle()
            val width = device.displayWidth
            val height = device.displayHeight
            repeat(4) {
                device.swipe(width / 2, height * 3 / 4, width / 2, height / 3, 18)
                device.waitForIdle()
            }
        }
    }
}
