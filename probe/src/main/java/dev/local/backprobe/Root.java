package dev.local.backprobe;

/** Root-only case with no previous activity in its task. */
public final class Root extends Demo {
    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        record("launcher="+(getIntent().hasCategory(android.content.Intent.CATEGORY_LAUNCHER))+
                " bounds="+getIntent().getSourceBounds());
        if(!getIntent().getBooleanExtra("inspectLocation",false)) return;
        new Thread(()->{
            try{
                java.util.ArrayList<String> wanted=new java.util.ArrayList<>();
                wanted.add(getPackageName());
                wanted.add("com.android.settings");
                android.os.Bundle b=new android.os.Bundle();
                b.putStringArrayList("relativePackageList",wanted);
                android.os.Bundle out=getContentResolver().call(
                    android.net.Uri.parse("content://com.miui.home.launcher.bigicon.iconsize"),
                    "getIconLocation",null,b);
                if(out==null){record("location absent");return;}
                for(String k:out.keySet()) {
                    Object value=out.get(k);
                    record("key="+k+" type="+(value==null?"null":value.getClass().getName()));
                    if(value instanceof java.util.Map<?,?> map) {
                        record("location count="+map.size());
                        for(String key:wanted) {
                            Object loc=map.get(key);
                            if(loc==null){record("not mapped");continue;}
                            String safe=loc.toString().replaceAll("[a-zA-Z_][.][a-zA-Z_.]+","…");
                            record(loc.getClass().getName()+"="+safe.substring(0,Math.min(180,safe.length())));
                        }
                    }
                    if(value instanceof android.os.Bundle data) {
                        for(String key:wanted) record("value="+data.get(key));
                    }
                    if(value instanceof String s && s.length()<480
                            && !s.replace("com.android.settings","").replace(getPackageName(),"")
                                 .matches(".*[a-zA-Z]+[.][a-zA-Z]+[.].*")) record(s);
                }
            }catch(Exception e){record("location="+e.getClass().getSimpleName());}
        },"ProbeIcon").start();
    }
}
