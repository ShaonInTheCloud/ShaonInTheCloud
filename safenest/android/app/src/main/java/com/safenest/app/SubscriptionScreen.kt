package com.safenest.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

@Composable
fun SubscriptionScreen(language: String, onVerified: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val t = { en: String, bn: String -> if (language == "bn") bn else en }
    var email by remember { mutableStateOf("") }; var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var message by remember { mutableStateOf("") }
    var messageAt by remember { mutableStateOf("verify") }; var running by remember { mutableStateOf("") }
    // One readable sentence per failure, shown next to the button that was pressed.
    fun explain(error: Exception, fallbackEn: String, fallbackBn: String): String = when ((error as? AccessException)?.reason) {
        AccessErrors.WRONG_PASSWORD -> t("Email or password is incorrect. Check both and try again.", "ইমেইল বা পাসওয়ার্ড ভুল। দুটোই দেখে আবার চেষ্টা করুন।")
        AccessErrors.EMAIL_NOT_CONFIRMED -> t("Confirm your email first: open the link SafeNest emailed you, then try again.", "আগে ইমেইল নিশ্চিত করুন: SafeNest-এর পাঠানো লিংক খুলে আবার চেষ্টা করুন।")
        AccessErrors.TOO_MANY -> t("Too many attempts. Wait a minute, then try again.", "অনেকবার চেষ্টা হয়েছে। এক মিনিট অপেক্ষা করে আবার চেষ্টা করুন।")
        AccessErrors.OFFLINE -> t("No connection to SafeNest. Check the internet and try again.", "SafeNest-এ সংযোগ নেই। ইন্টারনেট দেখে আবার চেষ্টা করুন।")
        AccessErrors.SERVER -> t("SafeNest's server is unavailable right now. Try again shortly.", "SafeNest সার্ভার এখন পাওয়া যাচ্ছে না। একটু পরে চেষ্টা করুন।")
        AccessErrors.NO_ACTIVE_ACCESS -> t("This account has no active trial or subscription. Protection hasn’t started.", "এই অ্যাকাউন্টে সক্রিয় ট্রায়াল বা সাবস্ক্রিপশন নেই। সুরক্ষা চালু হয়নি।")
        AccessErrors.TRIAL_UNAVAILABLE -> t("A new trial can’t be started right now. If you already have access, select Verify access.", "এখন নতুন ট্রায়াল শুরু করা যাচ্ছে না। আগে থেকেই অ্যাক্সেস থাকলে মেয়াদ যাচাই করুন।")
        AccessErrors.INVALID_PLAN -> t("Choose a plan, then try again.", "একটি প্ল্যান বেছে আবার চেষ্টা করুন।")
        AccessErrors.SIGN_IN_FAILED -> t("Sign-in failed. Check your email and password, and that your email is confirmed.", "লগইন হয়নি। ইমেইল, পাসওয়ার্ড ও ইমেইল নিশ্চিত হয়েছে কিনা দেখুন।")
        else -> error.message?.takeIf { it.isNotBlank() } ?: t(fallbackEn, fallbackBn)
    }
    @Composable fun MessageHere(place: String) {
        if (message.isNotBlank() && messageAt == place) Text(message, color = MaterialTheme.colorScheme.error)
    }
    var trialPlan by remember { mutableStateOf("monthly") }
    var trialConsent by remember { mutableStateOf(false) }
    val committed = ProtectionCommitment.isActive(context)
    Text(t("Your trial or subscription", "আপনার ট্রায়াল বা সাবস্ক্রিপশন"), style = MaterialTheme.typography.headlineSmall)
    if (committed) {
        Text(t("Protection is committed until ", "সুরক্ষা সক্রিয় থাকবে ") + Instant.ofEpochMilli(ProtectionCommitment.endsAt(context)).toString())
        Text(t("There is no in-app pause or stop during this period. Protection ends automatically at expiry. App blocking depends on your phone and enabled Accessibility permission.",
            "এই মেয়াদে অ্যাপে বিরতি বা বন্ধের বোতাম নেই। মেয়াদ শেষে সুরক্ষা স্বয়ংক্রিয়ভাবে শেষ হবে। অ্যাপ ব্লকিং আপনার ফোন এবং Accessibility অনুমতি চালু আছে কি না, তার ওপর নির্ভর করে।"))
    } else {
        Text(t("Sign in with your confirmed SafeNest account to verify a trial or subscription. Protection needs an active server-verified period. No password or session token is saved on this device.",
            "নিশ্চিত SafeNest অ্যাকাউন্টে লগইন করে ট্রায়াল বা সাবস্ক্রিপশন যাচাই করুন। সুরক্ষার জন্য সার্ভারে যাচাইকৃত সক্রিয় মেয়াদ দরকার। পাসওয়ার্ড বা সেশন টোকেন ফোনে সংরক্ষিত হয় না।"))
    }
    if (committed) Text(t("For technical support, you can check the server status of this period. Checking does not pause protection. Only a period ended or revoked by the server is released.",
        "প্রযুক্তিগত সহায়তার জন্য এই মেয়াদের সার্ভার অবস্থা যাচাই করতে পারেন। যাচাই করলে সুরক্ষা বন্ধ হয় না। সার্ভারে মেয়াদ শেষ বা অনুমতি প্রত্যাহার হলেই সুরক্ষা শেষ হয়।"))
    OutlinedTextField(email, { email = it.trim(); message = "" }, label = { Text(t("Account email", "অ্যাকাউন্টের ইমেইল")) }, singleLine = true, enabled = !busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(password, { password = it; message = "" }, label = { Text(t("Password", "পাসওয়ার্ড")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth())
    Button(enabled = !busy && email.isNotBlank() && password.isNotEmpty(), onClick = {
        busy = true; message = ""; messageAt = "verify"; running = "verify"
        scope.launch {
            try {
                if (committed) {
                    val id = checkNotNull(ProtectionCommitment.entitlementId(context))
                    val result = withContext(Dispatchers.IO) { SubscriptionClient.checkAccess(email, password, id) }
                    val released = withContext(Dispatchers.IO) { ProtectionCommitment.reconcile(context, result) }
                    message = if (released) t("The server ended this period. Protection has been released.", "সার্ভারে এই মেয়াদ শেষ হয়েছে। সুরক্ষা শেষ করা হয়েছে।")
                        else t("This paid period remains active. Protection continues.", "এই পেইড মেয়াদ এখনও সক্রিয়। সুরক্ষা চলবে।")
                } else {
                    val window = withContext(Dispatchers.IO) { SubscriptionClient.verify(email, password) }
                    withContext(Dispatchers.IO) { ProtectionCommitment.cacheVerified(context, window) }
                    onVerified()
                }
                password = ""
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { message = explain(error, "Verification failed.", "যাচাই হয়নি।") }
            finally { busy = false; running = "" }
        }
    }) { Text(if (running == "verify") t("Verifying…", "যাচাই হচ্ছে…") else if (committed) t("Check account status", "অ্যাকাউন্টের অবস্থা যাচাই করুন") else t("Verify access", "মেয়াদ যাচাই করুন")) }
    MessageHere("verify")
    if (!committed && BuildConfig.PUBLIC_TRIAL_OFFERED && !BuildConfig.LOCAL_TEST_BUILD) {
        Text(t("Three-day trial · one per confirmed account. Choose your intended plan. No charge or payment authorization is created by starting a trial.",
            "তিন দিনের ট্রায়াল · নিশ্চিত অ্যাকাউন্টে একবার। পরিকল্পিত প্ল্যান বেছে নিন। ট্রায়াল শুরু করলে চার্জ বা পেমেন্টের অনুমতি তৈরি হয় না।"))
        listOf(Triple("monthly", "Monthly · ৳379 / 30 days", "মাসিক · ৳৩৭৯ / ৩০ দিন"),
            Triple("quarterly", "Three months · ৳999 / 90 days", "তিন মাস · ৳৯৯৯ / ৯০ দিন"),
            Triple("annual", "Yearly · ৳3,799 / 365 days", "বার্ষিক · ৳৩,৭৯৯ / ৩৬৫ দিন")).forEach { (code, en, bn) ->
            Row { RadioButton(selected = trialPlan == code, enabled = !busy, onClick = { trialPlan = code }); Text(t(en, bn)) }
        }
        Row { Checkbox(checked = trialConsent, enabled = !busy, onCheckedChange = { trialConsent = it });
            Text(t("Start my 72-hour trial now. It ends automatically; payment setup and automatic charging are not yet available.",
                "এখন আমার ৭২ ঘণ্টার ট্রায়াল শুরু করুন। মেয়াদ শেষে স্বয়ংক্রিয়ভাবে বন্ধ হবে; পেমেন্ট সেটআপ ও স্বয়ংক্রিয় চার্জ এখনো চালু নয়।")) }
        if (!busy && (email.isBlank() || password.isEmpty() || !trialConsent)) Text(
            if (email.isBlank() || password.isEmpty()) t("Enter your account email and password above to start the trial.", "ট্রায়াল শুরু করতে ওপরে ইমেইল ও পাসওয়ার্ড দিন।")
            else t("Tick the box above to start the trial.", "ট্রায়াল শুরু করতে ওপরের বক্সে টিক দিন।"),
            style = MaterialTheme.typography.bodySmall)
        Button(enabled = !busy && trialConsent && email.isNotBlank() && password.isNotEmpty(), onClick = {
            busy = true; message = ""; messageAt = "trial"; running = "trial"
            scope.launch {
                try {
                    val window = withContext(Dispatchers.IO) { SubscriptionClient.startTrial(email, password, trialPlan) }
                    withContext(Dispatchers.IO) { ProtectionCommitment.cacheVerified(context, window) }
                    password = ""
                    onVerified()
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { message = explain(error, "Trial unavailable.", "ট্রায়াল পাওয়া যাচ্ছে না।") }
                finally { busy = false; running = "" }
            }
        }) { Text(if (running == "trial") t("Starting trial…", "ট্রায়াল শুরু হচ্ছে…") else t("Start three-day trial", "তিন দিনের ট্রায়াল শুরু করুন")) }
        MessageHere("trial")
    }
    val store = InAppPurchases.provider
    if (!committed && store.available && !BuildConfig.LOCAL_TEST_BUILD) {
        StorePurchaseSection(language, email, password, busy, onBusy = { busy = it },
            onMessage = { message = it; messageAt = "store" }, onVerified = { password = ""; onVerified() })
        MessageHere("store")
    }
    if (!committed && BuildConfig.FLAVOR == "direct") Text(t("New trials and purchases aren’t offered in this build. You can verify access you already have.",
        "এই সংস্করণে নতুন ট্রায়াল বা সাবস্ক্রিপশন কেনার ব্যবস্থা নেই। আগে থেকেই অ্যাক্সেস থাকলে তা যাচাই করতে পারেন।"))
    if (!store.available) TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mysafenestbd.com"))) } }) {
        Text(t("Open SafeNest website", "SafeNest ওয়েবসাইট খুলুন"))
    }
    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mysafenestbd.com/privacy.html"))) } }) {
        Text(t("Privacy information", "গোপনীয়তার তথ্য"))
    }
    TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mysafenestbd.com/delete-account.html"))) } }) {
        Text(t("Delete my SafeNest account", "আমার SafeNest অ্যাকাউন্ট মুছুন"))
    }
}
