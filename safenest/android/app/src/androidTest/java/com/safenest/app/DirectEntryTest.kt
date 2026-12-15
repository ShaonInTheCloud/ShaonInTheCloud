package com.safenest.app

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The CI runner swaps in a clean Direct Debug APK before running this Lab harness. */
class DirectEntryTest {
    @Test fun directSignedOutAccessAndUnmanagedSettingsAreHonest() {
        val app = "com.safenest.app"
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val installed = device.executeShellCommand("pm path $app")
        assertTrue("Direct Debug must be preinstalled", installed.startsWith("package:"))
        fun find(text: String) = device.wait(Until.findObject(By.pkg(app).text(text)), 8_000)
            ?: error("Missing Direct control: $text")
        fun expectAcrossPage(end: String, forbidden: List<String>) {
            val area = device.wait(Until.findObject(By.pkg(app).scrollable(true)), 8_000)
                ?: error("Direct screen is not scrollable")
            val bounds = area.visibleBounds
            fun checkVisible() {
                forbidden.forEach { label ->
                    assertFalse("Unexpected Direct control: $label", device.hasObject(By.pkg(app).textContains(label)))
                }
            }
            repeat(8) {
                device.waitForIdle(1_000)
                checkVisible()
                if (device.hasObject(By.pkg(app).text(end))) return
                device.swipe(bounds.centerX(), bounds.top + bounds.height() * 3 / 4,
                    bounds.centerX(), bounds.top + bounds.height() / 4, 22)
            }
            checkVisible()
            find(end)
        }
        device.executeShellCommand("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/.MainActivity")
        try {
            assertTrue(device.wait(Until.hasObject(By.pkg(app).text("Website filter is off")), 30_000))
            find("Verify access").click()
            find("Your trial or subscription")
            // The Text child can be reported enabled even when its Compose Button is not.
            // Exercise the real control with empty fields instead of asserting on the label.
            find("Verify access").click()
            find("Your trial or subscription")
            val unavailable = "New trials and purchases aren’t offered in this build. You can verify access you already have."
            expectAcrossPage(unavailable, listOf("Three-day trial", "Start three-day trial", "Subscribe with Google Play"))
            expectAcrossPage("Delete my SafeNest account", listOf("Start three-day trial", "Subscribe with Google Play"))
            device.pressBack()
            find("Website filter is off")
            val settings = device.wait(Until.findObject(By.pkg(app).desc("Settings")), 8_000)
                ?: error("Missing Settings entry")
            settings.click()
            find("Settings & privacy.")
            find("Android VPN settings ↗")
            val edition = "Bangladesh edition starts in Bangla with local support. Global edition starts in English. This build does not offer in-app purchases."
            expectAcrossPage(edition, listOf("Prices are set by Google Play"))
            expectAcrossPage("Private by design", listOf(
                "Strong lock (managed phone)", "Review managed controls", "Review managed status", "Enroll a test device"
            ))
        } finally {
            device.pressHome()
        }
    }
}
