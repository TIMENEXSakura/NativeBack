package dev.local.nativeback;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.local.nativeback.GestureRules.*;
public final class LockEdgeTest {
    @Test public void onlyOccludingContent(){
        assertTrue(lockEdgeFlags(512|2|268435456));
        assertFalse(lockEdgeFlags(64));
        assertFalse(lockEdgeFlags(0));
        for(int flag:new int[]{1,4,8,2048,32768})assertFalse(lockEdgeFlags(512|flag));
    }
    @Test public void focusedAppOnly(){
        assertTrue(lockWindow(0,1,1,true,true,false,true,true));
        for(int mask=0;mask<32;mask++)
            assertEquals(mask==27,lockWindow(0,1,1,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,(mask&16)!=0));
        assertFalse(lockWindow(1,1,1,true,true,false,true,true));
        for(int type:new int[]{0,2,3,4})assertFalse(lockWindow(0,type,1,true,true,false,true,true));
        assertFalse(lockWindow(0,1,5,true,true,false,true,true));
    }
}
