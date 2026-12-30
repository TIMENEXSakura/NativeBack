package dev.local.nativeback;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Match exact JVM descriptors first. A trusted name is a tie-breaker only if
 * the descriptor still matches. Ambiguous structural candidates are rejected.
 */
final class Shape {
    static final AtomicInteger resolved=new AtomicInteger(), renamed=new AtomicInteger();
    private Shape() {}

    static Method method(Class<?> owner, String expected, Class<?> result, Class<?>... params)
            throws NoSuchMethodException {
        return select(owner,expected,false,result,params);
    }
    static Method select(Class<?> owner,String expected,boolean isStatic,Class<?> result,Class<?>... params)
            throws NoSuchMethodException {
        Method chosen=null;
        int count=0;
        for (Method candidate:owner.getDeclaredMethods()) {
            if (candidate.isBridge() || Modifier.isStatic(candidate.getModifiers())!=isStatic
                    || candidate.getReturnType()!=result
                    || !Arrays.equals(candidate.getParameterTypes(),params)) continue;
            if (candidate.getName().equals(expected)) { chosen=candidate; count=1; break; }
            if (!candidate.isSynthetic()) { chosen=candidate; count++; }
        }
        if(count!=1 || chosen==null) throw new NoSuchMethodException(owner.getName()+"."+expected+" candidates="+count);
        chosen.setAccessible(true);
        if(!chosen.getName().equals(expected)) renamed.incrementAndGet();
        resolved.incrementAndGet();
        return chosen;
    }
    static Field field(Class<?> owner,String expected,Class<?> type) throws NoSuchFieldException {
        Field chosen=null;
        int count=0;
        for(Field candidate:owner.getDeclaredFields()) {
            if(Modifier.isStatic(candidate.getModifiers()) || candidate.getType()!=type) continue;
            if(candidate.getName().equals(expected)) {chosen=candidate;count=1;break;}
            chosen=candidate;count++;
        }
        if(count!=1 || chosen==null) throw new NoSuchFieldException(owner.getName()+"."+expected+" candidates="+count);
        chosen.setAccessible(true);
        if(!chosen.getName().equals(expected)) renamed.incrementAndGet();
        resolved.incrementAndGet();
        return chosen;
    }
    static Class<?> contract(Class<?> owner,String name) throws ClassNotFoundException {
        // R8 may shorten the concrete class and its interface while retaining
        // all four methods of the BackAnimation contract. Restrict resolution
        // to the field graph of the controller already supplied by SystemUI.
        Class<?> only=null;
        for (Field f:owner.getDeclaredFields()) {
            if(Modifier.isStatic(f.getModifiers())) continue;
            Class<?> fieldType=f.getType();
            if (fieldType.isPrimitive() || fieldType.isArray()) continue;
            if(!fieldType.getName().startsWith("com.android.wm.shell.")) continue;
            for(Class<?> type:fieldType.isInterface() ? new Class<?>[]{fieldType}:fieldType.getInterfaces()) {
                boolean move=false,dimensions=false,flag=false,threshold=false;
                for (Method m:type.getDeclaredMethods()) {
                    if(Modifier.isStatic(m.getModifiers()) || m.getReturnType()!=void.class) continue;
                    Class<?>[] a=m.getParameterTypes();
                    move|=Arrays.equals(a,new Class<?>[]{float.class,float.class,int.class,int.class,int.class});
                    dimensions|=Arrays.equals(a,new Class<?>[]{float.class,float.class,float.class});
                    flag|=Arrays.equals(a,new Class<?>[]{boolean.class});
                    threshold|=a.length==0;
                }
                if(!move || !dimensions || !flag || !threshold) continue;
                if(name.equals(type.getName())) return type;
                if(only!=null && only!=type) throw new ClassNotFoundException("ambiguous BackAnimation");
                only=type;
            }
        }
        if(only==null) throw new ClassNotFoundException(name);
        renamed.incrementAndGet();
        return only;
    }
}
