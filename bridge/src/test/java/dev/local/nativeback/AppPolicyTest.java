package dev.local.nativeback;

import static org.junit.Assert.*;
import org.junit.Test;

public class AppPolicyTest {
    private static final String ID=AppPolicy.identity(10387,1720000111000L);
    @Test public void optInRequiresExplicitSelectionAndExactInstall(){
        String grant=AppPolicy.nativeGrant(ID);
        assertTrue(AppPolicy.allows(grant,ID));
        assertTrue(AppPolicy.candidate(grant,10387));
        assertFalse(AppPolicy.candidate(grant,1038));
        assertFalse(AppPolicy.allows(grant+"0",ID));
        assertFalse(AppPolicy.allows(grant,AppPolicy.identity(10387,1720000111001L)));
        assertFalse(AppPolicy.allows(grant,AppPolicy.identity(10388,1720000111000L)));
        assertFalse(AppPolicy.allows(null,ID));
        assertFalse(AppPolicy.allows("",ID));
        assertFalse(AppPolicy.allows("native/",null));
        assertFalse(AppPolicy.allows("native/",""));
    }
    @Test public void oldSelectionsCannotBeBroadened(){
        for(String opt:new String[]{"s/"+ID,"a/"+ID}){
            assertTrue(AppPolicy.legacy(opt,ID));
            assertFalse(AppPolicy.allows(opt,ID));
            assertFalse(AppPolicy.candidate(opt,10387));
            assertFalse(AppPolicy.legacy(opt,ID+"0"));
        }
        assertFalse(AppPolicy.legacy(AppPolicy.nativeGrant(ID),ID));
    }
    @Test public void flagsAndWarningsNeverBecomeAuthorization(){
        for(String app:new String[]{"com.tencent.mobileqq","com.tencent.mm","com.ss.android.ugc.aweme",
                "com.tencent.qqmusic","com.netease.cloudmusic","tv.danmaku.bili"}){
            assertTrue(AppPolicy.WARN.contains(app));
            assertTrue(AppPolicy.selectable(app,10387,false));
            assertFalse(AppPolicy.allows(AppPolicy.key(app),ID));
        }
        assertTrue(AppPolicy.selectable("org.sample.reader",10387,false));
        assertFalse(AppPolicy.WARN.contains("org.sample.reader"));
    }
    @Test public void excludesSystemOtherUsersAndIsolatedProcesses(){
        for(String p:new String[]{AppPolicy.UI,AppPolicy.MODULE,AppPolicy.HOME,
                "android","com.android.settings","com.android.permissioncontroller","a.b:service"})
            assertFalse(AppPolicy.selectable(p,10387,false));
        for(int uid:new int[]{0,1000,9999,99000,110387,99910387})
            assertFalse(AppPolicy.selectable("org.sample.reader",uid,false));
        assertFalse(AppPolicy.selectable("org.sample.reader",10387,true));
    }
    @Test public void windowMustBelongToSameProcessAndUid(){
        assertTrue(AppPolicy.ownsWindow("a.b",10387,"a.b",10387));
        assertFalse(AppPolicy.ownsWindow("a.b",10387,"a.c",10387));
        assertFalse(AppPolicy.ownsWindow("a.b",10387,"a.b",10388));
        assertFalse(AppPolicy.ownsWindow("a.b",10387,null,10387));
    }
    @Test public void approvalRequiresFreshRequestScopeAndIdentity(){
        for(int i=0;i<8;i++)assertEquals(i==7,
                AppPolicy.approved("a.b",(i&1)!=0,(i&2)!=0,(i&4)!=0,ID,ID));
        assertFalse(AppPolicy.approved("a.b",true,true,true,ID,ID+"0"));
        assertFalse(AppPolicy.approved(null,true,true,true,ID,ID));
        assertFalse(AppPolicy.approved("a.b",true,true,true,null,null));
    }
}
