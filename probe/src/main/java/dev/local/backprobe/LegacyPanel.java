package dev.local.backprobe;
public final class LegacyPanel extends Legacy {
    @Override public void onBackPressed(){
        if(upper!=null)popLayer();else super.onBackPressed();
    }
}
