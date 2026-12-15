package com.safenest.app

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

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

        paid.cacheVerified(app, fixture)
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

        assertTrue(paid.reconcile(app, AccessCheck(fixture.userId, fixture.id, now, null)))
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
