package dev.local.nativeback;

/**
 * The pointer/panel can start before the preceding WM transition is idle.
 * Never send a threshold or trigger to the old callback. Only the first
 * accepted sample and the latest position need to cross that boundary.
 */
final class FollowUp {
    static final long MAX_AGE=850;
    static final class Previous {
        final long source,destination,released;
        final int type;
        final boolean committed;
        final boolean waitForIdle;
        final Object tracker;
        Previous(long source,long destination,long released,int type,boolean committed,Object tracker) {
            this(source,destination,released,type,committed,tracker,false);
        }
        private Previous(long source,long destination,long released,int type,boolean committed,Object tracker,boolean waitForIdle){
            this.waitForIdle=waitForIdle;
            this.source=source;this.destination=destination;this.released=released;
            this.type=type;this.committed=committed;this.tracker=tracker;
        }
        static Previous waiting(long task,long down){
            return new Previous(task,task,down,-1,false,null,true);
        }
        boolean accepts(long foreground,long now) {
            if(waitForIdle)return source>0 && source==foreground && now>=released && now-released<MAX_AGE;
            return source>0 && destination>0 && tracker!=null
                    && (type==2 || type==3 || type==1 && !committed)
                    && (source==destination || committed && type==3 && source>>>32==destination>>>32)
                    && (foreground==source || foreground==destination)
                    && now>=released && now-released<MAX_AGE;
        }
    }
    final Previous previous;
    final long down;
    // Written on the input thread. Frozen before posting to the Shell executor.
    private boolean consumed;
    private long releasedAt;
    boolean sampled,selected,released;
    float firstX,firstY,x,y;
    FollowUp(Previous previous,long down) {
        this.previous=previous;this.down=down;
    }
    boolean sample(float x,float y,boolean selected) {
        if(consumed || released || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        if(!sampled){firstX=x;firstY=y;sampled=true;}
        this.x=x;this.y=y;this.selected=selected;
        return true;
    }
    boolean release(boolean commit) {return release(commit,down);}
    boolean release(boolean commit,long now) {
        if(consumed || released || !sampled) return false;
        released=true;releasedAt=now;
        if(!commit) consumed=true;
        return true;
    }
    // A queued, held contact can outlive the preceding transition. Only
    // discard a *released* request if late delivery could replay a back.
    boolean expired(long now) {
        return now<down || released && (now<releasedAt || now-releasedAt>=MAX_AGE);
    }
    boolean take(long foreground,long now) {
        if(consumed || !sampled) return false;
        consumed=true;
        return !expired(now) && foreground==previous.destination && previous.accepts(foreground,down);
    }
    // Keep the animator, easing and completion listeners. Only retime
    // a long, still-running tail after another edge actually wins.
    static long duration(long duration,long played) {
        if(duration<160 || duration>700 || played<0 || duration-played<=110) return duration;
        return Math.max(duration/4,Math.round(92d*duration/(duration-played)));
    }
}
