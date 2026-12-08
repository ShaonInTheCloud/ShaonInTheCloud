package com.safenest.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * "Share to SafeNest" from Facebook, Messenger, Telegram, YouTube or a browser: the user shares a gambling
 * ad or post, SafeNest keeps the link it contains and sends it to the review queue. The daily hunter opens
 * the link on the server, follows its redirects to the betting site, and adds that site for every user.
 * Sharing a link is the user's own choice, so it is sent even when automatic sharing is off.
 */
class ReportLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = if (intent?.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty() else ""
        val link = firstLink(text)
        val bangla = Region.current(this) == Region.BANGLADESH
        if (link == null) {
            Toast.makeText(this, if (bangla) "এতে কোনো লিংক পাওয়া যায়নি।" else "No link found in what you shared.", Toast.LENGTH_LONG).show()
        } else {
            LearnedDirectory.queueReport(this, "link", link, null, 0.0, 0, false)
            Thread { runCatching { LiveDetector.uploadReports(applicationContext) } }.start()
            Toast.makeText(this, if (bangla) "ধন্যবাদ। SafeNest লিংকটি যাচাই করে বেটিং সাইট হলে সবার জন্য ব্লক করবে।"
                else "Thanks. SafeNest will check this link and block the betting site for everyone if it is one.", Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        private val url = Regex("""https?://[^\s<>"']{3,500}""", RegexOption.IGNORE_CASE)
        fun firstLink(text: String): String? = url.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')?.takeIf { it.length <= 512 }
    }
}
