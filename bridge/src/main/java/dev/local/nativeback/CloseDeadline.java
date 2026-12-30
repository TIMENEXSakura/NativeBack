package dev.local.nativeback;

/** One deadline per Shell close, including time spent waiting for Home. */
final class CloseDeadline {
    // Measured on the paired stock launcher at 120 Hz. The first
    // measurable movement is ~120 ms after UP including VSYNC. The surface
    // is removed at 4% opacity after ~360 ms of actual spring motion.
    static final int VISIBLE_TAIL=360;
    // A warmed, already prepared HOME on a passive close skips about 4-5
    // display intervals of normal dispatch (350 vs 392 ms to 10% alpha).
    // Account for any time already spent preparing the same transition.
    // A bound launch, or a late reply, can proceed immediately.
    static long dispatchLead(long up,long now,boolean bound){
        return bound || up<=0 || now<up?0:Math.max(0L,42L-(now-up));
    }
    static long remainingLead(long up,long now){
        if(up<=0 || now<up)return 0;
        return Math.max(0L,104L-(now-up));
    }
    private final long until;
    CloseDeadline(long now,long shellLimit) {
        // Shell uses 2000 ms on this build. Finish first, leaving its own
        // watchdog intact. A slow remote must not disable the next flight.
        until=now+Math.max(0,Math.min(2000,shellLimit)-180);
    }
    long remaining(long now){return Math.max(0,until-now);}
}
