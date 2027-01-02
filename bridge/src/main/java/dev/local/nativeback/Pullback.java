package dev.local.nativeback;

/** Track the last change in direction independently of the indicator animation. */
final class Pullback {
    private float peak,low;
    private long peakAt,lowAt;
    private boolean reversing;
    void sample(float x,long time,float slop){
        if(!Float.isFinite(x))return;
        if(x>=peak || (reversing && x-low>=slop && x>slop)){
            peak=low=x;
            peakAt=lowAt=time;
            reversing=false;
        }else if(x<low){
            low=x;
            lowAt=time;
            if(peak-x>=slop)reversing=true;
        }else if(!reversing && peak-x<slop*.3f){
            peakAt=time;
        }
    }
    boolean cancel(float end,long time,float slop){
        if(!Float.isFinite(end) || end<=slop)return true;
        sample(end,time,slop);
        if(!reversing)return false;
        float retreat=peak-end;
        if(end<=peak*.45f && retreat>=slop)return true;
        return retreat>=2f*slop && retreat>=peak*.22f && time>=peakAt && time-peakAt<=155
                && time>=lowAt && time-lowAt<=65;
    }
}
