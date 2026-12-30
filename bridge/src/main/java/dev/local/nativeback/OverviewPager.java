/*
 * Copyright (C) 2017 The Android Open Source Project
 * Copyright (C) 2025 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0. See META-INF/NativeBack-Apache-2.0.txt.
 * Modified for NativeBack. Phone port of Launcher3 RecentsView/TaskView behavior.
 * Uses Android views and an in-process host in place of the Launcher3 activity.
 */
package dev.local.nativeback;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import java.util.ArrayList;
import java.util.List;

final class OverviewPager extends FrameLayout {
    interface Host {
        void thumbnail(Card card,int key);
        void onDrawn();
        void select(RecentCatalog.Item item);
        void info(RecentCatalog.Item item);
        void remove(List<RecentCatalog.Item> items);
        void lost(OverviewPager view);
        void back();
        void home();
    }
    private final Host host;
    private final Context c;
    private final float density,slop,dir;
    private final int maxSpeed,ink,pill,muted;
    private final int[] palette=new int[3];
    private final ArrayList<Card> cards=new ArrayList<>();
    private final LinearLayout actions;
    private final TextView info,clear;
    private TextView hint;
    private final FrameLayout layer;
    private final Paint ring=new Paint(Paint.ANTI_ALIAS_FLAG);
    private OverviewLayout box;
    private Insets safe=Insets.NONE;
    private float position,start,dx,dy,x0,y0;
    private int page,origin,mode;
    private boolean confirming,closed,removing,edge,bottom,child,threshold,loaded;
    private Card grabbed;
    private VelocityTracker tracker;
    private ValueAnimator snap;
    private SpringAnimation bounce;
    private static final int WAIT=0, PAGE=1, UP=2, BACK=3, HOME=4, SKIP=5;
    private static final DecelerateInterpolator DECEL=new DecelerateInterpolator(2.5f);
    private static final PathInterpolator EMPHASIS=new PathInterpolator(.2f,0f,0f,1f);
    String status(){
        return (page+1)+","+cards.size()+","+getWidth()+","+getHeight()+","+
                (box==null?"0,0":box.width+","+box.height)+","+(confirming?1:0);
    }
    private int dp(int n){return Math.round(n*density);}
    private GradientDrawable rounded(int color,int n){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(n));return bg;
    }
    private TextView text(String s,int size,int color){
        TextView t=new TextView(c);
        t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    private TextView action(String label,int icon){
        TextView t=text(label,14,ink);
        t.setFocusable(true);t.setBackground(rounded(pill,28));
        t.setPadding(dp(8),0,dp(8),0);
        t.setFilterTouchesWhenObscured(true);
        t.setContentDescription(label);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1f);
        if(icon!=0)p.setMarginStart(dp(16));
        actions.addView(t,p);
        return t;
    }
    OverviewPager(Context context,Host host){
        super(context);this.host=host;c=context;
        density=c.getResources().getDisplayMetrics().density;
        dir=c.getResources().getConfiguration().getLayoutDirection()==LAYOUT_DIRECTION_RTL?-1:1;
        slop=ViewConfiguration.get(c).getScaledTouchSlop();
        maxSpeed=ViewConfiguration.get(c).getScaledMaximumFlingVelocity();
        boolean dark=(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        ink=c.getColor(dark?android.R.color.system_neutral1_50:android.R.color.system_neutral1_900);
        pill=c.getColor(dark?android.R.color.system_accent2_700:android.R.color.system_accent2_100);
        muted=c.getColor(dark?android.R.color.system_neutral1_800:android.R.color.system_neutral1_50);
        palette[0]=c.getColor(dark?android.R.color.system_accent1_700:android.R.color.system_accent1_200);
        palette[1]=c.getColor(dark?android.R.color.system_accent2_700:android.R.color.system_accent2_200);
        palette[2]=c.getColor(dark?android.R.color.system_accent3_700:android.R.color.system_accent3_200);
        int base=c.getColor(dark?android.R.color.system_neutral1_900:android.R.color.system_neutral1_100);
        setBackgroundColor((base&0xffffff)|0xd8000000);
        setFocusableInTouchMode(true);setFocusable(true);
        setAccessibilityPaneTitle("最近任务");
        setFilterTouchesWhenObscured(true);
        setClipChildren(true);
        ring.setColor(ink);ring.setStyle(Paint.Style.STROKE);ring.setStrokeWidth(dp(2));
        layer=new FrameLayout(c);layer.setClipChildren(false);
        addView(layer,new LayoutParams(-1,-1));
        actions=new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        info=action("应用信息",0);
        clear=action("全部清除",1);
        info.setOnClickListener(v->{
            if(confirming){cancelConfirmation();return;}
            if(!cards.isEmpty() && !removing)host.info(cards.get(page).item);
        });
        clear.setOnClickListener(v->{
            if(removing || cards.isEmpty())return;
            if(!confirming){
                confirming=true;
                info.setText("取消");info.setContentDescription("取消");
                clear.setText("确认清除");clear.setContentDescription("确认清除");
                hint.setText("清除列表中未锁定的任务？");hint.setVisibility(VISIBLE);
                hint.announceForAccessibility(hint.getText());
                return;
            }
            cancelConfirmation();
            List<RecentCatalog.Item> chosen=new ArrayList<>();
            for(Card card:cards)if(!card.item.pinned && !card.item.privateTask)chosen.add(card.item);
            if(chosen.isEmpty()){message("已保留锁定或受保护的任务");return;}
            removing=true;host.remove(chosen);
        });
        addView(actions,new LayoutParams(0,0));actions.setVisibility(INVISIBLE);
        hint=text("",15,ink);hint.setBackground(rounded(muted,25));hint.setPadding(dp(14),0,dp(14),0);
        hint.setVisibility(INVISIBLE);
        addView(hint,new LayoutParams(0,0));
        setOnApplyWindowInsetsListener((v,i)->{
            safe=i.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            requestLayout();return i;
        });
        postDelayed(()->{if(!loaded && !closed)host.lost(this);},2500);
    }
    private final Runnable unhint=()->{
        if(!confirming && !cards.isEmpty())hint.setVisibility(INVISIBLE);
    };
    private void message(String s){
        removeCallbacks(unhint);hint.setText(s);hint.setVisibility(VISIBLE);
        hint.announceForAccessibility(s);postDelayed(unhint,1550);
    }
    boolean cancelConfirmation(){
        if(!confirming)return false;
        confirming=false;hint.setVisibility(INVISIBLE);
        info.setText("应用信息");info.setContentDescription("应用信息");
        clear.setText("全部清除");clear.setContentDescription("全部清除");return true;
    }
    private final class Cover extends ImageView {
        boolean pending;
        Cover(){super(OverviewPager.this.c);setScaleType(ScaleType.CENTER_CROP);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            if(pending && getDrawable()!=null && getImageAlpha()!=0 && getAlpha()>.9f){
                pending=false;host.onDrawn();
            }
        }
    }
    final class Card extends FrameLayout {
        final RecentCatalog.Item item;
        final FrameLayout frame;
        final ImageView placeholder;
        final Cover cover;
        final LinearLayout chip;
        volatile int request;
        boolean requested;
        Card(RecentCatalog.Item task){
            super(OverviewPager.this.c);item=task;
            setFocusable(true);setClipChildren(false);
            String desc=task.name.toString()+(task.pinned?"，已锁定":"");
            setContentDescription(desc);
            setOnClickListener(v->{if(!removing && !confirming)host.select(task);});
            chip=new LinearLayout(c);chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(rounded(muted,24));chip.setPadding(dp(4),0,dp(12),0);
            ImageView icon=new ImageView(c);icon.setImageDrawable(task.icon);
            chip.addView(icon,new LinearLayout.LayoutParams(dp(28),dp(28)));
            TextView title=text(task.name.toString(),14,ink);
            title.setPadding(dp(7),0,0,0);title.setMaxWidth(dp(100));
            chip.addView(title,new LinearLayout.LayoutParams(-2,-1));
            if(task.pinned){
                View lock=new View(c){
                    @Override protected void onDraw(Canvas canvas){
                        float w=getWidth(),h=getHeight();
                        canvas.drawRoundRect(.28f*w,.43f*h,.91f*w,.81f*h,dp(2),dp(2),ring);
                        canvas.drawArc(.40f*w,.16f*h,.79f*w,.65f*h,180,180,false,ring);
                    }
                };
                chip.addView(lock,new LinearLayout.LayoutParams(dp(17),dp(18)));
            }
            chip.setContentDescription(desc+"，应用信息");
            chip.setOnClickListener(v->{if(!confirming && !removing)host.info(task);});
            addView(chip,new LayoutParams(-2,dp(36),Gravity.TOP|Gravity.CENTER_HORIZONTAL));
            frame=new FrameLayout(c);
            frame.setBackground(rounded(palette[Math.floorMod(task.pkg.hashCode(),palette.length)],26));
            frame.setClipToOutline(true);
            frame.setElevation(dp(3));
            placeholder=new ImageView(c);
            var state=task.icon.getConstantState();
            placeholder.setImageDrawable(state==null?task.icon:state.newDrawable());
            frame.addView(placeholder,new LayoutParams(dp(52),dp(52),Gravity.CENTER));
            cover=new Cover();frame.addView(cover,new LayoutParams(-1,-1));
            addView(frame,new LayoutParams(-1,-1,Gravity.BOTTOM));
        }
        void fit(){
            LayoutParams p=(LayoutParams)getLayoutParams();
            p.width=box.width;p.height=box.height+box.head;
            p.leftMargin=box.left;p.topMargin=box.top;
            LayoutParams chipBox=(LayoutParams)chip.getLayoutParams();
            chipBox.topMargin=Math.max(0,(box.head-dp(36))/3);
            ((LayoutParams)frame.getLayoutParams()).height=box.height;
        }
        void load(){
            if(requested || closed)return;
            requested=true;host.thumbnail(this,++request);
        }
        void image(Bitmap b){
            if(!requested || b==null || b.isRecycled() || closed)return;
            cover.setImageAlpha(255);cover.setAlpha(0f);
            cover.pending=true;cover.setImageBitmap(b);
            int key=request;
            cover.animate().alpha(1f).setDuration(105).withEndAction(()->{
                if(request==key && !closed && requested){
                    placeholder.setVisibility(INVISIBLE);cover.invalidate();
                }
            }).start();
        }
        void drop(){
            if(!requested)return;
            requested=false;request++;
            cover.animate().cancel();cover.pending=false;
            cover.setImageDrawable(null);cover.setAlpha(1f);placeholder.setVisibility(VISIBLE);
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node){
            super.onInitializeAccessibilityNodeInfo(node);
            if(!item.pinned && !item.privateTask)
                node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
        }
        @Override public boolean performAccessibilityAction(int action,android.os.Bundle bundle){
            if(action==AccessibilityNodeInfo.ACTION_DISMISS && !item.pinned && !item.privateTask && !removing){
                swipeOut(this,0);return true;
            }
            return super.performAccessibilityAction(action,bundle);
        }
    }
    @Override protected void onMeasure(int ws,int hs){
        int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
        if(w>0 && h>0){
            box=new OverviewLayout(w,h,density,safe.left,safe.top,safe.right,safe.bottom);
            LayoutParams a=(LayoutParams)actions.getLayoutParams();
            a.width=Math.min(dp(288),Math.max(dp(110),w-safe.left-safe.right-dp(32)));
            a.height=box.actionHeight;
            a.leftMargin=box.center-a.width/2;a.topMargin=box.actions;
            LayoutParams b=(LayoutParams)hint.getLayoutParams();
            b.width=Math.min(dp(292),a.width);b.height=dp(48);
            b.leftMargin=box.center-b.width/2;
            b.topMargin=cards.isEmpty()?(h-b.height)/2:box.top+box.head+(box.height-b.height)/2;
            for(Card card:cards)card.fit();
        }
        super.onMeasure(ws,hs);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);align();
    }
    void bind(List<RecentCatalog.Item> tasks,int source){
        if(closed || loaded)return;
        loaded=true;
        if(tasks.isEmpty()){
            hint.setText("暂无最近任务");hint.setVisibility(VISIBLE);return;
        }
        int i=0;
        for(var item:tasks){
            if(item.id==source)page=i;
            Card card=new Card(item);
            cards.add(card);
            layer.addView(card,new LayoutParams(0,0,Gravity.TOP|Gravity.LEFT));
            i++;
        }
        position=page;
        actions.setVisibility(VISIBLE);
        align();
        cards.get(page).load();
        requestLayout();
        layer.setScaleX(1.055f);layer.setScaleY(1.055f);layer.setAlpha(0f);
        layer.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(EMPHASIS).setDuration(240).start();
        actions.setTranslationY(dp(14));actions.setAlpha(0f);
        actions.animate().alpha(1f).translationY(0).setInterpolator(EMPHASIS).setDuration(220).start();
    }
    private void align(){
        if(box==null || cards.isEmpty() || closed)return;
        Card first=cards.get(OverviewMotion.bound(Math.round(position),cards.size()));
        first.load();
        for(int i=0;i<cards.size();i++){
            Card v=cards.get(i);
            float d=position-i;
            float x=d*dir*box.step;
            v.setTranslationX(x);
            boolean shown=Math.abs(x)<(getWidth()+box.width)*.5f+1;
            if(shown || Math.abs(d)<1.55f){
                v.setVisibility(VISIBLE);
                v.load();
                v.setImportantForAccessibility(shown?IMPORTANT_FOR_ACCESSIBILITY_YES:
                        IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }else{
                v.setVisibility(INVISIBLE);
                v.drop();
            }
        }
    }
    private void stopSnap(){
        if(snap!=null){snap.cancel();snap=null;}
    }
    private void settle(int target,float velocity){
        if(cards.isEmpty() || box==null)return;
        stopSnap();
        page=OverviewMotion.bound(target,cards.size());
        float remaining=page-position;
        if(Math.abs(remaining)<.002f){position=page;align();return;}
        snap=ValueAnimator.ofFloat(position,page);
        snap.setDuration(OverviewMotion.snapDuration(remaining*box.step,getWidth(),velocity,density));
        snap.setInterpolator(DECEL);
        snap.addUpdateListener(a->{position=(float)a.getAnimatedValue();align();});
        snap.start();
    }
    private void restore(Card card,float speed){
        if(card==null || closed)return;
        if(bounce!=null)bounce.cancel();
        card.animate().cancel();card.animate().alpha(1f).setDuration(110).start();
        // Launcher3 res/values/config.xml dismiss_task_trans_y_{damping_ratio,stiffness}
        bounce=new SpringAnimation(card,DynamicAnimation.TRANSLATION_Y);
        bounce.setSpring(new SpringForce(0f).setDampingRatio(.73f).setStiffness(800f));
        bounce.setStartVelocity(Math.max(-dp(1500),Math.min(dp(1500),speed)));
        bounce.start();
    }
    private void swipeOut(Card card,float speed){
        if(removing || closed || !cards.contains(card))return;
        if(card.item.pinned || card.item.privateTask){
            message("已保留锁定或受保护的任务");restore(card,0);return;
        }
        removing=true;
        int left=Math.max(0,card.getBottom()+(int)card.getTranslationY());
        int ms=Math.max(110,Math.min(270,Math.round(1000f*left/Math.max(dp(1500),Math.abs(speed)))));
        card.animate().translationY(-card.getBottom()-dp(10)).alpha(0f)
                .setDuration(ms).setInterpolator(EMPHASIS).withEndAction(()->{
                    if(!closed && removing)host.remove(List.of(card.item));
                }).start();
    }
    void removed(List<RecentCatalog.Item> removed){
        if(closed)return;
        removing=false;
        if(removed.isEmpty()){
            for(Card card:cards)if(card.getTranslationY()!=0)restore(card,0);
            message("任务已锁定或当前无法移除");return;
        }
        ArrayList<Card> old=new ArrayList<>(cards);
        Card focus=cards.get(page);
        for(Card card:old)if(removed.contains(card.item)){
            card.drop();layer.removeView(card);cards.remove(card);
        }
        if(cards.isEmpty())return;
        int selected=cards.indexOf(focus);
        page=selected<0?OverviewMotion.bound(page,cards.size()):selected;
        if(removed.size()==1 && selected<0 && old.indexOf(focus)<cards.size()){
            position=page-1f;
            settle(page,0);
        }else if(removed.size()==1 && selected<0){
            position=page+1f;settle(page,0);
        }else{position=page;align();}
        requestLayout();
    }
    private Card hit(float x,float y){
        if(box==null || y<box.top || y>box.top+box.head+box.height)return null;
        for(Card v:cards)if(v.getVisibility()==VISIBLE && x>=v.getX() && x<v.getX()+v.getWidth())return v;
        return null;
    }
    private void finishTouch(){
        if(tracker!=null)tracker.recycle();
        tracker=null;grabbed=null;mode=WAIT;threshold=false;
    }
    private void abortTouch(){
        if(mode==UP)restore(grabbed,0);
        if(mode==PAGE)settle(origin,0);
        finishTouch();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(closed)return true;
        int a=e.getActionMasked();
        if((e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0){
            abortTouch();return true;
        }
        if(a==MotionEvent.ACTION_DOWN){
            abortTouch();
            x0=e.getX();y0=e.getY();dx=dy=0;
            child=actions.getVisibility()==VISIBLE && y0>=actions.getY() && y0<=actions.getY()+actions.getHeight()
                    && x0>=actions.getX() && x0<=actions.getX()+actions.getWidth();
        }
        if(child)return super.dispatchTouchEvent(e);
        if(removing || box==null)return true;
        if(a==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1){
            abortTouch();return true;
        }
        if(a==MotionEvent.ACTION_DOWN){
            if(cancelConfirmation())return true;
            stopSnap();
            page=origin=OverviewMotion.bound(Math.round(position),cards.size());start=position;
            grabbed=hit(x0,y0);
            bottom=y0>getHeight()-dp(30);
            edge=x0<dp(21) || x0>getWidth()-dp(21);
            tracker=VelocityTracker.obtain();
        }
        if(tracker==null)return true;
        tracker.addMovement(e);
        dx=(e.getX()-x0)*dir;dy=e.getY()-y0;
        if(mode==WAIT && Math.max(Math.abs(dx),Math.abs(dy))>slop){
            if(bottom)mode=HOME;
            else if(Math.abs(dx)>Math.abs(dy)){
                mode=edge && (x0<getWidth()*.5f?dx*dir>0:dx*dir<0)?BACK:PAGE;
            }else if(grabbed!=null)mode=UP;
            else mode=SKIP;
            if(mode==UP && bounce!=null)bounce.cancel();
        }
        if(mode==PAGE && !cards.isEmpty()){
            position=box.position(origin,(start-origin)*box.step+dx,cards.size());
            align();
        }else if(mode==UP && grabbed!=null){
            float y=dy<=0?dy:OverviewMotion.damp(dy,box.height);
            grabbed.setTranslationY(y);
            grabbed.setAlpha(Math.max(.15f,1f+Math.min(y,0f)/box.height*.85f));
            boolean now=-y>=box.height*.5f;
            if(now!=threshold){threshold=now;performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);}
        }
        if(a==MotionEvent.ACTION_UP){
            tracker.computeCurrentVelocity(1000,maxSpeed);
            float vx=tracker.getXVelocity()*dir,vy=tracker.getYVelocity();
            Card card=grabbed;
            int last=mode;
            finishTouch();
            if(last==PAGE){
                int target=OverviewMotion.target(origin,cards.size(),dx,vx,box.width,density);
                settle(target,vx);
            }else if(last==UP && card!=null){
                if(OverviewMotion.dismiss(-dy,-vy,box.height,density))swipeOut(card,vy);
                else if(dy>box.height*.32f && vy>=0)host.select(card.item);
                else restore(card,vy);
            }else if(last==HOME){
                if(-dy>dp(30))host.home();
            }else if(last==BACK){
                if(Math.abs(dx)>dp(30))host.back();
            }else if(last==WAIT && loaded){
                if(card==null)host.home();
                else if(y0>=box.top+box.head)card.performClick();
                else if(x0>=card.getX()+card.chip.getLeft() && x0<card.getX()+card.chip.getRight())
                    card.chip.performClick();
                else settle(page,0);
            }else settle(page,0);
        }
        return true;
    }
    void openFocused(){
        if(!closed && !removing && !cards.isEmpty())host.select(cards.get(page).item);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int key=event.getKeyCode();
        boolean up=event.getAction()==KeyEvent.ACTION_UP;
        if(key==KeyEvent.KEYCODE_BACK || key==KeyEvent.KEYCODE_ESCAPE){
            if(up)host.back();return true;
        }
        if(!cards.isEmpty() && !confirming && !removing){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_TAB){
                if(up){
                    int jump=key==KeyEvent.KEYCODE_TAB?(event.isShiftPressed()?-1:1):
                            (key==KeyEvent.KEYCODE_DPAD_LEFT?1:-1)*(int)dir;
                    settle(page+jump,0);
                }
                return true;
            }
            if(key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_DPAD_CENTER){
                if(up)openFocused();return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)post(()->{if(!closed && !hasWindowFocus())host.lost(this);});
    }
    void release(){
        closed=true;stopSnap();finishTouch();
        if(bounce!=null)bounce.cancel();
        removeCallbacks(unhint);
        for(Card v:cards){v.animate().cancel();v.drop();}
        actions.animate().cancel();layer.animate().cancel();cards.clear();
    }
}
