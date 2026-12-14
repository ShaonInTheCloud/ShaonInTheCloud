package com.safenest.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared plum surfaces and brand accents. */
internal object Neon {
    val Night = Color(0xFF0E0110)
    val Plum = Color(0xFF1C0418)
    val Raised = Color(0xFF2A0824)
    val Glass = Color(0xFF1C0418)
    val Pink = Color(0xFFFF1F8F)
    val PinkSoft = Color(0xFFFF5CAE)
    val Orange = Color(0xFFFF7A00)
    val Magenta = Color(0xFFFF2EE6)
    val Mint = Color(0xFF5CF2B2)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFFC9A7BF)
    val Edge = Color(0xFF3A0E33)
}

/** Revolut-style type: Inter for text, Inter Tight for bold headings. Bangla falls back to the system Bangla font. */
internal val NeonFont = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_tight_bold, FontWeight.Bold),
    Font(R.font.inter_tight_extrabold, FontWeight.ExtraBold),
)
internal val NeonTypography: Typography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = NeonFont), displayMedium = t.displayMedium.copy(fontFamily = NeonFont),
        displaySmall = t.displaySmall.copy(fontFamily = NeonFont), headlineLarge = t.headlineLarge.copy(fontFamily = NeonFont),
        headlineMedium = t.headlineMedium.copy(fontFamily = NeonFont), headlineSmall = t.headlineSmall.copy(fontFamily = NeonFont),
        titleLarge = t.titleLarge.copy(fontFamily = NeonFont), titleMedium = t.titleMedium.copy(fontFamily = NeonFont),
        titleSmall = t.titleSmall.copy(fontFamily = NeonFont), bodyLarge = t.bodyLarge.copy(fontFamily = NeonFont),
        bodyMedium = t.bodyMedium.copy(fontFamily = NeonFont), bodySmall = t.bodySmall.copy(fontFamily = NeonFont),
        labelLarge = t.labelLarge.copy(fontFamily = NeonFont), labelMedium = t.labelMedium.copy(fontFamily = NeonFont),
        labelSmall = t.labelSmall.copy(fontFamily = NeonFont),
    )
}

/** The title always describes the current service state. Only the decorative tint animates.
 * Compose observes Android's animator duration scale; the app preference can also remove motion.
 */
@Composable
internal fun ProtectionPanel(
    language: String, active: Boolean, verified: Boolean, dnsState: String, lockdown: Boolean,
    guided: Boolean, motion: Boolean, onSetup: () -> Unit, onDetails: () -> Unit,
    onVpnSettings: () -> Unit, onTestInternet: () -> Unit
) {
    val t = { en: String, bn: String -> if (language == "bn") bn else en }
    val step = GuidedProtectionState.resolve(active, verified, dnsState, lockdown)
    val caption = when {
        LocalTestSession.enabled -> t("Local test", "ফোনে পরীক্ষা")
        step == GuidedProtectionState.VERIFY -> t("Step 1 of 2 · Your plan", "ধাপ ১/২ · আপনার প্ল্যান")
        step == GuidedProtectionState.SETUP -> t("Step 2 of 2 · Android VPN", "ধাপ ২/২ · Android VPN")
        else -> t("Website filtering", "ওয়েবসাইট ফিল্টার")
    }
    val (title, detail) = when (step) {
        GuidedProtectionState.VERIFY -> t("Website filter is off", "ওয়েবসাইট ফিল্টার বন্ধ") to
            t("Sign in to verify your plan. Then review the VPN permission for website filtering.",
                "প্ল্যান যাচাই করতে সাইন ইন করুন। তারপর ওয়েবসাইট ফিল্টারের জন্য VPN অনুমতির বিস্তারিত দেখুন।")
        GuidedProtectionState.SETUP -> if (LocalTestSession.enabled)
            t("Website filter is off", "ওয়েবসাইট ফিল্টার বন্ধ") to
                t("Review the test permissions before starting.", "পরীক্ষা শুরুর আগে অনুমতিগুলো দেখে নিন।")
            else t("Set up website filtering", "ওয়েবসাইট ফিল্টার সেটআপ করুন") to
                t("The filter is off. Review how it works, then approve the VPN request if Android asks. App Guard is optional.",
                    "ফিল্টার বন্ধ আছে। কীভাবে কাজ করে দেখে নিন। তারপর Android চাইলে VPN অনুমতি দিন। অ্যাপ গার্ড ঐচ্ছিক।")
        GuidedProtectionState.WAITING -> t("Waiting for a DNS lookup", "DNS অনুরোধের অপেক্ষায়") to
            t("The filter has started. Open a website to check your connection. The VPN icon alone doesn’t confirm blocking.",
                "ফিল্টার চালু হয়েছে। সংযোগ পরীক্ষা করতে একটি ওয়েবসাইট খুলুন। শুধু VPN আইকন দেখে ব্লক হয়েছে কি না বোঝা যায় না।")
        GuidedProtectionState.ATTENTION -> t("Check your connection", "সংযোগ পরীক্ষা করুন") to
            t("A DNS lookup failed. Check your internet connection and try browsing again.",
                "একটি DNS অনুরোধ ব্যর্থ হয়েছে। ইন্টারনেট সংযোগ দেখে আবার ব্রাউজ করুন।")
        GuidedProtectionState.LOCKDOWN -> t("Check Android VPN settings", "Android VPN সেটিংস দেখুন") to
            t("This DNS filter doesn’t support “Block connections without VPN”. That setting can interrupt browsing.",
                "এই DNS ফিল্টার “Block connections without VPN” সমর্থন করে না। এটি চালু থাকলে ব্রাউজিংয়ে সমস্যা হতে পারে।")
        GuidedProtectionState.RUNNING -> t("Website filter running", "ওয়েবসাইট ফিল্টার চলছে") to
            t("A DNS lookup succeeded. This doesn’t confirm that every browser or app is filtered.",
                "একটি DNS অনুরোধ সফল হয়েছে। সব ব্রাউজার বা অ্যাপ ফিল্টার হচ্ছে, তা এতে নিশ্চিত হয় না।")
    }
    val action = when {
        active && !guided -> t("View filter status", "ফিল্টারের অবস্থা দেখুন") to onDetails
        step == GuidedProtectionState.VERIFY -> t("Verify access", "অ্যাক্সেস যাচাই করুন") to onSetup
        step == GuidedProtectionState.SETUP -> t("Review setup", "সেটআপ দেখে নিন") to onSetup
        step == GuidedProtectionState.LOCKDOWN -> t("Open Android VPN settings", "Android VPN সেটিংস খুলুন") to onVpnSettings
        step == GuidedProtectionState.WAITING || step == GuidedProtectionState.ATTENTION ->
            t("Test with example.com", "example.com খুলে পরীক্ষা করুন") to onTestInternet
        else -> null
    }
    val (symbol, tint) = when (step) {
        GuidedProtectionState.VERIFY -> Icons.Rounded.Person to Neon.PinkSoft
        GuidedProtectionState.SETUP -> Icons.Rounded.Shield to Neon.PinkSoft
        GuidedProtectionState.WAITING -> Icons.Rounded.Schedule to Color(0xFFA9CDFF)
        GuidedProtectionState.ATTENTION, GuidedProtectionState.LOCKDOWN ->
            Icons.Rounded.Warning to Color(0xFFFFC078)
        GuidedProtectionState.RUNNING -> Icons.Rounded.CheckCircle to Neon.Mint
    }
    val glint by animateColorAsState(
        targetValue = tint, animationSpec = if (motion) tween(300) else snap(), label = "Status highlight"
    )
    val card = RoundedCornerShape(28.dp)
    val wash = Brush.linearGradient(listOf(
        Color(0xFF451432), Neon.Raised, Color(0xFF1F091F)
    ))
    val edge = Brush.verticalGradient(listOf(Color(0x55FFD0E4), Color(0x14FFD0E4)))
    Column(
        Modifier.fillMaxWidth().clip(card).background(wash).border(1.dp, edge, card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .92f), glint, glint.copy(alpha = .74f))))
                    .border(1.dp, Color.White.copy(alpha = .42f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(symbol, contentDescription = null, tint = Neon.Plum, modifier = Modifier.size(26.dp))
            }
            Text(caption, color = Color(0xFFFFD1E6), fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
        }
        Text(title, color = Neon.Text, fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        Text(detail, color = Color(0xFFF0D7E8), fontSize = 15.sp, lineHeight = 23.sp)
        if (action != null) {
            Button(
                onClick = action.second, shape = RoundedCornerShape(17.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF92C9), contentColor = Neon.Night)
            ) {
                Text(action.first, textAlign = TextAlign.Center, fontSize = 16.sp, lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold)
            }
        }
    }
}
