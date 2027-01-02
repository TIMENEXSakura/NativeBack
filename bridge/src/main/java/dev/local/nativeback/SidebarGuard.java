package dev.local.nativeback;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.RegionIterator;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.BiConsumer;

/** Only keep the current Xiaomi handle geometry. Never query WM on the input path. */
final class SidebarGuard {
    private static final String TITLE="DockAssistantView";
    private volatile Region handle;
    private volatile boolean listening;
    private Object source;
    private Method remove;
    private Field name,display,visible,touchable,trusted,region,displayId,transform;
    private final BiConsumer<List<?>,List<?>> listener=this::update;

    static boolean matches(String name,int display,boolean visible,boolean touchable,boolean trusted) {
        return display==0 && visible && touchable && trusted && name!=null
                && (name.equals(TITLE) || name.endsWith(" "+TITLE));
    }

    void register() {
        try {
            Class<?> type=Class.forName("android.window.WindowInfosListenerForTest");
            Class<?> w=Class.forName(type.getName()+"$WindowInfo");
            Class<?> d=Class.forName(type.getName()+"$DisplayInfo");
            name=w.getField("name");
            display=w.getField("displayId");
            visible=w.getField("isVisible");
            touchable=w.getField("isTouchable");
            trusted=w.getField("isTrustedOverlay");
            region=w.getField("touchableRegion");
            displayId=d.getField("displayId");
            transform=d.getField("transform");
            source=type.getConstructor().newInstance();
            remove=type.getMethod("removeWindowInfosListener",BiConsumer.class);
            listening=true;
            type.getMethod("addWindowInfosListener",BiConsumer.class).invoke(source,listener);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            close();
        }
    }

    private void update(List<?> windows,List<?> displays) {
        if(!listening)return;
        Region next=null;
        try {
            for(Object w:windows) {
                String title=(String)name.get(w);
                if(title==null || !title.endsWith(TITLE))continue;
                if(!matches(title,display.getInt(w),visible.getBoolean(w),
                        touchable.getBoolean(w),trusted.getBoolean(w)))continue;
                Region area=(Region)region.get(w);
                if(area==null || area.isEmpty())continue;
                if(next==null)next=new Region();
                Matrix mapping=null;
                for(Object d:displays) if(displayId.getInt(d)==0) {
                    mapping=(Matrix)transform.get(d);
                    break;
                }
                append(next,area,mapping);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            next=null;
        }
        handle=next;
    }

    // SurfaceFlinger supplies the touch region in display space, before rotation.
    static void append(Region result,Region raw,Matrix matrix) {
        if(matrix==null || matrix.isIdentity()) {
            result.op(raw,Region.Op.UNION);
            return;
        }
        RegionIterator it=new RegionIterator(raw);
        Rect r=new Rect();
        RectF mapped=new RectF();
        while(it.next(r)) {
            mapped.set(r);
            matrix.mapRect(mapped);
            mapped.round(r);
            result.op(r,Region.Op.UNION);
        }
    }

    boolean contains(int x,int y) {
        Region current=handle;
        return listening && current!=null && current.contains(x,y);
    }
    String report() {
        Region current=handle;
        return !listening?"off":current==null?"hidden":current.getBounds().toShortString();
    }
    void close() {
        listening=false;
        handle=null;
        if(source!=null && remove!=null) {
            try {remove.invoke(source,listener);}
            catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        }
        source=null;
    }
}
