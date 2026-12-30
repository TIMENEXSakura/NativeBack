package dev.local.nativeback;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import dev.local.nativeback.panel.BackPanelController;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Missing single-display input glue for the Android 17 EdgeBackGestureHandler.
 * Reuse SystemUI's Android 17 input monitor. Only left/right edge gestures on
 * the default display are processed. The two strip views are a compatibility
 * fallback if the ROM also removed its shared input classes.
 */
final class EdgeInput implements BackPanelController.BackCallback, DisplayManager.DisplayListener {
    private static final int EDGE_TYPE=2027, PANEL_TYPE=2024;
    private final Endpoint link;
    private final Shell shell;
    private final Object edge, sysUiState;
    private final AtomicBoolean blocked;
    private final Method disabled, stateFlags, pilfer, getRoot, getToken, trusted;
    private final Field allowed, quickstep, features;
    private final InputManager im;
    private final DisplayManager dm;
    private final Display screen;
    private final Context stripContext;
    private final WindowManager wm;
    private final Exclusions exclusions=new Exclusions();
    private final BackPanelController panel;
    private final Point size=new Point();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final float slop;
    private Edge left,right;
    private AospEdgeMonitor monitor;
    private NavigationInput lift;
    private Edge stream;
    private int seq;
    private boolean disposed, panelAdded;
    private volatile String status="starting", decision="idle";
    private volatile int claims,stale,wideLeft,wideRight,wideHidden,wideBlocked;
    private int rotation;
    private volatile int lag,slowest,lastCost,defers,busy;
    private volatile Drag owner,pending;
    private volatile FollowUp.Previous previous;
    private volatile int queued,attached,early,lifted,aborted,waitMs,retimed,misses;
    private volatile String chain="idle";
    private boolean trigger;
    private int panelSide=-1;

    EdgeInput(Endpoint link,Object edge) throws Exception {
        this.link=link;
        this.shell=link.shell;
        this.edge=edge;
        ClassLoader l=edge.getClass().getClassLoader();
        sysUiState=Shell.read(edge,"mSysUiState");
        stateFlags=l.loadClass("com.android.systemui.model.SysUiState").getMethod("getFlags");
        disabled=l.loadClass("com.android.systemui.shared.system.QuickStepContract")
                .getMethod("isBackGestureDisabled",long.class,boolean.class);
        allowed=Shell.field(edge,"mIsBackGestureAllowed");
        quickstep=Shell.field(edge,"mDisabledForQuickstep");
        blocked=(AtomicBoolean)Shell.read(edge,"mGestureBlockingActivityRunning");
        im=shell.context.getSystemService(InputManager.class);
        dm=shell.context.getSystemService(DisplayManager.class);
        screen=dm.getDisplay(Display.DEFAULT_DISPLAY);
        Context display=shell.context.createDisplayContext(screen);
        stripContext=display.createWindowContext(EDGE_TYPE,null);
        wm=stripContext.getSystemService(WindowManager.class);
        Context pc=display.createWindowContext(PANEL_TYPE,null);
        WindowManager pw=pc.getSystemService(WindowManager.class);
        panel=new BackPanelController(pc,pw,new Handler(Looper.getMainLooper()));
        pilfer=InputManager.class.getMethod("pilferPointers",IBinder.class);
        getRoot=View.class.getMethod("getViewRootImpl");
        getToken=getRoot.getReturnType().getMethod("getInputToken");
        trusted=LayoutParams.class.getMethod("setTrustedOverlay");
        features=LayoutParams.class.getField("inputFeatures");
        slop=.75f*ViewConfiguration.get(stripContext).getScaledTouchSlop();
    }

    String report() {
        return "input="+status+" exclusions="+exclusions.ready()+" decision="+decision
                +" claims="+claims+" stale="+stale+" panel="+panel.phase()+" side="+panelSide
                +" wide="+wideLeft+","+wideRight+","+wideHidden+","+wideBlocked
                +" frames="+panel.frameCount()+" ballBlurFrames="+panel.blurFrames()
                +" ballStyle="+VisualOptions.active.get(GestureStyle.Option.PALETTE)+"/"
                +VisualOptions.active.get(GestureStyle.Option.SIZE)+"/"
                +VisualOptions.active.get(GestureStyle.Option.FROST)
                +" lensFrames="+panel.lensFrames()+"/"+panel.rimFrames()
                +" ballAlpha="+VisualOptions.active.fillAlpha(1f)+"/"+VisualOptions.active.arrowAlpha(1f)
                +" rimAlpha="+VisualOptions.active.rimAlpha(1f)
                +" glassDrop="+VisualOptions.active.liquid()+"/"+VisualOptions.active.get(GestureStyle.Option.INVERT)
                +" response="+VisualOptions.active.get(GestureStyle.Option.CURVE)
                +" force="+shell.force+" timing="+lag+","+lastCost+","+slowest+","+busy+","+defers
                +" parallel="+queued+","+attached+","+early+","+lifted+","+aborted+","+waitMs+","+retimed
                +" chain="+chain+" misses="+misses;
    }

    private int dp(int n) {
        return Math.round(stripContext.getResources().getDisplayMetrics().density*n);
    }

    private LayoutParams layout(int width,int height,int type,String name) throws Exception {
        int flags=LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | LayoutParams.FLAG_NOT_TOUCH_MODAL;
        if (type==PANEL_TYPE) flags|=LayoutParams.FLAG_NOT_TOUCHABLE;
        LayoutParams p=new LayoutParams(width,height,type,flags,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.LEFT|Gravity.TOP;
        p.setTitle("NativeBack-"+name);
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.windowAnimations=0;
        trusted.invoke(p);
        return p;
    }

    private LayoutParams strip(int side) throws Exception {
        // Match the 21 dp Xiaomi edges and leave the home/recents and notification bands free.
        LayoutParams p=layout(dp(21),Math.max(1,size.y-dp(96)-dp(29)),EDGE_TYPE,side==0?"Left":"Right");
        p.y=dp(96);
        p.gravity=(side==0?Gravity.LEFT:Gravity.RIGHT)|Gravity.TOP;
        int spy=LayoutParams.class.getField("INPUT_FEATURE_SPY").getInt(null);
        features.setInt(p,features.getInt(p)|spy);
        return p;
    }

    void install() throws Exception {
        screen.getRealSize(size);
        rotation=screen.getRotation();
        link.quick.feed.display(size.x,size.y,dp(29));
        exclusions.register();
        panel.setBackCallback(this);
        panel.prepare();
        panel.setDisplaySize(size);
        panel.setLayoutParams(layout(dp(105),dp(268),PANEL_TYPE,"BackPanel"));
        panelAdded=true;
        left=new Edge(0);
        right=new Edge(1);
        AospEdgeMonitor aosp=new AospEdgeMonitor();
        try {
            aosp.open(edge.getClass().getClassLoader(),this::inputEvent);
            monitor=aosp;
            status="edge-swipe";
        } catch(Throwable unavailable) {
            aosp.close();
            wm.addView(left,strip(0));
            wm.addView(right,strip(1));
            status="strips-"+unavailable.getClass().getSimpleName();
        }
        dm.registerDisplayListener(this,handler);
        if(monitor!=null) {
            try {lift=new NavigationInput(link,monitor,()->(long)stateFlags.invoke(sysUiState));}
            catch(Throwable error){link.route.fault("shelf",error);}
        }
        link.route.attach(lift);
    }
    private void inputEvent(MotionEvent e) {
        if(disposed || monitor==null) return;
        try {
            int a=e.getActionMasked();
            if(lift!=null && lift.event(e,size.x,size.y,owner==null && pending==null && !blocked.get()))return;
            if(a==MotionEvent.ACTION_DOWN) {
                if(owner!=null) cancel();
                if(pending!=null) abandon(pending,"newDown");
                stream=null;
                float x=e.getRawX(),y=e.getRawY();
                if(y<dp(96) || y>=size.y-dp(29) || x<0 || x>=size.x) return;
                if(x<dp(21)) stream=left;
                else if(x>=size.x-dp(21)) stream=right;
                if(stream==null) return;
            }
            Edge target=stream;
            if(target==null) return;
            target.receive(e);
            if(target.possible==null || a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL) {
                stream=null;
                monitor.batching(true);
            }
        } catch(Throwable t) {link.failure("monitor",t);}
    }

    @Override public void onDisplayChanged(int displayId) {
        if (disposed || displayId!=0) return;
        try {
            Point now=new Point();
            screen.getRealSize(now);
            link.quick.feed.display(now.x,now.y,dp(29));
            int nextRotation=screen.getRotation();
            if (now.equals(size) && nextRotation==rotation) return;
            if(lift!=null)lift.reset();
            rotation=nextRotation;
            cancel();
            if(pending!=null) abandon(pending,"display");
            previous=null;
            size.set(now.x,now.y);
            panel.refresh();
            panel.setDisplaySize(size);
            stream=null;
            if(monitor==null) {
                wm.updateViewLayout(left,strip(0));
                wm.updateViewLayout(right,strip(1));
            } else monitor.batching(true);
        } catch(Throwable t) { link.failure("rotation",t); }
    }
    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {if(id==0) dispose();}

    void dispose() {
        if(disposed) return;
        disposed=true;
        // Detaching an input display is not an opt-out. The next display inherits the user policy.
        link.route.dispose();
        status="off";
        pending=null;
        previous=null;
        try { cancel(); } catch(Throwable ignored) {}
        try { dm.unregisterDisplayListener(this); } catch(Throwable ignored) {}
        exclusions.close();
        if(monitor!=null) monitor.close();
        for (View v:new View[]{left,right}) {
            try { if (v!=null && v.getParent()!=null) wm.removeViewImmediate(v); }
            catch(Throwable ignored) {}
        }
        try { if(panelAdded) panel.onDestroy(); } catch(Throwable ignored) {}
    }

    private boolean inputAllowed(float x,float y) throws Exception {
        if (!exclusions.allows((int)x,(int)y)) {decision="excluded";return false;}
        if (!allowed.getBoolean(edge) || quickstep.getBoolean(edge) || blocked.get()) {
            decision="disabled";return false;
        }
        long state=(long)stateFlags.invoke(sysUiState);
        long flags=GestureRules.edgeFlags(state,size.x,size.y);
        if ((boolean)disabled.invoke(null,flags,false) || (state & (1L|4L|64L|2048L))!=0) {
            if(size.x>size.y) wideBlocked++;
            decision="sysui";return false;
        }
        if(state!=flags) wideHidden++;
        return true;
    }

    private Drag candidate(int side,MotionEvent event) throws Exception {
        if(owner!=null || pending!=null || !inputAllowed(event.getRawX(),event.getRawY())) return null;
        Shell.Focus focus=shell.eligibleFocus();
        long task=focus==null?0:focus.task();
        if(task==0) {decision=shell.reason;return null;}
        FollowUp next=null;
        if(!shell.idle()) {
            FollowUp.Previous last=previous;
            if(last==null || !last.accepts(task,event.getDownTime()) || !shell.finishing(last.tracker)) {
                busy++;
                if(!shell.force){decision="busy";return null;}
                // Keep the new panel gesture, never reuse the previous callback.
                last=FollowUp.Previous.waiting(task,event.getDownTime());defers++;
            }
            next=new FollowUp(last,event.getDownTime());
            task=last.destination;
        }
        decision=next==null?"armed":"next";
        return new Drag(++seq,side,size.x,size.y,event,task,next,focus.page());
    }

    private static final class Drag {
        final int id,side,width,height;
        final float startX,startY;
        final long downTime,task;
        final FollowUp next;
        final android.content.ComponentName startPage;
        android.content.ComponentName boundPage;
        boolean deferred(){return next!=null && next.previous.waitForIdle;}
        OpeningSwipe.Drive opening;
        volatile QuickstepLink.HomeInput desktop;
        float travel(float at){return side==0?at-startX:startX-at;}
        boolean sped;
        volatile boolean rejected;
        float x,y;
        boolean opened,sent,recorded;
        Drag(int id,int side,int width,int height,MotionEvent event,long task,FollowUp next,android.content.ComponentName page) {
            startPage=page;boundPage=page;
            this.task=task;
            this.next=next;
            this.id=id;
            this.side=side;
            this.width=width;
            this.height=height;
            x=startX=event.getRawX();
            y=startY=event.getRawY();
            downTime=event.getDownTime();
        }
    }

    private final class Edge extends View {
        final int side;
        Drag possible;
        Edge(int side) {
            super(stripContext);
            this.side=side;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setFocusable(false);
            setBackgroundColor(0);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (disposed || !"none".equals(link.fault)) return false;
            try { receive(e); }
            catch(Throwable t) { link.failure("input",t); }
            return true;
        }

        private void receive(MotionEvent e) throws Exception {
            int action=e.getActionMasked();
            if (action==MotionEvent.ACTION_DOWN) {
                possible=null;
                if (!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || e.getPointerCount()!=1
                        || e.getToolType(0)!=MotionEvent.TOOL_TYPE_FINGER
                        && e.getToolType(0)!=MotionEvent.TOOL_TYPE_UNKNOWN) return;
                link.samples++;
                if((e.getRawX()<size.x*.5f)!=(side==0)) {decision="edgeMismatch";return;}
                long arrived=SystemClock.uptimeMillis();
                lag=(int)Math.max(0,arrived-e.getDownTime());
                possible=candidate(side,e);
                lastCost=(int)(SystemClock.uptimeMillis()-arrived);
                slowest=Math.max(slowest,lastCost);
                if (possible==null) {
                    link.quick.pass(side,e.getDownTime());
                    link.refused++;
                    return;
                }
                link.quick.armed(side,e.getDownTime(),e.getRawY(),stripContext.getResources().getDisplayMetrics().density);
                // AOSP sets the side and sends DOWN before the panel can become
                // visible. Relayout while hidden so an old gravity is never drawn.
                panel.configure(VisualOptions.active);
                panel.refresh();
                panel.setIsLeftPanel(side==0);
                panelSide=side;
                forward(e);
                panel.positionBeforeShow();
                if(monitor!=null) monitor.batching(false);
                else requestUnbufferedDispatch(e);
                return;
            }
            Drag s=possible;
            if(s==null || s.rejected) {possible=null;return;}
            if(e.getDownTime()!=s.downTime || action==MotionEvent.ACTION_POINTER_DOWN
                    || action==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1) {
                if(owner==s) cancel();
                link.quick.disarm(s.downTime);
                possible=null;
                return;
            }
            float x=e.getRawX(), y=e.getRawY();
            if (owner!=s) {
                if (action!=MotionEvent.ACTION_MOVE || owner!=null) {link.quick.disarm(s.downTime);possible=null;return;}
                int test=GestureRules.direction(side==0 ? x-s.startX : s.startX-x,
                        y-s.startY,slop,e.getEventTime()-s.downTime,1);
                if (test==GestureRules.WAIT) {link.quick.observed(s.downTime,e.getEventTime(),false);return;}
                if (test==GestureRules.DROP) {link.quick.disarm(s.downTime);possible=null;decision="pass";return;}
                if(monitor!=null) monitor.claim();
                else {
                    IBinder token=(IBinder)getToken.invoke(getRoot.invoke(this));
                    if (token==null) {link.quick.disarm(s.downTime);possible=null;decision="noToken";return;}
                    pilfer.invoke(im,token);
                }
                link.quick.observed(s.downTime,e.getEventTime(),true);
                claims++;
                start(s);
            }
            if (action==MotionEvent.ACTION_MOVE) {
                move(s,e,x,y);
            } else if (action==MotionEvent.ACTION_UP) {
                possible=null;
                forward(e);
                end(s,trigger);
            }
        }
    }

    private void forward(MotionEvent raw) {
        MotionEvent e=MotionEvent.obtainNoHistory(raw);
        try {
            e.setLocation(raw.getRawX(),raw.getRawY());
            panel.onMotionEvent(e);
        } finally {e.recycle();}
    }
    private void signal(Drag s,int action) {
        MotionEvent e=MotionEvent.obtain(s.downTime,action==MotionEvent.ACTION_DOWN?s.downTime:
                android.os.SystemClock.uptimeMillis(),action,s.x,s.y,0);
        try {panel.onMotionEvent(e);} finally {e.recycle();}
    }
    private void start(Drag s) {
        owner=s;
        previous=null;
        link.active=true;
        if(!"unavailable".equals(link.placement)) link.placement=shell.mirror?"mirror":"stock";
        trigger=false;
        link.starts++;
        link.peak=0;
        link.largestJump=0;
        if(s.next!=null) {
            queued++;
            chain="waiting";
            pending=s;
        } else activate(s);
        if(s.side==0) link.left++; else link.right++;
        if(s.width>s.height) {if(s.side==0) wideLeft++; else wideRight++;}
        decision="tracking";
        handler.postDelayed(()->{
            if(owner!=s) return;
            try {link.timeouts++;cancel();}
            catch(Throwable t) {link.failure("timeout",t);}
        },12000);
    }

    private void move(Drag s,MotionEvent event,float x,float y) {
        s.x=x;s.y=y;
        forward(event);
        boolean selected=trigger;
        link.moves++;
        if(pending==s) {
            boolean first=!s.next.sampled;
            if(!s.next.sample(x,y,selected)) {abandon(s,"sample");return;}
            if(first) awaitTransition(s);
            return;
        }
        submit(s,x,y,selected);
    }

    private void activate(Drag s) {
        link.ownerSide=s.side;
        link.releaseTime=0;
        link.actualType=-1;
    }

    // Keep panel feedback and sampling live on the input thread. Never
    // block it on a transition. runOnIdle may run inline, so always post
    // the transfer back through the input looper before opening the track.
    private void awaitTransition(Drag s) {
        handler.postAtTime(()->{
            if(pending==s) abandon(s,"timeout");
        },s.downTime+FollowUp.MAX_AGE);
        shell.executor.execute(()->{
            if(pending!=s) return;
            try {shell.whenIdle(()->handler.post(()->transfer(s)));}
            catch(Throwable ignored) {handler.post(()->transfer(s));}
        });
    }

    private void transfer(Drag s) {
        if(pending!=s) return;
        try {
            long now=SystemClock.uptimeMillis();
            if(disposed || !"none".equals(link.fault) || s.next.expired(now)
                    || (owner!=s && !s.next.released) || size.x!=s.width || size.y!=s.height) {
                abandon(s,"stale");return;
            }
            if(!shell.idle()) {
                if(!s.deferred() && !shell.finishing(s.next.previous.tracker)) {abandon(s,"changed");return;}
                handler.postDelayed(()->transfer(s),9);
                return;
            }
            Shell.Focus focus=shell.eligibleFocus();
            if(!inputAllowed(s.startX,s.startY) || focus==null ||
                    (s.deferred() && (!shell.force || !s.startPage.equals(focus.page()))) ||
                    !s.next.take(focus.task(),now)) {
                abandon(s,"target");return;
            }
            s.boundPage=focus.page();
            pending=null;
            attached++;
            waitMs=(int)(now-s.downTime);
            chain=s.next.released?"resumedUp":"resumed";
            activate(s);
            submit(s,s.next.x,s.next.y,s.next.selected);
            if(s.next.released) finish(s,true,now);
        } catch(Throwable ignored) {abandon(s,"unavailable");}
    }

    private void abandon(Drag s,String reason) {
        if(pending!=s) return;
        pending=null;
        reject(s,reason);
    }
    private void reject(Drag s,String reason) {
        s.rejected=true;
        aborted++;
        chain=reason;
        if(owner!=s) return;
        try {signal(s,MotionEvent.ACTION_CANCEL);} catch(Throwable ignored) {}
        owner=null;
        link.quick.disarm(s.downTime);
        trigger=false;
        link.active=false;
        decision="discard";
    }

    // Called from the two already guarded WM Shell animation listeners.
    // Change only this animator, on its own looper and outside its update
    // callback. Re-anchor the play time so an eased frame is never re-eased.
    void onPostCommitFrame(ValueAnimator animator,int type) {
        if(shell.interop) return;
        Drag s=pending;
        if(s==null || s.sped || !s.next.previous.committed || s.next.previous.type!=type) return;
        Looper looper=Looper.myLooper();
        if(looper==null) return;
        s.sped=true;
        new Handler(looper).post(()->{
            try {
                if(pending!=s || !animator.isRunning() || !shell.finishing(s.next.previous.tracker)) return;
                long total=animator.getDuration(),played=animator.getCurrentPlayTime();
                long shorter=FollowUp.duration(total,played);
                if(shorter>=total || animator.getRepeatCount()!=0) return;
                animator.setDuration(shorter);
                animator.setCurrentFraction((float)played/total);
                retimed++;
            } catch(Throwable ignored) {}
        });
    }

    private void submit(Drag s,float x,float y,boolean selected) {
        // Execute the API and its threshold notification in order on WM Shell's
        // executor. The ROM implementation of onThresholdCrossed() is synchronous.
        shell.executor.execute(()->{
            if(!"none".equals(link.fault) || s.rejected) return;
            try {
                if(s.desktop!=null) {
                    s.desktop.post(MotionEvent.ACTION_MOVE,s.travel(x),y-s.startY);
                    return;
                }
                boolean first=!s.opened;
                if(first) {
                    if(s.next!=null && (!shell.idle() || shell.eligibleTask()!=s.task
                            || !s.boundPage.equals(shell.currentPage(s.task)))) {
                        s.rejected=true;
                        handler.post(()->reject(s,"focus"));
                        return;
                    }
                    shell.start(s.startX,s.startY,s.side,s.width);
                    s.opened=true;
                }
                if(first && s.next!=null) {
                    shell.move(s.next.firstX,s.next.firstY,s.side,true);
                    if(x!=s.next.firstX || y!=s.next.firstY) shell.move(x,y,s.side,false);
                } else shell.move(x,y,s.side,first);
                if(!s.recorded) record(s);
                if(s.desktop!=null) {
                    s.desktop.post(MotionEvent.ACTION_MOVE,s.travel(x),y-s.startY);
                    return;
                }
                if(first && !s.recorded) {
                    Object token=shell.retryToken();
                    if(token!=null) {
                        link.empty++;
                        if(s.next==null) {
                            android.content.ComponentName focus=shell.currentPage(s.task);
                            if(s.boundPage.equals(focus)){
                                s.opening=shell.opening(s.task,focus,s.width,s.height);
                                recoverOnIdle(s,token,focus);
                            }
                        }
                        if(s.opening==null) retry(s,token,0);
                    }
                }
                if(first || selected!=s.sent) {
                    float before=shell.progress(x);
                    shell.setTriggerBack(selected);
                    float after=shell.progress(x);
                    if(!selected && s.sent && shell.prepared()) link.continuity++;
                    link.largestJump=Math.max(link.largestJump,Math.round(1000f*Math.abs(after-before)));
                    s.sent=selected;
                }
                float progress=shell.progress(x);
                if(s.opening!=null) {
                    if(s.recorded) s.opening.release(false);
                    else s.opening.move(progress);
                }
                link.peak=Math.max(link.peak,Math.round(1000f*progress));
            } catch(Throwable t) {link.failure("motion",t);}
        });
    }

    private void record(Drag s) throws Exception {
        link.actualType=shell.type();
        boolean prepared=shell.prepared();
        if(link.actualType>=0)shell.observed(s.task,s.boundPage,link.actualType,prepared);
        if (prepared) {
            link.prepared++;s.recorded=true;

        }
        else if(link.actualType!=-1) {
            if(link.actualType==1 && owner==s && shell.stockRoot(s.task)) {
                // WM classified this drag as HOME and did not prepare remote
                // targets. End the query without invoking a second system back.
                QuickstepLink.HomeInput desktop=link.quick.homeInput(s.downTime,s.side,s.width,s.height);
                if(desktop!=null){
                    try {shell.finish(s.x,s.y,s.side,false);}
                    catch(Exception failure){desktop.post(MotionEvent.ACTION_CANCEL,0,0);throw failure;}
                    s.desktop=desktop;
                }
            } else shell.ensureAppProgress();
            s.recorded=true;
        }
    }
    // A launch can last far beyond the short initial retries. Request a
    // genuine preview as soon as the transition ends, if the same drag,
    // tracker and focused activity still own the pointer.
    private void recoverOnIdle(Drag s,Object token,android.content.ComponentName focus) {
        if(focus==null) return;
        try {
            shell.whenIdle(()->handler.post(()->{
                if(owner!=s || disposed || !"none".equals(link.fault)) return;
                shell.executor.execute(()->{
                    try {
                        if(owner!=s || !s.opened || s.recorded || token!=shell.retryToken()
                                || !focus.equals(shell.currentPage(s.task)) || !shell.unlocked()) return;
                        if(s.opening!=null) s.opening.release(false);
                        if(!shell.retry(token)) return;
                        link.retries++;
                        record(s);
                        if(s.recorded) link.restored++;
                    } catch(Throwable ignored) {}
                });
            }));
        } catch(Throwable ignored) {}
    }
    private void retry(Drag s,Object token,int count) {
        handler.postDelayed(()->{
            if (owner!=s || disposed) return;
            shell.executor.execute(()->{
                try {
                    if (!s.opened || s.recorded || owner!=s || !shell.unlocked()
                            || !s.boundPage.equals(shell.currentPage(s.task)) || !shell.retry(token)) return;
                    link.retries++;
                    record(s);
                    if (s.recorded) link.restored++;
                    else if (count<3 && shell.retryToken()==token) retry(s,token,count+1);
                } catch(Throwable t) {link.failure("retry",t);}
            });
        },count==0?16:count==1?24:count==2?35:48);
    }
    private void end(Drag s,boolean commit) {
        if (owner!=s) {stale++;return;}
        owner=null;
        link.quick.disarm(s.downTime);
        trigger=false;
        long now=SystemClock.uptimeMillis();
        link.active=false;
        decision=commit?"commit":"cancel";
        if(pending==s) {
            if(s.next.release(commit) && commit) {
                early++;
                chain="lifted";
            } else {
                pending=null;
                lifted++;
                link.cancels++;
                chain="cancelled";
            }
            return;
        }
        finish(s,commit,now);
    }

    private void finish(Drag s,boolean commit,long now) {
        link.releaseTime=now;
        shell.executor.execute(()->{
            try {
                if(s.rejected) return;
                if(s.opened) {
                    s.opened=false;
                    boolean accept=commit && "none".equals(link.fault);
                    if(s.desktop!=null){
                        accept=accept && shell.unlocked() && !link.route.separate();
                        boolean sent=s.desktop.post(accept?MotionEvent.ACTION_UP:MotionEvent.ACTION_CANCEL,
                                s.travel(s.x),s.y-s.startY);
                        if(accept && sent) link.commits++; else link.cancels++;
                        return;
                    }
                    // A queued release must not fall back to a delayed, global
                    // KEYCODE_BACK if the destination has disappeared.
                    if(accept && ((s.next!=null && (shell.type()<0 || shell.eligibleTask()!=s.task))
                            || (s.deferred() || shell.type()<0) && (!shell.unlocked()
                            || !s.boundPage.equals(shell.currentPage(s.task))))) {
                        accept=false;
                        misses++;
                        chain="noTarget";
                    }
                    if(s.opening!=null) {
                        if(accept && s.opening.owns() && (!shell.unlocked()
                                || !s.opening.target.equals(shell.currentPage(s.task)))) accept=false;
                        s.opening.release(accept);
                    }
                    previous=shell.previous(s.task,now,accept);
                    shell.finish(s.x,s.y,s.side,accept);
                    if(accept) link.commits++; else link.cancels++;
                }
            } catch(Throwable t) {link.failure("finish",t);}
        });
    }
    private void cancel() {
        Drag s=owner;
        if (s==null) return;
        try { signal(s,MotionEvent.ACTION_CANCEL); }
        finally {end(s,false);}
    }
    @Override public void setTriggerBack(boolean selected) { if(owner!=null) trigger=selected; }
    @Override public void triggerBack() { setTriggerBack(true); }
    @Override public void cancelBack() { setTriggerBack(false); }
}
