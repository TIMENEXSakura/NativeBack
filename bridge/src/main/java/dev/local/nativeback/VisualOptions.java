package dev.local.nativeback;

import android.content.SharedPreferences;

/** SystemUI receives one remote change notification per save. No binder calls on MOVE. */
final class VisualOptions {
    static volatile GestureStyle active = GestureStyle.DEFAULT;
    private static volatile SharedPreferences remote;
    private static final SharedPreferences.OnSharedPreferenceChangeListener WATCH = (prefs,key) -> refresh(prefs);
    static GestureStyle read(SharedPreferences prefs) {
        int[] raw = new int[GestureStyle.Option.values().length];
        for(GestureStyle.Option o:GestureStyle.Option.values())
            raw[o.ordinal()] = prefs.getInt(o.name(),o.initial);
        // Migrate the old HSV controls as a single color. Do not write to the
        // user's preferences until the next explicit save in the settings app.
        if(!prefs.contains("RED") || !prefs.contains("GREEN") || !prefs.contains("BLUE")){
            var s=new GestureStyle(raw);
            int color=android.graphics.Color.HSVToColor(new float[]{
                    s.get(GestureStyle.Option.HUE),s.get(GestureStyle.Option.SATURATION)/100f,
                    s.get(GestureStyle.Option.LIGHTNESS)/100f});
            raw[GestureStyle.Option.RED.ordinal()]=(color>>>16)&255;
            raw[GestureStyle.Option.GREEN.ordinal()]=(color>>>8)&255;
            raw[GestureStyle.Option.BLUE.ordinal()]=color&255;
        }
        if(!prefs.contains("FILL_FADE") && raw[GestureStyle.Option.FROST.ordinal()]>0)
            raw[GestureStyle.Option.FILL_FADE.ordinal()]=78;
        return new GestureStyle(raw);
    }
    private static void refresh(SharedPreferences prefs) {
        try {active=read(prefs);}catch(RuntimeException ignored){}
    }
    static final String ENABLED_AT="force_since";
    static long enabledAt(){
        try{return remote!=null ? remote.getLong(ENABLED_AT,0L) : 0L;}
        catch(RuntimeException unavailable){return 0L;}
    }
    static void attach(Entry module) {
        try {
            remote=module.getRemotePreferences(GestureStyle.GROUP);
            remote.registerOnSharedPreferenceChangeListener(WATCH);
            refresh(remote);
        }catch(Throwable unavailable){ /* Use the unchanged platform defaults. */ }
    }
}
