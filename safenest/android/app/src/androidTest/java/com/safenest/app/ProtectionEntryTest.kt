package com.safenest.app

import android.app.UiAutomation
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The disposable CI emulator preinstalls Play Debug alongside the Lab instrumentation target.
 * Exercise the real launcher without a test account, payment, VPN, or Accessibility grant.
 */
class ProtectionEntryTest {
    @Test fun signedOutHomeOpensVerificationAndReturnsInBothLanguages() {
        assumeTrue(BuildConfig.FLAVOR == "lab" && Build.HARDWARE == "ranchu")
        val app = "com.safenest.app"
        Configurator.getInstance().setUiAutomationFlags(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        assumeTrue(device.executeShellCommand("pm path $app").startsWith("package:"))
        fun find(text: String) = device.wait(Until.findObject(By.pkg(app).text(text)), 8_000)
            ?: error("Missing SafeNest entry control: $text")

        device.executeShellCommand("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/.MainActivity")
        try {
            // The CI emulator is English. No Lab-banner shortcut should be necessary.
            assertTrue(device.wait(Until.hasObject(By.pkg(app).text("Website filter is off")), 30_000))
            find("Verify access").click()
            find("Your trial or subscription")
            device.pressBack()
            find("Website filter is off")
            find("বাংলা").click()
            find("ওয়েবসাইট ফিল্টার বন্ধ")
            find("অ্যাক্সেস যাচাই করুন").click()
            find("আপনার ট্রায়াল বা সাবস্ক্রিপশন")
            device.pressBack()
            find("ওয়েবসাইট ফিল্টার বন্ধ")
            find("EN").click()
            find("Website filter is off")
        } finally {
            device.pressHome()
        }
    }
}
