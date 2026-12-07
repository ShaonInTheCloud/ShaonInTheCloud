package com.safenest.app;

public final class GuidedProtectionStateRegression {
    public static void main(String[] args) {
        expect(GuidedProtectionState.VERIFY, false, false, "ok", false);
        expect(GuidedProtectionState.SETUP, false, true, "ok", false);
        expect(GuidedProtectionState.WAITING, true, true, "waiting", false);
        expect(GuidedProtectionState.WAITING, true, true, null, false);
        expect(GuidedProtectionState.RUNNING, true, true, "ok", false);
        expect(GuidedProtectionState.ATTENTION, true, true, "failed", false);
        expect(GuidedProtectionState.LOCKDOWN, true, true, "ok", true);
        System.out.println("Guided protection: 7 cases passed.");
    }

    private static void expect(GuidedProtectionState expected, boolean running, boolean verified,
                               String health, boolean lockdown) {
        GuidedProtectionState result = GuidedProtectionState.resolve(running, verified, health, lockdown);
        if (result != expected) throw new AssertionError("Expected " + expected + ", got " + result);
    }
}
