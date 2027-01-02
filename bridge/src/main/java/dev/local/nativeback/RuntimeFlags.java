package dev.local.nativeback;

final class RuntimeFlags {
    static final int GESTURE=1,CONNECTED=2,DRAG=4,RECENTS=8,EXCLUSIVE=16,FORCED=32,SEPARATE=64;
    static final int SAFE_UI=128, SAFE_HOME=256, SAFE=SAFE_UI|SAFE_HOME;
    private RuntimeFlags(){}
}
