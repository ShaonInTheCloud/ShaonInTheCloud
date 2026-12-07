package com.safenest.app;

/**
 * When the VPN should pause all internet because the Accessibility guard stopped during a paid period
 * (SafeNestVpnService.watchGuard). Pure logic so the timing rules are tested without a device.
 */
public final class GuardWatchRules {
    /** Long enough for Android to rebind the guard after an app update or a brief restart. */
    public static final long GRACE_MILLIS = 45_000;

    public static final class Decision {
        public final boolean failClosed, seenUp;
        public final long downSince;
        Decision(boolean failClosed, boolean seenUp, long downSince) { this.failClosed = failClosed; this.seenUp = seenUp; this.downSince = downSince; }
    }

    private GuardWatchRules() {}

    /**
     * @param expected the user chose the guard and a paid period is active
     * @param up the guard is switched on in Settings and connected right now
     * @param seenUp the guard has run at least once during this period (so setup is never cut off)
     * @param downSince when the guard was first seen down, or 0
     */
    public static Decision decide(boolean expected, boolean up, boolean seenUp, long downSince, boolean failClosed, long now) {
        if (!expected) return new Decision(false, false, 0);
        if (up) return new Decision(false, true, 0);
        if (!seenUp) return new Decision(false, false, 0);
        long since = downSince == 0 || downSince > now ? now : downSince;
        return new Decision(failClosed || now - since >= GRACE_MILLIS, true, since);
    }
}
