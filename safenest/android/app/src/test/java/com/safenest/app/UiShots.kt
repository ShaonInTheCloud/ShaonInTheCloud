package com.safenest.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class UiShots {
    @get:Rule val rule = createComposeRule()
    private val out = System.getProperty("shots.dir") ?: "build/ui-shots"

    private fun shot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent { SafeNestTheme { Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).background(Brand.Paper).padding(horizontal = 18.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() } } }
        rule.mainClock.advanceTimeBy(1500)
        rule.onRoot().captureRoboImage("$out/$name.png")
    }

    @Test fun home() = shot("1-home") { HomeScreen("en", true, true, "ok", false, 3, {}, {}, {}, {}, {}) }
    @Test fun homeBangla() = shot("2-home-bangla") { HomeScreen("bn", true, true, "ok", false, 3, {}, {}, {}, {}, {}) }
    @Test fun homeOff() = shot("3-home-off") { HomeScreen("en", false, true, "waiting", false, 0, {}, {}, {}, {}, {}) }
    @Test fun protection() = shot("4-protection") { ProtectionScreen("en", true, true, RuleCategory.GAMBLING, {}, {}, {}, {}, {}, {}) }
    @Test fun setup() = shot("5-setup") { ProtectionSetupScreen("en", false, false, false, {}, {}, {}, {}, {}) }
    @Test fun subscription() = shot("6-subscription") { SubscriptionScreen("en") {} }
    @Test fun settings() = shot("7-settings") { SettingsScreen("en", true, false, false, {}, {}, {}, {}) }
    @Test fun recovery() = shot("8-recovery") { RecoveryScreen("en", {}, {}, 3, {}) }
    @Test fun help() = shot("9-help") { HelpScreen("en") {} }
    @Test fun settingsBangla() = shot("10-settings-bangla") { SettingsScreen("bn", true, false, false, {}, {}, {}, {}) }
}
