package dev.local.nativeback;
import static dev.local.nativeback.LauncherSurface.*;
import static org.junit.Assert.*;
import org.junit.Test;

public final class LauncherSurfaceTest {
    private static final String PKG=AppPolicy.HOME;
    @Test public void onlyThePhysicalBottomCanAskToKeepTheOriginalStream(){
        assertTrue(bottomRequest(0,431,431));
        assertTrue(bottomRequest(0,431,444));
        assertFalse(bottomRequest(1,431,431)); // pre-upgrade side recognizer
        assertFalse(bottomRequest(-1,431,431));
        assertFalse(bottomRequest(0,0,1));
        assertFalse(bottomRequest(0,431,430));
    }
    @Test public void forcedSideSwipesIncludeWorkspaceAndOverviewOnlyOnStockRoute(){
        for(int surface:new int[]{HOME,OVERVIEW}){
            assertTrue(systemEdge(surface,true,false));
            assertFalse(systemEdge(surface,false,false));
            assertFalse(systemEdge(surface,true,true));
        }
        assertFalse(systemEdge(APP,true,false));
        assertFalse(systemEdge(-1,true,false));
    }
    @Test public void launchHandoffOnlyAcceptsPrimaryUserWithValidTask(){
        assertTrue(canConfirm(true,false,1L<<32)); // zero is a valid task id
        assertTrue(canConfirm(true,false,(1L<<32)|42));
        assertFalse(canConfirm(true,false,0));
        assertFalse(canConfirm(true,false,(1L<<32)|0xffffffffL));
        assertFalse(canConfirm(true,false,(2L<<32)|42));
        assertFalse(canConfirm(false,false,(1L<<32)|42));
        assertFalse(canConfirm(true,true,(1L<<32)|42));
    }
    @Test public void workspaceAndEmbeddedOverviewRetainNativeBottomOnly(){
        assertEquals(HOME,resolve(PKG,"obf.Host",0,0,2,false,false));
        assertEquals(HOME,resolve(PKG,"obf.Host",0,0,1,true,false));
        assertEquals(OVERVIEW,resolve(PKG,"obf.Multitask",0,0,3,false,false));
        assertEquals(OVERVIEW,resolve(PKG,"obf.Multitask",0,0,1,false,true));
    }
    @Test public void settingsRemainUnderSystemUiEvenWhenHostedByTheHomeTask(){
        for(String cls:new String[]{"com.miui.home.settings.HomeSettingsActivity",
                "com.miui.home.recents.settings.RecentsSettingsActivity",
                "com.miui.home.launcher.allapps.settings.DrawerActivity"})
            assertEquals(APP,resolve(PKG,cls,0,0,2,false,false));
    }
    @Test public void denyUnrelatedAppsProfilesAndDisplays(){
        assertEquals(APP,resolve(PKG,"obf.Other",0,0,1,false,false));
        assertEquals(APP,resolve("third.party","obf.Host",0,0,2,true,true));
        assertEquals(APP,resolve(PKG,"obf.Host",999,0,2,true,false));
        assertEquals(APP,resolve(PKG,"obf.Host",0,1,3,false,true));
        assertEquals(APP,resolve(PKG,null,0,0,3,true,true));
    }
}
