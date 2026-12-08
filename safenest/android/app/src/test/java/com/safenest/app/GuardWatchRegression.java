package com.safenest.app;

public final class GuardWatchRegression {
    public static void main(String[] args) {
        long t = 1_000_000;
        GuardWatchRules.Decision d;
        d = GuardWatchRules.decide(true, false, false, 0, false, t);
        check(!d.failClosed && !d.seenUp, "first-time setup is never cut off");
        d = GuardWatchRules.decide(true, true, false, 0, false, t);
        check(!d.failClosed && d.seenUp && d.downSince == 0, "guard running arms the watchdog");
        d = GuardWatchRules.decide(true, false, true, 0, false, t);
        check(!d.failClosed && d.downSince == t, "grace period starts");
        d = GuardWatchRules.decide(true, false, true, t, false, t + GuardWatchRules.GRACE_MILLIS - 1);
        check(!d.failClosed, "still inside grace");
        d = GuardWatchRules.decide(true, false, true, t, false, t + GuardWatchRules.GRACE_MILLIS);
        check(d.failClosed, "internet pauses after grace");
        d = GuardWatchRules.decide(true, true, true, t, true, t + 999_999);
        check(!d.failClosed && d.downSince == 0, "internet returns when the guard is back");
        d = GuardWatchRules.decide(false, false, true, t, true, t + 999_999);
        check(!d.failClosed && !d.seenUp, "period over: never paused, watchdog disarmed");
        d = GuardWatchRules.decide(true, false, true, t + 50_000, false, t);
        check(!d.failClosed && d.downSince == t, "clock moved back: grace restarts, no instant pause");
        System.out.println("GuardWatchRegression passed");
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
