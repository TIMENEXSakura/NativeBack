package dev.local.backprobe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Local fixture. All windows opt out of predictive back, like legacy apps. */
public class Legacy extends Activity {
    private String mode;
    private FrameLayout body;
    private boolean started;
    View upper;
    void record(String event){
        String line=getClass().getSimpleName()+" "+event;
        Log.i("NativeBackTest",line);
        try(var f=openFileOutput("fixture",MODE_APPEND)){
            f.write((SystemClock.uptimeMillis()+" "+line+"\n").getBytes(StandardCharsets.UTF_8));
        }catch(Exception ignored){}
    }
    TextView card(String s,int color){
        TextView text=new TextView(this);
        text.setText(s);text.setTextSize(24);text.setGravity(Gravity.CENTER);
        text.setTextColor(Color.WHITE);text.setBackgroundColor(color);
        return text;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        mode=getIntent().getStringExtra("case");
        if(mode==null)mode="detail";
        body=new FrameLayout(this);
        setContentView(body);
        body.addView(card(getClass()==Legacy.class?"上一页":"第二页",getClass()==Legacy.class?0xff276e67:0xff28385a));
        started=saved!=null;
        record("created-"+mode);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus || started)return;
        started=true;body.postDelayed(this::showTest,240);
    }
    private void showTest(){
        if(!hasWindowFocus() || isFinishing())return;
        if(getClass()==Legacy.class){
            if(mode.equals("root"))return;
            startActivity(new Intent(this,mode.equals("layer")?LegacyPanel.class:LegacyDetail.class)
                    .putExtra("case",mode));
            return;
        }
        if(mode.equals("secure"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(mode.equals("layer")){
            upper=new FrameLayout(this);
            ((FrameLayout)upper).addView(card("应用内浮层",0xff873d50));
            body.addView(upper,new FrameLayout.LayoutParams(-1,1400,Gravity.BOTTOM));
        }
        if(mode.equals("popup")){
            PopupWindow popup=new PopupWindow(card("弹出菜单",0xff006f74),830,750,true);
            popup.setBackgroundDrawable(new ColorDrawable(0xff006f74));
            popup.setOnDismissListener(()->record("popup-dismiss"));
            popup.showAtLocation(body,Gravity.CENTER,0,0);
            record("popup-show");
        }
        if(mode.equals("dialog") || mode.equals("locked") || mode.equals("stack")){
            showDialogWindow(mode.equals("locked"),mode.equals("stack"));
        }
        if(mode.equals("sheet")){
            Dialog d=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);
            d.setContentView(card("底部面板",0xff9c6140));
            d.setOnDismissListener(x->record("sheet-dismiss"));d.show();
            d.getWindow().setGravity(Gravity.BOTTOM);d.getWindow().setLayout(-1,980);
            record("sheet-show");
        }
    }
    private void showDialogWindow(boolean locked,boolean another){
        AlertDialog d=new AlertDialog.Builder(this).setTitle("测试弹窗")
                .setMessage(locked?"不可取消":"侧滑应只关闭此窗口")
                .setPositiveButton("关闭",null).setCancelable(!locked).create();
        d.setOnDismissListener(x->record("dialog-dismiss"));d.show();
        record(locked?"locked-show":"dialog-show");
        if(another)body.postDelayed(()->{if(d.isShowing() && !isFinishing())showDialogWindow(false,false);},300);
    }
    void popLayer(){
        body.removeView(upper);upper=null;record("layer-pop");
    }
    @Override protected void onDestroy(){record("destroy");super.onDestroy();}
}
