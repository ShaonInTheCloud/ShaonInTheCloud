package com.safenest.app

import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * SafeNest app palette, matched to mysafenestbd.com: warm paper background, raspberry ink for text,
 * hot pink for the one thing that matters most on a screen, butter for urgent help.
 */
internal object Brand {
    val Paper = Color(0xFFFFF7FB)   // page background
    val Card = Color(0xFFFFFFFF)    // cards and bars
    val Blush = Color(0xFFFFE3EF)   // quiet tinted cards
    val Line = Color(0xFFF6C9DD)    // borders and dividers
    val Pink = Color(0xFFFF2E8A)    // hero card, active states
    val Ink = Color(0xFF6E0A3C)     // all main text, primary buttons
    val Muted = Color(0xFF8E4A6B)   // secondary text (5.6:1 on Paper)
    val Accent = Color(0xFFB0105A)  // links and status values (6.4:1 on Paper)
    val Butter = Color(0xFFFFD24D)  // help-now card
    val Good = Color(0xFF0E7A4E)    // healthy status text
    val Bad = Color(0xFFB3261E)     // errors
    val Night = Color(0xFF2B0618)   // rare dark text on pink
}

/** Anek Bangla, the website's typeface: one family covers Bangla and Latin. ExtraBold is the condensed display cut. */
internal val BrandFont = FontFamily(
    Font(R.font.anek_regular, FontWeight.Normal),
    Font(R.font.anek_semibold, FontWeight.SemiBold),
    Font(R.font.anek_bold, FontWeight.Bold),
    Font(R.font.anek_display, FontWeight.ExtraBold),
)
internal val BrandTypography: Typography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = BrandFont), displayMedium = t.displayMedium.copy(fontFamily = BrandFont),
        displaySmall = t.displaySmall.copy(fontFamily = BrandFont), headlineLarge = t.headlineLarge.copy(fontFamily = BrandFont),
        headlineMedium = t.headlineMedium.copy(fontFamily = BrandFont), headlineSmall = t.headlineSmall.copy(fontFamily = BrandFont),
        titleLarge = t.titleLarge.copy(fontFamily = BrandFont), titleMedium = t.titleMedium.copy(fontFamily = BrandFont),
        titleSmall = t.titleSmall.copy(fontFamily = BrandFont), bodyLarge = t.bodyLarge.copy(fontFamily = BrandFont),
        bodyMedium = t.bodyMedium.copy(fontFamily = BrandFont, fontSize = 16.sp, lineHeight = 23.sp), bodySmall = t.bodySmall.copy(fontFamily = BrandFont, fontSize = 14.sp),
        labelLarge = t.labelLarge.copy(fontFamily = BrandFont, fontSize = 16.sp, fontWeight = FontWeight.Bold), labelMedium = t.labelMedium.copy(fontFamily = BrandFont),
        labelSmall = t.labelSmall.copy(fontFamily = BrandFont),
    )
}

/** True when Android's "Remove animations" accessibility setting is on. */
@Composable
internal fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        try { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f } catch (_: Exception) { false }
    }
}

/** Background: one flat solid colour (kept as a function so callers stay unchanged). */
@Composable
internal fun NeonAurora(@Suppress("UNUSED_PARAMETER") animate: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(Brand.Paper))
}

/**
 * The Nest Orb, flat: pink core with one gloss highlight, a segmented pink ring and a raspberry ring
 * turning in opposite directions. The core pulses while protection is on; everything fades to blush when off.
 */
@Composable
internal fun NestOrb(active: Boolean, size: Dp = 210.dp, modifier: Modifier = Modifier) {
    val still = reducedMotion()
    val transition = rememberInfiniteTransition(label = "orb")
    val spin = if (still) 0f else transition.animateFloat(0f, 360f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "spin").value
    val pulse = if (still || !active) 0f else transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse").value
    val neon = if (active) Brand.Ink else Brand.Line
    val orange = if (active) Brand.Pink else Brand.Blush
    val core = if (active) Brand.Pink else Brand.Line
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().rotate(spin)) {
            val r = this.size.minDimension / 2 * 0.92f
            drawCircle(neon, r, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 2.2f, r * 0.7f))))
        }
        Canvas(Modifier.fillMaxSize().rotate(-spin)) {
            val r = this.size.minDimension / 2 * 0.78f
            drawCircle(orange, r, style = Stroke(8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.34f, r * 0.16f))))
        }
        Canvas(Modifier.fillMaxSize(0.56f).scale(1f + 0.06f * pulse)) {
            val r = this.size.minDimension / 2
            drawCircle(core, r)
            drawOval(Color.White.copy(alpha = if (active) 0.9f else 0.25f), Offset(r * 0.5f, r * 0.34f), Size(r * 0.56f, r * 0.32f))
        }
    }
}

/** Solid hot-pink block for the one thing that matters most on a screen. */
@Composable
internal fun GlossCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(Brand.Pink).padding(22.dp), content = content)
}

/** Status chip under the orb. */
@Composable
internal fun OrbStatus(text: String, good: Boolean) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(Brand.Blush).padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text(text, color = if (good) Brand.Good else Brand.Muted)
    }
}
