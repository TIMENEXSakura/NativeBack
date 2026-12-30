package dev.local.nativeback;

import static org.junit.Assert.*;
import org.junit.Test;

public final class HomeMotionTest {
    private static HomeMotion view(int side) {
        HomeMotion v=new HomeMotion(1200,2608,3,140);
        v.begin(side,1000);return v;
    }
    @Test public void bothSidesMirrorThroughDragAndRetraction() {
        HomeMotion left=view(0),right=view(1);
        for(int j=0;j<=200;j++){
            float p=(100-Math.abs(j-100))*.01f;
            left.progress(p,900);right.progress(p,900);
            assertEquals(1200f,left.x+right.x+1200*left.scale,.001);
            assertEquals(left.y,right.y,0);
            assertTrue(left.scale>=HomeMotion.MIN_SCALE && left.scale<=1);
        }
        assertEquals(0,left.x,0);assertEquals(0,right.y,0);
        assertEquals(1f,right.scale,0);
    }
    @Test public void marginAndVerticalBounds() {
        HomeMotion right=view(1);
        right.progress(1,4000);
        assertEquals(30,right.x,0);assertEquals(856.72f,right.y,.001);
        assertEquals(120,right.radius,0);
        right.progress(1,-2000);
        assertEquals(30,right.y,0);
        assertEquals(.66f,right.scale,0);
    }
    @Test public void fullPullExposesDesktopAndKeepsReleasePose() {
        for(int side:new int[]{0,1}){
            HomeMotion v=view(side);
            v.progress(.5f,1000);
            assertEquals(.83f,v.scale,.0001);
            v.progress(1,1000);
            assertEquals(792f,v.scale*1200f,.001);
            assertEquals(side==0?378f:30f,v.x,.001);
            assertEquals(443.36f,v.y,.001);
            v.beginRelease();v.release(0);
            assertEquals(.66f,v.scale,.0001);
            assertEquals(side==0?378f:30f,v.x,.001);
            assertEquals(443.36f,v.y,.001);
        }
    }
    @Test public void releaseStartsAtExactLastPosition(){
        HomeMotion v=view(0);
        v.progress(.73f,1260);
        float x=v.x,y=v.y,scale=v.scale;
        v.beginRelease();v.release(0);
        assertEquals(x,v.x,0);assertEquals(y,v.y,0);assertEquals(scale,v.scale,0);
        assertEquals(1,v.alpha,0);
        float dy=Math.abs(v.y+v.scale*1304-1304);
        float dx=Math.abs(v.x+v.scale*600-600);
        for(int i=1;i<=100;i++){
            float prev=v.scale;
            v.release(i/100f);
            float ny=Math.abs(v.y+v.scale*1304-1304),nx=Math.abs(v.x+v.scale*600-600);
            assertTrue(ny<=dy+.001 && nx<=dx+.001 && v.scale<=prev);
            dy=ny;dx=nx;
        }
        v.release(1);
        assertEquals(1304,v.y+1304*v.scale,.001);assertEquals(600,v.x+600*v.scale,.001);
        assertEquals(0,v.alpha,0);
    }
    @Test public void noDownwardTranslationEitherSide(){
        for(int side:new int[]{0,1}){
            HomeMotion v=view(side);v.progress(.87f,1000);v.beginRelease();
            for(int step=0;step<=120;step++){
                v.release(step/120f);
                assertEquals(1304,v.y+v.scale*1304,.001);
                assertTrue(v.alpha>=0f && v.alpha<=1f);
            }
        }
    }
    @Test public void noJumpOnCenteredFallback(){
        for(int side:new int[]{0,1}) for(float dy:new float[]{-920,0,1128}){
            HomeMotion v=view(side);
            v.progress(.698f,1000+dy);
            float x=v.x,y=v.y,s=v.scale,r=v.radius;
            v.beginRelease();v.release(0);
            assertEquals(x,v.x,0);assertEquals(y,v.y,0);assertEquals(s,v.scale,0);
            assertEquals(r,v.radius,0);
            float alpha=1;
            for(int step=1;step<=120;step++) {
                v.release(step/120f);
                assertTrue(v.scale>0 && v.scale<=s+.0001f);
                assertTrue(v.alpha>=0 && v.alpha<=alpha && v.radius==r);
                assertTrue(Math.abs(v.x-x)<15 && Math.abs(v.y-y)<20);
                s=v.scale;x=v.x;y=v.y;alpha=v.alpha;
            }
            assertEquals(600,x+600*s,.01);
            assertEquals(1304,y+1304*s,.01);
            assertEquals(0,alpha,0);
        }
    }
    @Test public void noIconUsesThreeIndependentSprings() {
        HomeMotion m=view(0);
        m.progress(.92f,1526f);
        float s=m.scale,cx=m.x+600*s,cy=m.y+1304*s;
        m.beginRelease();
        m.release(.38f,.40f,.41f);
        assertEquals(.62f*s+.38f/15,m.scale,.0001);
        assertEquals(600+(cx-600)*.6,m.x+600*m.scale,.001);
        assertEquals(1304+(cy-1304)*.6,m.y+1304*m.scale,.001);
        assertEquals(.59f,m.alpha,.00001);
        m.release(.9f,1,.5f);
        assertEquals(600,m.x+600*m.scale,.001);
        assertEquals(.5,m.alpha,.0001);
    }
    @Test public void noInvalidInputEscapes(){
        HomeMotion v=view(1);v.progress(Float.NaN,10);
        assertEquals(1,v.scale,0);
        v.progress(1.5f,1000);v.progress(.77f,Float.NaN);
        assertEquals(.66f,v.scale,0);
        assertThrows(IllegalArgumentException.class,()->view(3));
    }
}
