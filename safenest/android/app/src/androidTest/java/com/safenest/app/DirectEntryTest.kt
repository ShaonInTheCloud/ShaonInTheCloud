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
        fun expectAcrossPage(screen: String, expected: Set<String>, forbidden: List<String>) {
            val missing = expected.toMutableSet()
            for (swipes in 0..8) {
                device.waitForIdle(1_000)
                assertTrue("SafeNest must stay foreground while checking $screen",
                    device.currentPackageName == app)
                forbidden.forEach { label ->
                    assertFalse("Unexpected Direct control in $screen: $label",
                        device.hasObject(By.pkg(app).textContains(label)))
                }
                missing.removeAll { label -> device.hasObject(By.pkg(app).text(label)) }
                if (missing.isEmpty()) return
                if (swipes == 8) break

                // Compose can omit scroll semantics at the end of a LazyColumn or on a short page.
                // Inspect what's already visible first; only use a bounded content swipe if needed.
                val area = device.findObject(By.pkg(app).scrollable(true))?.visibleBounds
                val x = area?.centerX() ?: device.displayWidth / 2
                val top = area?.top ?: device.displayHeight / 5
                val bottom = area?.bottom ?: device.displayHeight * 4 / 5
                val height = bottom - top
                device.swipe(x, top + height * 3 / 4, x, top + height / 4, 55)
            }
            error("Missing Direct controls in $screen: ${missing.joinToString()}")
        }
        device.executeShellCommand("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/.MainActivity")
        assertTrue(device.wait(Until.hasObject(By.pkg(app).text("Website filter is off")), 30_000))
        find("Verify access").click()
        find("Your trial or subscription")
        // The Text child can be reported enabled even when its Compose Button is not.
        // Exercise the real control with empty fields instead of asserting on the label.
        find("Verify access").click()
        find("Your trial or subscription")
        val unavailable = "New trials and purchases aren’t offered in this build. You can verify access you already have."
        expectAcrossPage("account", setOf(unavailable, "Delete my SafeNest account"),
            listOf("Three-day trial", "Start three-day trial", "Subscribe with Google Play"))
        device.pressBack()
        find("Website filter is off")
        val settings = device.wait(Until.findObject(By.pkg(app).desc("Settings")), 8_000)
            ?: error("Missing Settings entry")
        settings.click()
        find("Settings & privacy.")
        val edition = "Bangladesh edition starts in Bangla with local support. Global edition starts in English. This build does not offer in-app purchases."
        expectAcrossPage("ordinary Settings", setOf("Android VPN settings ↗", edition, "Private by design"), listOf(
            "Prices are set by Google Play", "Strong lock (managed phone)", "Review managed controls",
            "Review managed status", "Enroll a test device"
        ))
        // On failure, leave the foreground screen available to the CI evidence collector.
        device.pressHome()
    }
}
