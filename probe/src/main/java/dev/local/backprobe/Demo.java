package dev.local.backprobe;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public class Demo extends Activity {
    private static final int FIRST_PAGE_COLOR=0xffcde5e0;
    private boolean launched;
    protected LinearLayout pageBody;
    protected TextView subtitleView;

    void record(String info) {
        try (FileOutputStream f = openFileOutput("events", MODE_APPEND)) {
            String line = SystemClock.uptimeMillis() + " " + getClass().getSimpleName() + " " + info + "\n";
            f.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private void page(int background, int ink, String name, String subtitle) {
        var wrap = new LinearLayout(this);
        pageBody=wrap;
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setBackgroundColor(background);
        for (int i = 0; i < 2; i++) {
            var label = new TextView(this);
            if (i==1) subtitleView=label;
            label.setText(i == 0 ? name : subtitle);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(ink);
            label.setTextSize(i == 0 ? 31 : 15);
            label.setPadding(24, 18, 24, 18);
            wrap.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        setContentView(wrap);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        int orientation=getIntent().getIntExtra("testOrientation",-1);
        if(orientation==0 || orientation==8) setRequestedOrientation(orientation);
        launched = saved != null && saved.getBoolean("opened");
        // Shell fills the area beyond the scaled preview with the task color.
        // The first and second activity share one task. Keep this explicit even
        // when Android takes the topmost activity's task description.
        setTaskDescription(new android.app.ActivityManager.TaskDescription.Builder()
                .setBackgroundColor(FIRST_PAGE_COLOR).build());
        if (getClass() == Demo.class) {
            page(FIRST_PAGE_COLOR, 0xff133b37, "第一页", "系统返回测试");
        } else if (this instanceof Task && getIntent().getBooleanExtra("third", false)) {
            page(0xff662c44, Color.WHITE, "第三页", "连续侧滑两次回到第一页");
        } else {
            page(0xff223959, Color.WHITE,
                 this instanceof Observer ? "手势回调" : this instanceof Task ? "独立任务" :
                         this instanceof Root || this instanceof Stock ? "应用首页" : "第二页",
                 "从左侧或右侧向内滑动");
        }
        record("create");
        if(getClass()==Demo.class && getIntent().getIntExtra("mode",1)==6) {
            pageBody.setOnClickListener(v->{
                if(hasWindowFocus() && !isFinishing()) {
                    record("open");
                    startActivity(new Intent(this,Detail.class)
                            .putExtra("testOrientation",orientation)
                            .putExtra("immersive",getIntent().getBooleanExtra("immersive",false)));
                }
            });
        }
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(!focus) return;
        if(getIntent().getBooleanExtra("immersive",false)) {
            var controller=getWindow().getInsetsController();
            if(controller!=null) {
                controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(android.view.WindowInsets.Type.systemBars());
            }
        }
        record("focus "+pageBody.getWidth()+"x"+pageBody.getHeight());
    }

    @Override protected void onResume() {
        super.onResume();
        record("resume");
        if (launched) return;
        int mode = getIntent().getIntExtra("mode", 1);
        boolean third = this instanceof Detail && (mode == 4 || mode == 5);
        if (getClass() != Demo.class && !third) return;
        if (mode == 0 || mode == 6) return;
        getWindow().getDecorView().postDelayed(() -> {
            if (!hasWindowFocus() || isFinishing() || launched) return;
            launched = true;
            Intent next = new Intent(this, mode == 2 ? Observer.class :
                    third || mode == 3 ? Task.class : Detail.class);
            next.putExtra("testOrientation",getIntent().getIntExtra("testOrientation",-1));
            if (third) next.putExtra("third", true);
            else if (mode == 4 || mode == 5) next.putExtra("mode", mode);
            if (mode == 3 || (third && mode == 5)) next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(next);
        }, 600);
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("opened",launched);
        super.onSaveInstanceState(out);
    }
    @Override protected void onPause() { record("pause"); super.onPause(); }
    @Override protected void onStop() { record("stop"); super.onStop(); }
    @Override protected void onDestroy() { record("destroy"); super.onDestroy(); }
}
