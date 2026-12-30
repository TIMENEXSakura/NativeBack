package dev.local.nativeback;
import static dev.local.nativeback.LauncherSurface.*;
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class LauncherSurfaceTest {
    private static final String PKG=AppPolicy.HOME;
    @Test public void workspaceAndEmbeddedOverviewUseTheOriginalChannel(){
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
