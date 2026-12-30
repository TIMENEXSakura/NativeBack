package dev.local.nativeback;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Explicit per-build settings. No actions, exported components, or network access. */
public abstract class Stage extends BroadcastReceiver {
    public static final class TrialV4 extends Stage {}
    public static final class VerifiedV4 extends Stage {}
    public static final class MirrorV4 extends Stage {}
    public static final class IndependentV5 extends Stage {}
    public static final class HomeV6 extends Stage {}
    public static final class ForceV8 extends Stage {}
    public static final class OverviewV7 extends Stage {}
    public static final class InteropV5 extends Stage {}
    @Override public final void onReceive(Context context, Intent intent) {}
}
