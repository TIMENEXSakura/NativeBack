package dev.local.nativeback;

/** The HOME role and the system recents provider may belong to different apps. */
public final class OverviewPolicy {
    public static final int STOCK=0,HOME=1,AOSP=2,XIAOMI=3;
    public static final int READY=0, NO_SERVICE=1, DIFFERENT_PROVIDER=2,
            DISCONNECTED=3, UNVERIFIED=4;
    public static final class Choice {
        public final int target,reason;
        public final boolean fallbackMissing;
        Choice(int target,int reason,boolean missing) {
            this.target=target;this.reason=reason;this.fallbackMissing=missing;
        }
    }
    private OverviewPolicy(){}
    static Choice choose(boolean stock,boolean advertised,boolean configured,boolean bound,
            boolean verified,boolean requestedMiui,boolean miui) {
        if(stock)return new Choice(STOCK,READY,false);
        int reason=!advertised?NO_SERVICE:!configured?DIFFERENT_PROVIDER:
                !bound?DISCONNECTED:!verified?UNVERIFIED:READY;
        if(reason==READY)return new Choice(HOME,READY,false);
        boolean missing=requestedMiui && !miui;
        return new Choice(requestedMiui && miui?XIAOMI:AOSP,reason,missing);
    }
}
