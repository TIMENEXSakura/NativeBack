package dev.local.nativeback;
import static org.junit.Assert.*;
import static dev.local.nativeback.LiftMotion.*;
import org.junit.Test;
public final class LiftMotionTest {
    @Test public void commitsOnlyIntentionalDrags(){
        assertEquals(CANCEL,result(21,0,-4,3,false,false));
        assertEquals(CANCEL,result(130,0,0,3,false,false));
        assertEquals(CANCEL,result(980,0,4,3,true,false));
        assertEquals(CANCEL,result(145,1200,-4,3,false,false));
        assertEquals(CANCEL,result(Float.NaN,0,0,3,false,false));
        assertEquals(HOME,result(150,0,-3,3,false,false));
        assertEquals(HOME,result(820,0,0,3,false,false));
        assertEquals(HOME,result(500,10,-5,3,true,false));
        assertEquals(OVERVIEW,result(430,10,-.3f,3,true,false));
    }
    @Test public void horizontalSwitchGuards(){
        assertEquals(CANCEL,result(0,161,0,3,false,true));
        assertEquals(CANCEL,result(400,311,0,3,false,true));
        assertEquals(PREVIOUS,result(32,320,0,3,false,true));
        assertEquals(PREVIOUS,result(32,-320,0,3,false,true));
    }
    @Test public void smoothReversibleDragInBothOrientations(){
        for(int w:new int[]{1200,2608})for(int sign:new int[]{-1,1}){
            int h=3808-w;
            LiftMotion m=new LiftMotion(w,h);
            float previous=1;
            for(int i=0;i<=4000;i++){
                m.drag(shift(i,w,h),sign*i);
                assertTrue(m.x>=0 && m.x+m.scale*w<=w+.01);
                assertTrue(m.y>=0 && m.y+m.scale*h<=h+.01);
                assertTrue(m.scale<=previous && m.scale>=.6099f);
                previous=m.scale;
            }
            m.drag(0,sign*180f);
            assertEquals(0,m.x,0);
            assertEquals(0,m.y,0);
            assertEquals(1,m.scale,0);
        }
    }
    @Test public void settleStartsFromLastFrame(){
        LiftMotion m=new LiftMotion(1200,2608);
        for(int result:new int[]{CANCEL,HOME,OVERVIEW}){
            m.drag(.702f,-88);
            float x=m.x,y=m.y,s=m.scale;
            m.hold();m.settle(result,0);
            assertEquals(x,m.x,.001);
            assertEquals(y,m.y,.001);
            assertEquals(s,m.scale,.001);
            m.settle(result,1);
            assertEquals(600,m.x+600*m.scale,.001);
            assertEquals(1304,m.y+1304*m.scale,.001);
            assertEquals(result==CANCEL?1:0,m.alpha,0);
            if(result==CANCEL)assertEquals(1,m.scale,0);
        }
    }
}
