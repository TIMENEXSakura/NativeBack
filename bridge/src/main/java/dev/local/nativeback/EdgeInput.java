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
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.KeyCharacterMap;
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
    private final SidebarGuard sidebar=new SidebarGuard();
    private int sidebarPasses,freeformClaims,freeformLost;
    private final BackPanelController panel;
    private final BallSampling tones;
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
    private volatile int homeEdges,overviewEdges,launchEdges,focusMisses;
    private volatile Drag owner,pending;
    private volatile FollowUp.Previous previous;
    private volatile int queued,attached,early,lifted,aborted,waitMs,retimed,misses;
    private volatile String chain="idle";
    private boolean trigger;
    private int panelSide=-1;
    private volatile int instantBack,instantDropped;
    private volatile int pullCancels,diagonalClaims,shadeClosed,controlClosed,overlayCancelled;
    private Method collapsePanels;
    private volatile int homeBack;
    private volatile int lockClaims,lockSent,lockDropped;
    private volatile String lockStatus="idle";
    private Method injectBack,displayBack;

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
        tones=new BallSampling(handler,l,panel::sceneLight);
        pilfer=InputManager.class.getMethod("pilferPointers",IBinder.class);
        getRoot=View.class.getMethod("getViewRootImpl");
        getToken=getRoot.getReturnType().getMethod("getInputToken");
        trusted=LayoutParams.class.getMethod("setTrustedOverlay");
        features=LayoutParams.class.getField("inputFeatures");
        slop=.75f*ViewConfiguration.get(stripContext).getScaledTouchSlop();
    }

    String report() {
        AospEdgeMonitor current=monitor;
        return "input="+status+" exclusions="+exclusions.ready()+" decision="+decision
                +" freeform="+freeformClaims+","+freeformLost+" sidebar="+sidebar.report()+" sidebarPasses="+sidebarPasses
                +(current==null?"":" "+current.report())
                +" statusTone="+StatusIconTone.ready()+" "+tones.report()
                +" launcherEdges="+homeEdges+","+overviewEdges+","+launchEdges+","+focusMisses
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
                +" homeBack="+homeBack+" overlays="+shadeClosed+","+controlClosed+","+overlayCancelled+" pullCancels="+pullCancels+" diagonalClaims="+diagonalClaims+" lockedEdge="+lockClaims+","+lockSent+","+lockDropped+","+lockStatus+" instantBack="+instantBack+","+instantDropped+" chain="+chain+" misses="+misses;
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
        sidebar.register();
        panel.setBackCallback(this);
        panel.prepare();
        panel.setDisplaySize(size);
        panel.setLayoutParams(layout(dp(105),dp(268),PANEL_TYPE,"BackPanel"));
        panelAdded=true;
        left=new Edge(0);
        right=new Edge(1);
        monitor=new AospEdgeMonitor();
        monitor.display(size.x,size.y,dp(21),dp(96),dp(29));
        dm.registerDisplayListener(this,handler);
        try {monitor.open(edge.getClass().getClassLoader(),this::inputEvent,this::discardQueue,this::monitorReady);}
        catch(Throwable unavailable){monitorReady(unavailable);}
    }
    private void monitorReady(Throwable unavailable) {
        if(disposed || link.quick.guard.paused() || !"none".equals(link.fault))return;
        try {
            if(unavailable==null){
                status="edge-swipe";
                try {lift=new NavigationInput(link,monitor,()->(long)stateFlags.invoke(sysUiState));}
                catch(Throwable error){link.route.fault("shelf",error);}
            }else{
                monitor.close();
                monitor=null;
                wm.addView(left,strip(0));
                wm.addView(right,strip(1));
                status="strips-"+unavailable.getClass().getSimpleName();
            }
            link.route.attach(lift);
            link.quick.inputInstalled();
        } catch(Throwable error){link.failure("wireInput",error);}
    }

    private void discardQueue(){
        if(disposed)return;
        try {
            if(lift!=null)lift.interruptInput();
            tones.stop();
            cancel();
            if(pending!=null)abandon(pending,"overload");
            if(stream!=null && stream.possible!=null){
                link.quick.disarm(stream.possible.downTime);
                stream.possible=null;
            }
            stream=null;
            previous=null;
            if(monitor!=null)monitor.batching(true);
            decision="inputOverflow";
        } catch(Throwable error){link.failure("resetInput",error);}
    }
    private void inputEvent(MotionEvent e) {
        if(disposed || monitor==null) return;
        try {
            int a=e.getActionMasked();
            if(lift!=null && lift.event(e,size.x,size.y,owner==null && pending==null && !blocked.get()))return;
            if(a==MotionEvent.ACTION_DOWN) {
                tones.stop();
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
            tones.stop();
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
            } else {
                monitor.display(size.x,size.y,dp(21),dp(96),dp(29));
                monitor.batching(true);
            }
        } catch(Throwable t) { link.failure("rotation",t); }
    }
    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {if(id==0) dispose();}

    void dispose() {
        if(disposed) return;
        disposed=true;
        // Relinquish the old channel. A new display inherits the user's preference.
        link.quick.inputStopped();
        tones.dispose();
        link.route.dispose();
        status="off";
        pending=null;
        previous=null;
        try { cancel(); } catch(Throwable ignored) {}
        try { dm.unregisterDisplayListener(this); } catch(Throwable ignored) {}
        exclusions.close();
        sidebar.close();
        if(monitor!=null) monitor.close();
        for (View v:new View[]{left,right}) {
            try { if (v!=null && v.getParent()!=null) wm.removeViewImmediate(v); }
            catch(Throwable ignored) {}
        }
        try { if(panelAdded) panel.onDestroy(); } catch(Throwable ignored) {}
    }

    private boolean inputAllowed(float x,float y) throws Exception {
        return inputAllowed(x,y,false);
    }
    private boolean inputAllowed(float x,float y,boolean locked) throws Exception {
        if (!exclusions.allows((int)x,(int)y)) {decision="excluded";return false;}
        if (!allowed.getBoolean(edge) || quickstep.getBoolean(edge) || blocked.get()) {
            decision="disabled";return false;
        }
        long state=(long)stateFlags.invoke(sysUiState);
        if(locked){
            if(!GestureRules.lockEdgeFlags(state)){decision="lockFlags";lockStatus="flags"+state;return false;}
            return true;
        }
        long flags=GestureRules.edgeFlags(state,size.x,size.y,shell.force);
        if ((boolean)disabled.invoke(null,flags,false) || (state & (1L|4L|64L|2048L))!=0) {
            if(size.x>size.y) wideBlocked++;
            decision="sysui";return false;
        }
        if(state!=flags) wideHidden++;
        return true;
    }

    private int expandedPanel() throws Exception {
        return GestureRules.expandedPanel((long)stateFlags.invoke(sysUiState));
    }
    private boolean dismissPanel(Drag s){
        try {
            if(disposed || !shell.force || s.width!=size.x || s.height!=size.y
                    || s.locked!=shell.keyguardLocked() || expandedPanel()!=s.overlay)return false;
            Object bar=shell.context.getSystemService("statusbar");
            if(bar==null)return false;
            if(collapsePanels==null)collapsePanels=bar.getClass().getMethod("collapsePanels");
            collapsePanels.invoke(bar);
            return true;
        }catch(Exception unavailable){return false;}
    }

    private Drag candidate(int side,MotionEvent event) throws Exception {
        if(owner!=null || pending!=null)return null;
        boolean locked=shell.keyguardLocked();
        int expanded=expandedPanel();
        if(expanded!=0 && shell.enabled() && shell.force){
            // The foreground panel owns this stream. Never inject a Back into
            // whatever app happens to be under the shade.
            Drag s=new Drag(++seq,side,size.x,size.y,event,false);
            s.overlay=expanded;s.locked=locked;
            decision="panelArmed";
            return s;
        }
        if(!inputAllowed(event.getRawX(),event.getRawY(),locked)){
            if(locked && !"lockFlags".equals(decision))lockStatus=decision;
            return null;
        }
        if(locked){
            Shell.Focus target=shell.lockFocus();
            if(target==null){decision=lockStatus="noLockApp";return null;}
            Drag s=new Drag(++seq,side,size.x,size.y,event,false);
            s.locked=true;
            s.task=s.originalTask=target.task();
            s.startPage=s.boundPage=target.page();
            decision=lockStatus="armed";
            return s;
        }
        Shell.Focus focus=shell.eligibleFocus();
        // At launcher departure DOWN may still name Home or have no foreground
        // for a frame. Own the edge immediately, bind the destination only on
        // the first inward MOVE. No callback, pointer claim or back on a tap.
        boolean gap=focus==null && shell.force && !link.route.separate() && "noTop".equals(shell.reason);
        if(focus==null && !gap){decision=shell.reason;return null;}
        boolean confirm=gap || focus.surface()!=LauncherSurface.APP;
        Drag s=new Drag(++seq,side,size.x,size.y,event,confirm);
        if(confirm){decision="awaitFocus";return s;}
        return bind(s,focus)?s:null;
    }
    private boolean bind(Drag s,Shell.Focus focus) throws Exception {
        long task=s.originalTask=focus.task();
        s.freeform=focus.freeform();
        if(focus.surface()==LauncherSurface.HOME){
            // Folders and global search may share Home's activity. Drive the
            // normal edge indicator but do not request an app preview here.
            s.workspace=true;
            s.task=task;
            s.startPage=s.boundPage=focus.page();
            return true;
        }
        FollowUp next=null;
        if(!shell.idle()) {
            FollowUp.Previous last=previous;
            if(s.freeform || s.confirmFocus || last==null || !last.accepts(task,s.downTime) || !shell.finishing(last.tracker)) {
                busy++;
                if(!shell.force){decision="busy";return false;}
                // Keep the new panel gesture, never reuse the previous callback.
                last=FollowUp.Previous.waiting(task,s.downTime);defers++;
            }
            next=new FollowUp(last,s.downTime);
            task=last.destination;
        }
        decision=next==null?"armed":"next";
        s.task=task;
        s.startPage=s.boundPage=focus.page();
        s.next=next;
        return true;
    }

    private static final class Drag {
        final int id,side,width,height;
        final float startX,startY;
        final long downTime;
        final boolean confirmFocus;
        boolean freeform,locked,workspace;
        int overlay;
        long task,originalTask;
        FollowUp next;
        android.content.ComponentName startPage,boundPage;
        boolean deferred(){return next!=null && next.previous.waitForIdle;}
        OpeningSwipe.Drive opening;
        volatile QuickstepLink.HomeInput desktop;
        final Pullback pull=new Pullback();
        float travel(float at){return side==0?at-startX:startX-at;}
        boolean sped;
        volatile boolean rejected;
        float x,y;
        boolean opened,sent,recorded;
        Drag(int id,int side,int width,int height,MotionEvent event,boolean confirmFocus) {
            this.confirmFocus=confirmFocus;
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
            try { process(e); }
            finally { if(possible==null) tones.stop(); }
        }
        private void process(MotionEvent e) throws Exception {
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
                // Decide once at DOWN. A drag into or out of the handle keeps its owner.
                if(sidebar.contains((int)e.getRawX(),(int)e.getRawY())) {
                    sidebarPasses++;
                    decision="sidebar";
                    link.quick.pass(side,e.getDownTime());
                    return;
                }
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
                GestureStyle appearance=VisualOptions.active;
                tones.stop();
                panel.configure(appearance);
                panel.refresh();
                if(appearance.automatic()){
                    // No Binder read on the touch thread. Apply the currently
                    // displayed icon contrast while waiting for regional luma.
                    Boolean hint=StatusIconTone.bright();
                    if(hint!=null) panel.sceneLight(hint);
                    tones.begin(e.getDownTime(),size.x,size.y,hint);
                }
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
                if(s.confirmFocus){
                    Shell.Focus focus=shell.eligibleFocus();
                    if(focus==null && shell.force && "noTop".equals(shell.reason)
                            && e.getEventTime()-s.downTime<100) return;
                    if(focus==null || !LauncherSurface.canConfirm(shell.force,link.route.separate(),focus.task())
                            || !inputAllowed(s.startX,s.startY) || !bind(s,focus)){
                        focusMisses++;decision="focusLost";
                        link.quick.disarm(s.downTime);possible=null;return;
                    }
                    if(focus.surface()==LauncherSurface.HOME) homeEdges++;
                    else if(focus.surface()==LauncherSurface.OVERVIEW) overviewEdges++;
                    else launchEdges++;
                }
                if(s.overlay!=0 && (expandedPanel()!=s.overlay || shell.keyguardLocked()!=s.locked)){
                    decision="panelChanged";
                    link.quick.disarm(s.downTime);possible=null;return;
                }
                if(s.overlay==0 && s.locked && !sameLockApp(s)){
                    lockStatus=decision="lockChanged";
                    link.quick.disarm(s.downTime);possible=null;return;
                }
                if(s.freeform && !shell.sameFreeform(s.task,s.boundPage)) {
                    freeformLost++;decision="freeformLost";
                    link.quick.disarm(s.downTime);possible=null;return;
                }
                if(monitor!=null){
                    if(!monitor.claim(e)){
                        link.quick.disarm(s.downTime);possible=null;decision="superseded";return;
                    }
                } else {
                    IBinder token=(IBinder)getToken.invoke(getRoot.invoke(this));
                    if (token==null) {link.quick.disarm(s.downTime);possible=null;decision="noToken";return;}
                    pilfer.invoke(im,token);
                }
                link.quick.observed(s.downTime,e.getEventTime(),true);
                claims++;
                if(y-s.startY>s.travel(x))diagonalClaims++;
                if(s.locked && s.overlay==0){lockClaims++;lockStatus="tracking";}
                if(s.freeform)freeformClaims++;
                start(s);
            }
            float offset=x-e.getX();
            for(int i=0;i<e.getHistorySize();i++)
                s.pull.sample(s.travel(e.getHistoricalX(i)+offset),e.getHistoricalEventTime(i),slop);
            if (action==MotionEvent.ACTION_MOVE) {
                s.pull.sample(s.travel(x),e.getEventTime(),slop);
                move(s,e,x,y);
            } else if (action==MotionEvent.ACTION_UP) {
                possible=null;
                s.x=x;s.y=y;
                if(s.pull.cancel(s.travel(x),e.getEventTime(),slop)){
                    pullCancels++;
                    panel.retractGesture();
                    end(s,false);
                }else{
                    forward(e);
                    end(s,trigger);
                }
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
        // Only a physical terminal, replacement contact, display/session
        // invalidation or teardown may close an owned gesture. No hold timer.
    }

    private void move(Drag s,MotionEvent event,float x,float y) {
        s.x=x;s.y=y;
        forward(event);
        boolean selected=trigger;
        link.moves++;
        if(s.locked || s.workspace || s.overlay!=0)return;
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
                handler.postDelayed(()->transfer(s),now-s.downTime>850 ? 80 : 9);
                return;
            }
            Shell.Focus focus=shell.eligibleFocus();
            if(!inputAllowed(s.startX,s.startY) || focus==null || focus.freeform()!=s.freeform ||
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
        tones.stop();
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
                    if((s.freeform && !shell.sameFreeform(s.task,s.boundPage))
                            || (s.next!=null && (!shell.idle() || shell.eligibleTask()!=s.task))
                            || (s.next!=null || s.confirmFocus) && !s.boundPage.equals(shell.currentPage(s.task))) {
                        s.rejected=true;
                        handler.post(()->reject(s,"focus"));
                        return;
                    }
                    shell.start(s.startX,s.startY,s.side,s.width,s.freeform);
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
                        if(s.next==null && !s.freeform) {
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
        if(!s.freeform && link.actualType>=0)shell.observed(s.task,s.boundPage,link.actualType,prepared);
        if (prepared) {
            link.prepared++;s.recorded=true;

        }
        else if(link.actualType!=-1) {
            if(!s.freeform && link.actualType==1 && owner==s && shell.stockRoot(s.task)) {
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
                            || (s.freeform ? !shell.sameFreeform(s.task,s.boundPage)
                                    : !s.boundPage.equals(shell.currentPage(s.task))) || !shell.retry(token)) return;
                    link.retries++;
                    record(s);
                    if (s.recorded) link.restored++;
                    else if (count<3 && shell.retryToken()==token) retry(s,token,count+1);
                } catch(Throwable t) {link.failure("retry",t);}
            });
        },count==0?16:count==1?24:count==2?35:48);
    }
    private boolean sameLockApp(Drag s) throws Exception {
        Shell.Focus f=shell.lockFocus();
        return f!=null && s.task==f.task() && s.boundPage.equals(f.page())
                && inputAllowed(s.startX,s.startY,true);
    }

    private boolean immediateBack(Drag s) {
        try {
            if(disposed || s.opened || s.rejected || !"none".equals(link.fault)
                    || s.width!=size.x || s.height!=size.y)return false;
            if(s.locked){
                if(!sameLockApp(s))return false;
            } else {
                if(!inputAllowed(s.startX,s.startY) || expandedPanel()!=0)return false;
                Shell.Focus focus=shell.eligibleFocus();
                if(focus==null || (s.workspace && focus.surface()!=LauncherSurface.HOME)
                        || !GestureRules.sameReleaseTarget(s.originalTask,s.task,focus.task(),
                        s.startPage.equals(focus.page()),s.freeform==focus.freeform(),shell.force))return false;
            }
            if(injectBack==null || displayBack==null){
                injectBack=InputManager.class.getMethod("injectInputEvent",InputEvent.class,int.class);
                displayBack=KeyEvent.class.getMethod("setDisplayId",int.class);
            }
            long t=SystemClock.uptimeMillis();
            KeyEvent down=new KeyEvent(t,t,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,0,0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_FROM_SYSTEM|KeyEvent.FLAG_VIRTUAL_HARD_KEY,
                    InputDevice.SOURCE_KEYBOARD);
            displayBack.invoke(down,Display.DEFAULT_DISPLAY);
            KeyEvent up=KeyEvent.changeAction(down,KeyEvent.ACTION_UP);
            if(!(boolean)injectBack.invoke(im,down,0))return false;
            return (boolean)injectBack.invoke(im,up,0);
        } catch(ReflectiveOperationException | RuntimeException e){
            android.util.Log.w("NativeBack","Immediate back unavailable",e);
            return false;
        } catch(Exception unavailable){return false;}
    }

    private void end(Drag s,boolean commit) {
        if (owner!=s) {stale++;return;}
        tones.stop();
        owner=null;
        link.quick.disarm(s.downTime);
        trigger=false;
        long now=SystemClock.uptimeMillis();
        link.active=false;
        decision=commit?"commit":"cancel";
        if(s.workspace){
            if(commit && immediateBack(s)){homeBack++;link.commits++;decision="homeBack";}
            else {link.cancels++;decision="homePass";}
            return;
        }
        if(s.overlay!=0){
            if(commit && dismissPanel(s)){
                if(s.overlay==GestureRules.CONTROLS)controlClosed++;else shadeClosed++;
                link.commits++;decision="panelClosed";
            }else{overlayCancelled++;link.cancels++;decision="panelCancel";}
            return;
        }
        if(s.locked){
            if(commit && immediateBack(s)){lockSent++;link.commits++;lockStatus="sent";}
            else {lockDropped++;link.cancels++;lockStatus=commit?"changed":"cancel";}
            return;
        }
        if(pending==s) {
            if(s.next.release(commit,now) && commit) {
                // No Shell session has been opened for this contact. Detach it
                // before sending BACK so runOnIdle cannot replay the release.
                if(shell.force){
                    pending=null;
                    if(immediateBack(s)){instantBack++;link.commits++;chain="instant";}
                    else {instantDropped++;link.cancels++;chain="instantSkipped";}
                    return;
                }
                handler.postAtTime(()->{
                    if(pending==s && s.next.released) abandon(s,"releasedTargetGone");
                },now+FollowUp.MAX_AGE);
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
                    if(accept && s.freeform && !shell.sameFreeform(s.task,s.boundPage)) {
                        accept=false;freeformLost++;chain="freeformLost";
                    }
                    if(accept && ((s.next!=null && (shell.type()<0 || shell.eligibleTask()!=s.task))
                            || (s.confirmFocus || s.deferred() || shell.type()<0) && (!shell.unlocked()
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
                    previous=s.freeform?null:shell.previous(s.task,now,accept);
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
