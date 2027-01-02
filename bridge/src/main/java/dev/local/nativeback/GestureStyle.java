package dev.local.nativeback;

/** An immutable snapshot for one gesture. Zeroed fields from older peers use stock defaults. */
public final class GestureStyle {
    public static final String GROUP = "gesture_visual_v1";
    // Preference values are stable across upgrades. The original black/white preset
    // used a black base in light mode, which is the inverse option in the menu.
    public static final int SYSTEM_COLOR = 0, MONO_INVERSE = 1, CUSTOM_RGB = 2, MONO_NORMAL = 3, MONO_AUTO = 4;

    public enum Option {
        PALETTE(SYSTEM_COLOR, SYSTEM_COLOR, MONO_AUTO), HUE(331,0,359), SATURATION(46,0,100), LIGHTNESS(86,12,100),
        SIZE(100,80,125), FROST(0,0,40),
        HORIZONTAL(100,0,120), LIFT(100,0,140), FOLLOW(100,0,130),
        CURVE(100,0,150), DESKTOP_BLUR(100,0,110), REACH(100,55,110),
        RED(219,0,255), GREEN(118,0,255), BLUE(167,0,255),
        FILL_FADE(0,0,100), ARROW_FADE(0,0,100), LIQUID(0,0,1), INVERT(0,0,2), RIM(78,0,100);
        public final int initial,min,max;
        Option(int initial,int min,int max){this.initial=initial;this.min=min;this.max=max;}
        public int valid(int value){return value<min || value>max ? initial : value;}
    }
    public static final GestureStyle DEFAULT = new GestureStyle(new int[0]);
    private final int[] values;
    public GestureStyle(int[] raw){
        Option[] options=Option.values();
        values=new int[options.length];
        for(Option o:options)values[o.ordinal()]=o.ordinal()<raw.length?o.valid(raw[o.ordinal()]):o.initial;
    }
    public int get(Option key){return values[key.ordinal()];}
    public boolean liquid(){return get(Option.LIQUID)==1;}
    public boolean monochrome(){
        int palette=get(Option.PALETTE);
        return liquid() || palette==MONO_NORMAL || palette==MONO_INVERSE || palette==MONO_AUTO;
    }
    public boolean automatic(){
        return liquid() ? get(Option.INVERT)==2 : get(Option.PALETTE)==MONO_AUTO;
    }
    public boolean whiteBase(boolean night){return whiteBase(night,null);}
    public boolean whiteBase(boolean night,Boolean bright){
        if(automatic() && bright!=null)return bright;
        // The water drop has its own direction. Toggling it leaves the ordinary preset intact.
        boolean inverse=liquid() ? get(Option.INVERT)==1 : get(Option.PALETTE)==MONO_INVERSE;
        return night==inverse;
    }
    public int rgb(){return 0xff000000 | get(Option.RED)<<16 | get(Option.GREEN)<<8 | get(Option.BLUE);}
    public int blurDp(){
        int dp=get(Option.FROST);
        return liquid() && dp==0 ? 16 : dp;
    }
    private static int alpha(float anim,int fade,int maximum){
        if(!(anim>0))return 0;
        return Math.round(maximum * Math.min(1f,anim) * (100-fade) / 100f);
    }
    public int fillAlpha(float anim){
        // The drop has its own thin tint. Its edge light and background blur are independent.
        return alpha(anim,get(Option.FILL_FADE),liquid()?76:255);
    }
    public int rimAlpha(float anim){
        if(!liquid() && !automatic() && get(Option.FROST)==0 && get(Option.FILL_FADE)==0)return 0;
        return alpha(anim,100-get(Option.RIM),255);
    }
    public int arrowAlpha(float anim){return alpha(anim,get(Option.ARROW_FADE),255);}
    private int pair(Option hi,Option lo){return (get(hi)<<8) | get(lo);}
    // These values are exact, finite integers in previously unused STOCK_FRAME fields.
    float axis(){return 65536+pair(Option.HORIZONTAL,Option.LIFT);}
    float response(){return pair(Option.FOLLOW,Option.CURVE);}
    float finish(){return pair(Option.DESKTOP_BLUR,Option.REACH);}
    public static double curve(double p,int strength){
        if(!(p>0))return 0;
        if(p>=1)return 1;
        double q=1-p, q2=q*q, stock=.99*(1-q2*q2*(1+2*p+2*p*p))+.01*p;
        double t=Option.CURVE.valid(strength)/100.0;
        return t<=1 ? p+(stock-p)*t : 1-Math.pow(1-stock,t);
    }
}
