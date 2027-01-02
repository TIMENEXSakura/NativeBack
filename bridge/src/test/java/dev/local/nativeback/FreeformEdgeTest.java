package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.local.nativeback.GestureRules.*;

public final class FreeformEdgeTest {
    @Test public void decorOnlyInsideOneFreeformTask(){
        assertTrue(FreeformLayers.applies(0,5,23,23));
        assertFalse(FreeformLayers.applies(0,1,23,23));
        assertFalse(FreeformLayers.applies(0,5,23,24));
        assertFalse(FreeformLayers.applies(1,5,23,23));
        assertFalse(FreeformLayers.applies(0,5,-1,-1));
    }
    @Test public void focusedWindowOnly(){
        assertTrue(freeformEdge(0,5,1,true,true));
        assertFalse(freeformEdge(0,5,1,false,true));
        assertFalse(freeformEdge(0,5,1,true,false));
        assertFalse(freeformEdge(1,5,1,true,true));
        assertFalse(freeformEdge(0,5,2,true,true));
        assertFalse(freeformEdge(0,5,3,true,true));
    }
    @Test public void otherModesKeepTheirOwnRouting(){
        for(int mode:new int[]{0,1,2,3,4,6})assertFalse(freeformEdge(0,mode,1,true,true));
    }
    @Test public void doNotRetargetAnotherWindowOrProfile(){
        long a=(1L<<32)|29924, b=a+1, cloned=(1000L<<32)|29924;
        assertTrue(sameFreeform(a,a,true,true));
        assertFalse(sameFreeform(a,b,true,true));
        assertFalse(sameFreeform(a,cloned,true,true));
        assertFalse(sameFreeform(a,a,false,true));
        assertFalse(sameFreeform(a,a,true,false));
        assertFalse(sameFreeform(0,0,true,true));
    }
}
