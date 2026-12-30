package dev.local.nativeback;

/**
 * One recent launch from Home. Screen positions alone can never select a
 * task. Bind the geometry to a matching full-screen transition on display 0.
 * No list of package names, view references, task history or saved layout.
 */
final class IconTargets {
    static final class Box {
        final float x,y,w,h;
        final long serial;
        Box(float x,float y,float w,float h,long serial){
            this.x=x;this.y=y;this.w=w;this.h=h;this.serial=serial;
        }
    }
    private int task=-1, launchW,launchH;
    private long launchAt,priorLaunchAt,lastSerial,at,barrier;
    private float[] raw;
    private volatile int launches,updates,rejected,bound,completed;
    volatile String state="empty";
    private int lastDelta;

    synchronized void detach() {
        lastSerial=barrier=priorLaunchAt=launchAt=0;
        clear(0);
    }
    synchronized void clear(long now){
        task=-1;
        raw=null;
        at=0;
        barrier=Math.max(barrier,now);
        state="empty";
    }
    synchronized void opened(int id,int width,int height,long time) {
        if(id<=0 || time<=0 || width<320 || height<=width || width>16384 || height>16384){
            clear(time);return;
        }
        launches++;
        priorLaunchAt=launchAt;
        task=id;
        launchW=width;launchH=height;
        launchAt=time;
        state="open";
    }
    synchronized void observe(long serial,long time,int reason,float[] rects) {
        if(serial<=lastSerial || serial<=0 || time<=0) return;
        lastSerial=serial;
        at=time;
        raw=null;
        updates++;
        if(reason!=0 || rects==null || rects.length!=8) {
            state=reason==1?"noSource":reason==2?"class":"invalid";
            rejected++;
            return;
        }
        for(float v:rects) if(!Float.isFinite(v) || Math.abs(v)>16384) {
            state="invalid"; rejected++;return;
        }
        raw=rects.clone();
        state="observed";
    }
    // Use logical fullscreen bounds from the *same* launcher call. Flutter's
    // devicePixelRatio can differ from resources.displayMetrics.density.
    synchronized Box resolve(int id,int user,int w,int h,long now) {
        if(raw==null) return null;
        if(id<=0 || user!=0 || id!=task){state="task";return null;}
        if(w!=launchW || h!=launchH){state="size";return null;}
        long delta=at-launchAt;
        lastDelta=(int)Math.max(-9999L,Math.min(9999L,delta));
        if(at<=barrier || at<=priorLaunchAt || delta< -220 || delta>700 ||
                now<at-3 || now<launchAt || now-at>86400000L) {state="expired";return null;}
        // With two immediate launches, never re-use the earlier rectangle.
        if(priorLaunchAt>0 && launchAt-priorLaunchAt<350 && delta<0) {
            state="ambiguous";return null;
        }
        float a=raw[0],b=raw[1],r=raw[2],d=raw[3];
        float fw=raw[6]-raw[4],fh=raw[7]-raw[5];
        if(Math.abs(raw[4])>1.5f || Math.abs(raw[5])>1.5f || fw<240 || fh<=fw ||
                Math.abs((fw*h)/(fh*w)-1f)>.008f) {state="display";return null;}
        float iw=r-a,ih=d-b;
        if(iw<24 || ih<24 || iw>fw*.32f || ih>fw*.32f || Math.abs(iw/ih-1f)>.18f ||
                a<0 || b<0 || r>fw || d>fh) {state="bounds";return null;}
        float sx=w/fw,sy=h/fh;
        if(sx<.75f || sx>8f) {state="scale";return null;}
        int width=Math.round(iw*sx),height=Math.round(ih*sy);
        float x=Math.round((a+iw*.5f)*sx)-width*.5f;
        float y=Math.round((b+ih*.5f)*sy)-height*.5f;
        if(x<0 || y<0 || x+width>w || y+height>h) {state="edge";return null;}
        state="matched";
        bound++;
        return new Box(x,y,width,height,lastSerial);
    }
    synchronized void completed(int id,long now) {
        completed++;
        if(id==task && launchAt<=now) clear(now);
    }
    synchronized String report() {
        return "origin="+state+" iconFlow="+launches+","+updates+","+rejected+","+bound+","+completed
                +" iconDelta="+lastDelta;
    }
}
