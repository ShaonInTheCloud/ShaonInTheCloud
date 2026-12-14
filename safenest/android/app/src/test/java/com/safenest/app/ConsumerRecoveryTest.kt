package com.safenest.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumerRecoveryTest {
    @Test
    fun directDoesNotOfferNewTrialsButPlayKeepsItsExistingOffer() {
        when (BuildConfig.FLAVOR) {
            "direct" -> {
                assertFalse(BuildConfig.PUBLIC_TRIAL_OFFERED)
                try {
                    SubscriptionClient.startTrial("", "", "invalid-test-plan")
                    org.junit.Assert.fail("Direct must reject an unavailable trial before network access")
                } catch (error: AccessException) {
                    org.junit.Assert.assertEquals(AccessErrors.TRIAL_UNAVAILABLE, error.reason)
                }
            }
            "play" -> assertTrue(BuildConfig.PUBLIC_TRIAL_OFFERED)
        }
    }

    @Test
    fun consumerVariantsDoNotInterceptSystemSettings() {
        if (BuildConfig.FLAVOR != "direct" && BuildConfig.FLAVOR != "play") return

        assertFalse("Consumer builds must not intercept Android recovery", BuildConfig.ALLOW_SYSTEM_GUARD)
        assertFalse("A disposable test session must never be enabled in consumer builds", BuildConfig.LOCAL_TEST_BUILD)
        assertTrue(appGuardDisclosure("en").contains("Android uninstall and permission controls remain available."))
        assertTrue(appGuardDisclosure("bn").contains("Android-এর আনইনস্টল ও অনুমতির নিয়ন্ত্রণ ব্যবহার করা যায়।"))
    }
}
