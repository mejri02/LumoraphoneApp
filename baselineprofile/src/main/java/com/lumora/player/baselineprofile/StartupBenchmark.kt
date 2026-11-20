package com.lumora.player.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupWithoutCompilation() = benchmarkRule.measureRepeated(
        packageName = TARGET,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.None(),
        startupMode = StartupMode.COLD,
        iterations = 5,
        setupBlock = { pressHome() },
        measureBlock = { startActivityAndWait() }
    )

    @Test
    fun coldStartupWithBaselineProfile() = benchmarkRule.measureRepeated(
        packageName = TARGET,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 5,
        setupBlock = { pressHome() },
        measureBlock = { startActivityAndWait() }
    )

    @Test
    fun catalogNavigationAndScrollWithoutCompilation() = catalogJourney(CompilationMode.None())

    @Test
    fun catalogNavigationAndScrollWithBaselineProfile() = catalogJourney(CompilationMode.Partial())

    private fun catalogJourney(mode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = TARGET,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = mode,
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = { pressHome() },
            measureBlock = {
                startActivityAndWait()
                val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                // Navigate when the Catalog destination is exposed by the current UI state.
                // A missing saved IPTV source is intentionally not fabricated by a benchmark.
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
        )
    }

    private companion object {
        const val TARGET = "com.lumora.player"
    }
}
