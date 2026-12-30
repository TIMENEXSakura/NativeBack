package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;

public class DesktopMotionTest {
    @Test public void splitShadePreservesTheTotal(){
        for(int i=0;i<=1000;i++){
            float total=i/1000f;
            for(float scale:new float[]{.85f,.96f,.992f,.998f,1f}) {
                float lower=DesktopMotion.wallpaperDim(total,scale);
                float upper=DesktopMotion.foregroundDim(total,lower);
                assertTrue(lower>=0 && lower<1 && upper>=0 && upper<=1);
                assertEquals(total,lower+upper*(1-lower),total<lower?1f/128f:0.000001f);
            }
        }
        assertEquals(0f,DesktopMotion.wallpaperDim(0,1),0);
        assertTrue(DesktopMotion.wallpaperDim(0,.994f)>0);
    }
    @Test public void hiddenUntilReady(){
        DesktopMotion m=new DesktopMotion();
        m.drag(.7f,250,0);
        assertEquals(0,m.alpha,0);
        m.drag(.7f,250,245);
        assertEquals(0,m.alpha,0);
        m.drag(.7f,370,245);
        assertEquals(1,m.alpha,0);
    }
    @Test public void heldAndReversed(){
        DesktopMotion m=new DesktopMotion();
        float prev=.85f,blur=1;
        for(int i=0;i<=100;i++){
            m.drag(.01f*i,500,5);
            assertTrue(m.scale>=prev && m.blur<=blur);
            assertTrue(m.alpha>=0 && m.alpha<=1 && m.dim>=0 && m.dim<=1);
            prev=m.scale;blur=m.blur;
        }
        for(int i=100;i>=0;i--){
            m.drag(.01f*i,5000,5);
            assertTrue(m.scale<=prev && m.blur>=blur);
            prev=m.scale;blur=m.blur;
        }
        assertEquals(.85f,m.scale,.00001);
        assertEquals(0,m.alpha,0);
        assertEquals(1,m.blur,0);
    }
    @Test public void independentNativeSamplesNeverReceiveExtraEasing(){
        DesktopMotion m=new DesktopMotion();
        m.drag(.76f,248,191);
        float scale=m.scale,blur=m.blur,dim=m.dim,alpha=m.alpha;
        m.hold();
        m.release(.3234f,.4184f);
        assertEquals(scale+(1-scale)*.3234f,m.scale,.00001);
        assertEquals(alpha+(1-alpha)*.3234f,m.alpha,.00001);
        assertEquals(blur*.5816f,m.blur,.00001);
        assertEquals(dim*.5816f,m.dim,.00001);
        m.release(.8146f,1);
        assertEquals(0,m.blur,0);
        assertTrue(m.scale<1);
        m.release(0,0);
        assertEquals(scale,m.scale,0);
        assertEquals(blur,m.blur,0);
    }
    @Test public void handoffPreservesScaleBlurAndOpacity(){
        for(int age=0;age<131;age++){
            DesktopMotion m=new DesktopMotion();
            m.drag(.85f,100+age,100);
            float s=m.scale,a=m.alpha,b=m.blur,d=m.dim;
            m.hold();m.release(0,0);
            assertEquals(s,m.scale,.00001);
            assertEquals(a,m.alpha,.00001);
            assertEquals(b,m.blur,.00001);
            assertEquals(d,m.dim,.00001);
            for(int i=1;i<=100;i++){
                s=m.scale;a=m.alpha;b=m.blur;d=m.dim;
                m.release(.01f*i,.01f*i);
                assertTrue(m.scale>=s && m.alpha>=a && m.blur<=b && m.dim<=d);
            }
            assertEquals(1,m.scale,0);
            assertEquals(1,m.alpha,0);
            assertEquals(0,m.blur,0);
            assertEquals(0,m.dim,0);
        }
    }
}
