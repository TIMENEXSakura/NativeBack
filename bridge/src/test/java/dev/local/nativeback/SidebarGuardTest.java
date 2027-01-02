package dev.local.nativeback;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SidebarGuardTest {
    @Test public void onlyLiveTrustedHandle() {
        String title="73061b2 DockAssistantView";
        assertTrue(SidebarGuard.matches(title,0,true,true,true));
        assertTrue(SidebarGuard.matches("DockAssistantView",0,true,true,true));
        assertFalse(SidebarGuard.matches(title,1,true,true,true));
        assertFalse(SidebarGuard.matches(title,0,false,true,true));
        assertFalse(SidebarGuard.matches(title,0,true,false,true));
        assertFalse(SidebarGuard.matches(title,0,true,true,false));
        assertFalse(SidebarGuard.matches("AnotherDockAssistantView",0,true,true,true));
        assertFalse(SidebarGuard.matches(null,0,true,true,true));
    }
}
