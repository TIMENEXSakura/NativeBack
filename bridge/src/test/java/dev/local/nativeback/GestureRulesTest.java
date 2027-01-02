package dev.local.nativeback;

import static org.junit.Assert.*;
import static dev.local.nativeback.GestureRules.*;
import org.junit.Test;

public final class GestureRulesTest {
    @Test public void edgeThreshold() {
        assertEquals(WAIT,direction(8,2,18,16,1));
        assertEquals(WAIT,direction(18,2,18,16,1));
        assertEquals(CLAIM,direction(19,2,18,16,1));
        assertEquals(CLAIM,direction(77,-28,18,124,1));
    }
    @Test public void yieldVerticalOrOutward() {
        assertEquals(DROP,direction(-31,3,18,45,1));
        assertEquals(WAIT,direction(17,20,18,45,1));
        assertEquals(DROP,direction(24,-51,18,45,1));
    }
    @Test public void yieldLongPressAndMultitouch() {
        assertEquals(DROP,direction(77,2,18,251,1));
        assertEquals(DROP,direction(77,2,18,51,2));
        assertEquals(DROP,direction(Float.NaN,2,18,30,1));
    }
    @Test public void onlyLandscapeNavBarHiddenIsRelaxed() {
        assertEquals(0x10000000L,edgeFlags(0x10000002L,2608,1200));
        assertEquals(0x10000002L,edgeFlags(0x10000002L,1200,2608));
        assertEquals(2,edgeFlags(2,0,0));
        assertEquals(2,edgeFlags(2,1200,1200));
        assertEquals(2,edgeFlags(2,1200,0));
        assertEquals(-3L,edgeFlags(-1L,2608,1200));
        for(int i=0;i<64;i++) if(i!=1) assertEquals(1L<<i,edgeFlags((1L<<i)|2,2608,1200));
    }
    @Test public void launcherSettingsWithoutClaimingTheLauncher(){
        String home="com.miui.home";
        for(String suffix:new String[]{".settings.MiuiHomeSettingActivity",".settings.SearchSettingsActivity",
                ".recents.settings.NavigationBarTypeActivity",".launcher.allapps.settings.CategorySettingActivity"}){
            assertTrue(allowed("enabled",home,home+suffix));
            assertFalse(allowed("trial",home,home+suffix));
            assertFalse(allowed("probe",home,home+suffix));
            assertFalse(launcherSettings("other",home+suffix));
        }
        for(String suffix:new String[]{".launcher.Launcher",".recents.RecentsActivity",
                ".recents.settings.GestureTutorialSettingActivity",".settings.SettingsSearchProvider",
                ".settingsfake.CustomActivity"})assertFalse(allowed("enabled",home,home+suffix));
    }
    @Test public void rollout() {
        assertFalse(allowed("probe","com.coolapk.market","test"));
        assertTrue(allowed("trial","com.coolapk.market","test"));
        assertFalse(allowed("trial","unrelated","test"));
        assertTrue(allowed("enabled","unrelated","test"));
        assertFalse(allowed("enabled","com.miui.home","test"));
        assertFalse(allowed("enabled","com.android.systemui","test"));
        assertFalse(allowed("probe","dev.local.backprobe","dev.local.backprobe.Demo"));
        assertTrue(allowed("probe","dev.local.backprobe","dev.local.backprobe.Observer"));
        assertTrue(allowed("probe","dev.local.backprobe","dev.local.backprobe.Root"));
    }
    @Test public void immersivePortraitOnlyDropsHiddenFlagInForceMode(){
        assertEquals(0x840L,edgeFlags(0x842L,1200,2608,true));
        assertEquals(0x842L,edgeFlags(0x842L,1200,2608,false));
        assertEquals(2L,edgeFlags(2L,0,0,true));
    }
    @Test public void instantReleaseNeverRetargets(){
        long a=(1L<<32)+42,b=a+1;
        assertTrue(sameReleaseTarget(a,a,a,true,true,true));
        assertFalse(sameReleaseTarget(a,a,b,true,true,true));
        assertFalse(sameReleaseTarget(a,b,b,true,true,true));
        assertFalse(sameReleaseTarget(a,a,a,false,true,true));
        assertFalse(sameReleaseTarget(a,a,a,true,false,true));
        assertFalse(sameReleaseTarget(a,a,a,true,true,false));
        assertFalse(sameReleaseTarget(0,0,0,true,true,true));
    }
}
