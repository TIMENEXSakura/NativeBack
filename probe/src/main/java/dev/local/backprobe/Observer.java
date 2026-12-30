package dev.local.backprobe;

import android.os.Bundle;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.widget.ProgressBar;
import android.widget.LinearLayout;

public final class Observer extends Demo {
    private int moves;
    private int reversed;
    private float last, max;
    private int edge;
    private ProgressBar progress;
    private int shown=-1;
    private void displayProgress(float value) {
        int percent=Math.round(100*value);
        if (shown!=percent) {
            shown=percent;
            subtitleView.setText((edge==0?"左侧":"右侧")+"返回进度  "+percent+"%");
        }
        progress.setProgress(Math.round(1000*value));
    }
    private final OnBackAnimationCallback observer = new OnBackAnimationCallback() {
        public void onBackStarted(BackEvent e) {
            moves = reversed = 0;
            last = max = 0;
            edge = e.getSwipeEdge();
            shown=-1;
            progress.setScaleX(edge==0?1:-1);
            displayProgress(0);
            record("started edge=" + edge);
        }
        public void onBackProgressed(BackEvent e) {
            moves++;
            if (last > e.getProgress() + 0.001f) reversed++;
            last = e.getProgress();
            max = Math.max(max, last);
            displayProgress(last);
        }
        public void onBackCancelled() { summary("cancelled"); displayProgress(0); }
        public void onBackInvoked() { summary("invoked"); finish(); }
    };
    private void summary(String phase) {
        record(phase + " moves=" + moves + " reversed=" + reversed + " peak=" + Math.round(max*1000));
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        int width=Math.round(getResources().getDisplayMetrics().widthPixels*.6f);
        pageBody.addView(progress,new LinearLayout.LayoutParams(width,LinearLayout.LayoutParams.WRAP_CONTENT));
        subtitleView.setText("左右侧滑查看应用收到的进度");
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, observer);
    }
    @Override protected void onDestroy() {
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(observer);
        super.onDestroy();
    }
}
