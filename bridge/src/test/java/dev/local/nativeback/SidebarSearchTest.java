package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;
public final class SidebarSearchTest {
    @Test public void onlySecurityCenterUi(){
        assertTrue(SidebarSearch.matches("com.miui.securitycenter:ui","com.miui.securitycenter"));
        assertFalse(SidebarSearch.matches("com.miui.securitycenter","com.miui.securitycenter"));
        assertFalse(SidebarSearch.matches("com.miui.securitycenter:ui","android"));
    }
    @Test public void onlySearchDown(){
        Object field=new Object();
        assertTrue(SidebarSearch.target(field,field,0));
        assertFalse(SidebarSearch.target(field,new Object(),0));
        assertFalse(SidebarSearch.target(null,null,0));
        assertFalse(SidebarSearch.target(field,field,1));
        assertFalse(SidebarSearch.target(field,field,2));
    }
}
