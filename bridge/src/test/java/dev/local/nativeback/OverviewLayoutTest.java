package dev.local.nativeback;

import static org.junit.Assert.*;
import org.junit.Test;

public class OverviewLayoutTest {
    @Test public void phoneAndRotation(){
        for(int w:new int[]{720,1080,1200,1440,2608}){
            for(int h:new int[]{720,1080,1200,2160,2608,3200}){
                for(float dp:new float[]{1.5f,2f,2.75f,3f,4f}){
                    int left=w>h?90:0,top=w>h?0:110;
                    var layout=new OverviewLayout(w,h,dp,left,top,0,88);
                    assertTrue(layout.left>=left);
                    assertTrue(layout.top>=top);
                    assertTrue(layout.left+layout.width<=w);
                    assertTrue(layout.top+layout.head+layout.height<layout.actions);
                    assertTrue(layout.actions+layout.actionHeight<=h-88);
                    assertTrue(layout.height<=h*.7f+1 && layout.width<=w*.7f+1);
                    assertEquals((double)w/h,(double)layout.width/layout.height,.025);
                    assertEquals(1f,layout.position(0,layout.step,5),.001f);
                    assertEquals(4f,layout.position(4,90000,5),.075f);
                    assertEquals(0f,layout.position(0,-90000,5),.075f);
                }
            }
        }
    }
    @Test public void gestureCannotOpenOverTheNextApp(){
        assertTrue(OverviewMotion.sameSource(171,171));
        assertTrue(OverviewMotion.sameSource(171,-23));
        assertTrue(OverviewMotion.sameSource(-23,-23));
        assertFalse(OverviewMotion.sameSource(-23,171));
        assertFalse(OverviewMotion.sameSource(-23,-24));
        assertFalse(OverviewMotion.sameSource(171,172));
        assertFalse(OverviewMotion.sameSource(0,-23));
        assertFalse(OverviewMotion.sameSource(171,0));
        assertFalse(OverviewMotion.fresh(10,9));
        assertFalse(OverviewMotion.fresh(10,12011));
        assertFalse(OverviewMotion.fresh(0,180));
        assertTrue(OverviewMotion.fresh(100,8700));
    }
}
