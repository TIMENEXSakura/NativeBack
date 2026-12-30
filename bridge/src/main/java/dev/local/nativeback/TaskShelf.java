package dev.local.nativeback;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Short-lived SystemUI overview. This window cannot launch at boot or
 * appear above keyguard. Tasks are selected from the system list only. */
final class TaskShelf {
    private static final int MATCH=ViewGroup.LayoutParams.MATCH_PARENT,WRAP=ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int TYPE=2024;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Executor worker=Executors.newSingleThreadExecutor(job->new Thread(()->{
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);job.run();
    },"NativeBackTasks"));
    private final Shell shell;
    private final LauncherRoute route;
    private final RecentCatalog catalog;
    private final Context c;
    private final WindowManager windows;
    private final float density;
    private final int[] palette=new int[3];
    private final ArrayList<Tile> tiles=new ArrayList<>();
    private volatile int generation;
    private volatile int opens,loads,drawn,placeholders,selected,errors;
    private volatile int bound,opaque;
    private volatile String state="idle";
    private Panel panel;
    private ScrollView scroll;
    private LinearLayout grid;
    private ComponentName owner;
    private boolean choosing;
    private int columns,cardWidth,cardHeight;

    TaskShelf(Shell shell,LauncherRoute route) throws Exception {
        this.shell=shell;this.route=route;
        catalog=new RecentCatalog(shell.context);
        var display=shell.context.getSystemService(DisplayManager.class).getDisplay(0);
        c=shell.context.createDisplayContext(display).createWindowContext(TYPE,null);
        windows=c.getSystemService(WindowManager.class);
        density=c.getResources().getDisplayMetrics().density;
    }
    String report(){
        return "shelf="+state+" recentCards="+opens+","+loads+","+drawn+","+placeholders+","+selected+","+errors
                +" thumbnails="+bound+","+drawn+","+opaque;
    }
    boolean visible(){return panel!=null;}
    private int dp(int value){return Math.round(density*value);}
    private boolean valid(int at,ComponentName target){
        return at==generation && target!=null && route.valid(target);
    }
    private final class Panel extends FrameLayout {
        private float startX,startY;
        private boolean edge,bottom;
        Panel(){super(c);setFocusableInTouchMode(true);}
        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if(e.getKeyCode()==KeyEvent.KEYCODE_BACK || e.getKeyCode()==KeyEvent.KEYCODE_ESCAPE){
                if(e.getAction()==KeyEvent.ACTION_UP)dismiss();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN){
                startX=e.getX();startY=e.getY();
                edge=startX<dp(19) || startX>=getWidth()-dp(19);
                bottom=startY>=getHeight()-dp(30);
            }
            if((edge || bottom) && e.getPointerCount()==1) {
                if(a==MotionEvent.ACTION_UP && (bottom && startY-e.getY()>dp(26)
                        || edge && Math.abs(startX-e.getX())>dp(26)))dismiss();
                return true;
            }
            return super.dispatchTouchEvent(e);
        }
        @Override public void onWindowFocusChanged(boolean value) {
            super.onWindowFocusChanged(value);
            if(!value && this==panel)main.post(()->{if(this==panel && !hasWindowFocus())dismiss();});
        }
    }
    private TextView text(CharSequence label,int size,int color,boolean bold) {
        TextView v=new TextView(c);
        v.setText(label);v.setTextSize(size);v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif-medium",bold?Typeface.BOLD:Typeface.NORMAL));
        v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private ImageView image(int side) {
        ImageView v=new ImageView(c);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(side),dp(side)));
        return v;
    }
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    private boolean dark(){
        return (c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private void build(){
        boolean dark=dark();
        int ink=dark?0xfffaf9fc:0xff202027;
        palette[0]=c.getColor(dark?android.R.color.system_accent1_700:android.R.color.system_accent1_200);
        palette[1]=c.getColor(dark?android.R.color.system_accent2_700:android.R.color.system_accent2_200);
        palette[2]=c.getColor(dark?android.R.color.system_accent3_700:android.R.color.system_accent3_200);
        Point bounds=new Point();
        c.getDisplay().getRealSize(bounds);
        columns=bounds.x>bounds.y?4:2;
        cardWidth=(bounds.x-dp(36+14*(columns-1)))/columns;
        cardHeight=(int)Math.min(cardWidth*1.73f,bounds.y*(columns==2?.43f:.63f));
        Panel root=panel=new Panel();
        root.setBackgroundColor(dark?0xe61a191f:0xe6eeedf3);
        root.setOnClickListener(v->dismiss());
        LinearLayout page=new LinearLayout(c);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18),0,dp(18),0);
        root.addView(page,new FrameLayout.LayoutParams(MATCH,MATCH));
        LinearLayout title=new LinearLayout(c);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(text("最近任务",23,ink,true),new LinearLayout.LayoutParams(0,MATCH,1));
        TextView close=text("完成",14,ink,false);
        close.setGravity(Gravity.CENTER);close.setBackground(shape(dark?0x22ffffff:0x14000000,20));
        close.setOnClickListener(v->dismiss());
        title.addView(close,new LinearLayout.LayoutParams(dp(66),dp(38)));
        page.addView(title,new LinearLayout.LayoutParams(MATCH,dp(columns==2?66:54)));
        scroll=new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        grid=new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0,dp(4),0,dp(42));
        scroll.addView(grid,new ScrollView.LayoutParams(MATCH,WRAP));
        page.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
        scroll.getViewTreeObserver().addOnScrollChangedListener(()->{
            if(panel==root)loadVisible();
        });
        root.setOnApplyWindowInsetsListener((v,i)->{
            var insets=i.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()
                    |android.view.WindowInsets.Type.displayCutout());
            int left=dp(18)+insets.left,right=dp(18)+insets.right;
            page.setPadding(left,Math.max(dp(8),insets.top),right,0);
            return i;
        });
    }
    void show(ComponentName target) {
        dismiss();
        if(!route.valid(target))return;
        int at=++generation;
        owner=target;
        try {
            build();
            LayoutParams p=new LayoutParams(MATCH,MATCH,TYPE,LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    |LayoutParams.FLAG_ALT_FOCUSABLE_IM|LayoutParams.FLAG_SECURE
                    |LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT);
            p.gravity=Gravity.TOP|Gravity.START;
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setTitle("NativeBack-Overview");
            p.windowAnimations=0;
            if(windows.isCrossWindowBlurEnabled()){
                p.flags|=LayoutParams.FLAG_BLUR_BEHIND;
                p.setBlurBehindRadius(dp(36));
            }
            windows.addView(panel,p);
            Panel root=panel;
            root.requestFocus();
            root.post(()->{
                if(root!=panel)return;
                try{
                    var dispatcher=root.findOnBackInvokedDispatcher();
                    if(dispatcher!=null)dispatcher.registerOnBackInvokedCallback(
                            OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::dismiss);
                }catch(Throwable ignored){}
            });
            root.setScaleX(.965f);root.setScaleY(.965f);root.setAlpha(0f);
            root.animate().alpha(1).scaleX(1).scaleY(1).setDuration(220)
                    .setInterpolator(new PathInterpolator(.2f,0,0,1)).start();
            opens++;state="loading";
            worker.execute(()->{
                try {
                    List<RecentCatalog.Item> tasks=catalog.tasks(target.getPackageName());
                    main.post(()->populate(tasks,at,target));
                }catch(Throwable error){main.post(()->fail(at,error));}
            });
        }catch(Throwable error){fail(at,error);}
    }
    private void populate(List<RecentCatalog.Item> tasks,int at,ComponentName target){
        if(at!=generation || panel==null)return;
        if(!valid(at,target)){dismiss();return;}
        try {
            int index=0;
            LinearLayout row=null;
            for(RecentCatalog.Item item:tasks) {
                if(index%columns==0){
                    row=new LinearLayout(c);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    grid.addView(row,new LinearLayout.LayoutParams(MATCH,WRAP));
                }
                Tile tile=new Tile(row,item,at);
                tiles.add(tile);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP,1f);
                if(index%columns!=0)lp.leftMargin=dp(14);
                lp.bottomMargin=dp(18);
                row.addView(tile.card,lp);index++;
            }
            if(tasks.isEmpty()) {
                TextView empty=text("暂无最近任务",17,dark()?Color.WHITE:Color.BLACK,false);
                empty.setGravity(Gravity.CENTER);
                grid.addView(empty,new LinearLayout.LayoutParams(MATCH,cardHeight));
            }else while(index++%columns!=0) {
                LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(0,0,1f);
                space.leftMargin=dp(14);
                row.addView(new View(c),space);
            }
            state="visible";loads+=tasks.size();
            grid.post(()->{if(at==generation)loadVisible();});
        }catch(Throwable error){fail(at,error);}
    }
    private void loadVisible(){
        if(panel==null || scroll==null || !shell.unlocked())return;
        int y=scroll.getScrollY(),bottom=y+scroll.getHeight();
        for(Tile tile:tiles){
            if(tile.row.getBottom()>=y && tile.row.getTop()<=bottom)tile.load();
            else tile.drop();
        }
    }
    // Count all three milestones without keeping a snapshot or package name
    // after the corresponding card leaves the screen.
    private final class Cover extends ImageView {
        private boolean firstDraw;
        Cover(Context context) {
            super(context);
            setScaleType(ScaleType.CENTER_CROP);
        }
        void bind(Bitmap data){
            animate().cancel();
            // ImageView.setAlpha(int) would permanently clear the image while
            // ViewPropertyAnimator only changes the surrounding View's alpha.
            setImageAlpha(255);
            setAlpha(0f);
            firstDraw=true;
            setImageBitmap(data);
            bound++;
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            if(firstDraw && getDrawable()!=null && getImageAlpha()>0 && getWidth()>0 && getHeight()>0){
                firstDraw=false;
                drawn++;
            }
        }
        void clear(){
            animate().cancel();
            firstDraw=false;
            setImageDrawable(null);
            setAlpha(1f);
        }
    }
    private final class Tile {
        final LinearLayout row,card;
        final RecentCatalog.Item item;
        final Cover cover;
        final ImageView icon;
        final int at;
        int request;
        boolean requested;
        Tile(LinearLayout row,RecentCatalog.Item item,int at) {
            this.row=row;this.item=item;this.at=at;
            card=new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);card.setContentDescription(item.name);
            LinearLayout title=new LinearLayout(c);title.setGravity(Gravity.CENTER_VERTICAL);
            ImageView head=image(23);head.setImageDrawable(item.icon);title.addView(head);
            TextView name=text(item.name,14,dark()?0xfff8f7fd:0xff232326,false);
            name.setPadding(dp(8),0,0,0);
            title.addView(name,new LinearLayout.LayoutParams(0,MATCH,1));
            card.addView(title,new LinearLayout.LayoutParams(MATCH,dp(38)));
            FrameLayout box=new FrameLayout(c);
            box.setBackground(shape(palette[Math.floorMod(item.pkg.hashCode(),3)],22));
            box.setClipToOutline(true);
            icon=image(56);
            var cs=item.icon.getConstantState();icon.setImageDrawable(cs==null?item.icon:cs.newDrawable());
            box.addView(icon,new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.CENTER));
            cover=new Cover(c);
            box.addView(cover,new FrameLayout.LayoutParams(MATCH,MATCH));
            card.addView(box,new LinearLayout.LayoutParams(MATCH,cardHeight));
            card.setOnClickListener(v->select(item));
        }
        void load(){
            if(requested)return;
            requested=true;
            int key=++request;
            worker.execute(()->{
                if(generation!=at)return;
                Bitmap data=catalog.thumbnail(item);
                main.post(()->{
                    if(at!=generation || request!=key || panel==null || !shell.unlocked())return;
                    if(data==null){placeholders++;return;}
                    cover.bind(data);
                    cover.animate().alpha(1f).setDuration(110).withEndAction(()->{
                        if(at!=generation || request!=key || !requested || panel==null)return;
                        if(cover.getImageAlpha()==255 && cover.getAlpha()>=.99f && cover.getDrawable()!=null){
                            icon.setVisibility(View.INVISIBLE);
                            opaque++;
                        }
                    }).start();
                });
            });
        }
        void drop(){
            if(!requested)return;
            requested=false;request++;
            cover.clear();icon.setVisibility(View.VISIBLE);
        }
    }
    private void select(RecentCatalog.Item item){
        if(choosing || panel==null || !valid(generation,owner))return;
        choosing=true;
        int at=generation;ComponentName host=owner;
        worker.execute(()->launch(at,item,host));
    }
    private void launch(int at,RecentCatalog.Item item,ComponentName host){
        try {
            boolean ok=valid(at,host) && item!=null && catalog.launch(item,host.getPackageName());
            main.post(()->{
                if(at!=generation)return;
                if(ok)selected++;
                else errors++;
                dismiss();
            });
        }catch(Throwable error){main.post(()->fail(at,error));}
    }
    void previous(int source,ComponentName host){
        int at=++generation;
        worker.execute(()->{
            try{
                for(RecentCatalog.Item item:catalog.tasks(host.getPackageName()))
                    if(item.id!=source){launch(at,item,host);return;}
            }catch(Throwable error){main.post(()->fail(at,error));}
        });
    }
    private void fail(int at,Throwable error){
        if(at!=generation)return;
        dismiss();errors++;
        state=error.getClass().getSimpleName();
    }
    void dismiss(){
        generation++;
        choosing=false;owner=null;
        Panel old=panel;
        panel=null;state="idle";
        if(old!=null) {
            try{old.animate().cancel();windows.removeViewImmediate(old);}catch(Throwable ignored){}
        }
        for(Tile t:tiles)t.drop();
        tiles.clear();grid=null;scroll=null;
    }
}
