package com.safenest.app

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.time.Instant

/** Exercises the actual Direct app's paid-state storage using offline, disposable fixtures. */
class DirectPaidLifecycleTest {
    @Test fun verificationConsentRenewalExpiryAndRevocationStaySeparate() {
        check(InstrumentationRegistry.getArguments().getString("disposablePaidFixture") == "true")
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "A disposable Android emulator is required" }
        check(BuildConfig.DEBUG && BuildConfig.FLAVOR == "direct" && !LocalTestSession.enabled)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val paid = ProtectionCommitment
        val epoch = 1_800_000_000_000L
        val cutoff = epoch + 86_400_000L
        val fixture = PaidWindow("fixture-period", "fixture-account", "monthly", epoch - 60_000L, cutoff, epoch)

        assertEquals("Fixture requires a fresh install", null, paid.entitlementId(app))
        assertFalse(paid.hasVerifiedAccess(app))
        assertFalse(paid.begin(app))
        assertThrows(IllegalArgumentException::class.java) {
            paid.cacheVerified(app, fixture.copy(starts = epoch + 1_000L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            paid.cacheVerified(app, fixture.copy(ends = epoch))
        }
        assertFalse(paid.hasVerifiedAccess(app))
        assertFalse(paid.isActive(app))

        // Use the same JSON fields produced by the read-only access endpoint, without a network or token.
        fun reply(window: PaidWindow?, at: Long, checked: String? = null, user: String = fixture.userId) =
            JSONObject().put("active", window != null).put("user_id", user)
                .put("server_now", Instant.ofEpochMilli(at).toString())
                .put("checked_entitlement_id", checked ?: JSONObject.NULL)
                .put("entitlement", window?.let {
                    JSONObject().put("id", it.id).put("plan_code", it.plan)
                        .put("starts_at", Instant.ofEpochMilli(it.starts).toString())
                        .put("ends_at", Instant.ofEpochMilli(it.ends).toString())
                } ?: JSONObject.NULL)
        fun parseOffline(payload: JSONObject, id: String? = null) =
            SubscriptionClient.parseAccess(payload, id, fixture.userId)

        assertEquals(null, parseOffline(reply(null, epoch)).window)
        assertThrows(IllegalStateException::class.java) {
            parseOffline(reply(fixture, epoch, user = "other-fixture-account"))
        }
        assertThrows(IllegalStateException::class.java) {
            parseOffline(reply(null, 0))
        }
        assertThrows(IllegalStateException::class.java) {
            parseOffline(reply(fixture.copy(ends = epoch), epoch))
        }
        assertFalse(paid.hasVerifiedAccess(app))
        val verified = requireNotNull(parseOffline(reply(fixture, epoch)).window)
        assertEquals(fixture, verified)
        paid.cacheVerified(app, verified)
        assertTrue(paid.hasVerifiedAccess(app))
        assertFalse("Verification must not activate protection", paid.isActive(app))
        assertTrue(paid.begin(app))
        assertTrue(paid.isActive(app))
        assertEquals(cutoff, paid.endsAt(app))

        val now = epoch + 60_000L
        assertThrows(IllegalStateException::class.java) {
            paid.reconcile(app, AccessCheck("wrong-account", fixture.id, now, null))
        }
        assertThrows(IllegalStateException::class.java) {
            paid.reconcile(app, AccessCheck(fixture.userId, "wrong-period", now, null))
        }
        assertTrue(paid.isActive(app))
        assertEquals(cutoff, paid.endsAt(app))

        val later = fixture.copy(ends = cutoff + 86_400_000L, serverNow = now)
        assertFalse(paid.reconcile(app, AccessCheck(fixture.userId, fixture.id, now, later)))
        assertTrue(paid.isActive(app))
        assertEquals("Renewal must not silently extend the consented period", cutoff, paid.endsAt(app))

        assertThrows(IllegalStateException::class.java) {
            parseOffline(reply(null, now, fixture.id, "other-fixture-account"), fixture.id)
        }
        assertThrows(IllegalStateException::class.java) {
            parseOffline(reply(null, now, "other-fixture-period"), fixture.id)
        }
        assertTrue(paid.isActive(app))
        assertTrue(paid.reconcile(app, parseOffline(reply(null, now, fixture.id), fixture.id)))
        assertFalse("Matching server-confirmed revocation ends protection early", paid.isActive(app))
        assertFalse(paid.hasVerifiedAccess(app))
        assertFalse(paid.begin(app))

        val next = fixture.copy(id = "fixture-next-period", serverNow = now)
        paid.cacheVerified(app, next)
        assertTrue(paid.begin(app))
        assertTrue(paid.reconcile(app, AccessCheck(next.userId, next.id, cutoff, null)))
        assertFalse("Matching server expiry ends protection at its cutoff", paid.isActive(app))
        assertFalse(paid.hasVerifiedAccess(app))
        assertFalse(paid.begin(app))
    }
}
