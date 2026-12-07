package com.safenest.app;

/** Read-only presentation state; it never grants permissions or starts a service. */
enum GuidedProtectionState {
    VERIFY, SETUP, WAITING, ATTENTION, LOCKDOWN, RUNNING;

    static GuidedProtectionState resolve(boolean running, boolean verified, String dnsHealth, boolean lockdown) {
        if (!running) return verified ? SETUP : VERIFY;
        if (lockdown) return LOCKDOWN;
        if ("failed".equals(dnsHealth)) return ATTENTION;
        if ("ok".equals(dnsHealth)) return RUNNING;
        return WAITING;
    }
}
