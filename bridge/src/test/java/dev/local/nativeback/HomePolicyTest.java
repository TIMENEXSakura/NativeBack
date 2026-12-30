package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;
public final class HomePolicyTest {
    private static final String STOCK=HomePolicy.STOCK,OTHER="example.home";
    @Test public void visibleLauncherOwnsMixedRoot(){
        assertTrue(HomePolicy.stockTarget(STOCK,OTHER));
        assertFalse(HomePolicy.stockTarget(OTHER,STOCK));
        assertTrue(HomePolicy.stockTarget(null,STOCK));
        assertFalse(HomePolicy.stockTarget(null,null));
        assertFalse(HomePolicy.stockTarget(null,OTHER));
    }
    @Test public void requiresUnambiguousRealRole(){
        assertTrue(HomePolicy.independent(true,true,true,OTHER,OTHER,true));
        for(String role:new String[]{null,"",STOCK,"android","com.android.systemui","com.android.settings"}){
            assertFalse(HomePolicy.independent(true,true,true,role,role,true));
            assertFalse(HomePolicy.independent(true,true,true,OTHER,role,true));
            assertFalse(HomePolicy.independent(true,true,true,role,OTHER,true));
        }
    }
    @Test public void optInGlobalOwnerHealthyAllRequired(){
        for(int m=0;m<16;m++)assertEquals(m==15,HomePolicy.independent(
                (m&1)!=0,(m&2)!=0,(m&4)!=0,OTHER,OTHER,(m&8)!=0));
    }
    @Test public void navSettingRecoveryIsBounded(){
        assertTrue(HomePolicy.protect(true,true,true,-1));
        assertTrue(HomePolicy.protect(true,false,true,2300));
        assertFalse(HomePolicy.protect(true,false,true,2301));
        assertFalse(HomePolicy.protect(true,false,true,-1));
        assertFalse(HomePolicy.protect(false,true,true,0));
        assertFalse(HomePolicy.protect(true,true,false,0));
    }
    @Test public void displayAndTaskIsolation(){
        assertTrue(HomePolicy.validDisplayTask(0,0,1,1,8));
        assertTrue(HomePolicy.validDisplayTask(0,0,1,2,3));
        assertFalse(HomePolicy.validDisplayTask(0,0,1,2,-1));
        assertFalse(HomePolicy.validDisplayTask(0,0,1,3,1));
        assertFalse(HomePolicy.validDisplayTask(0,0,5,1,8));
        assertFalse(HomePolicy.validDisplayTask(0,1,1,1,8));
        assertFalse(HomePolicy.validDisplayTask(999,0,1,1,8));
    }
    @Test public void noGestureInShadeKeyguardOrPinnedTask(){
        assertTrue(HomePolicy.allowBottom(0L));
        assertTrue(HomePolicy.allowBottom(2L));
        for(int bit:new int[]{0,2,3,6,7,8,9,11,14,21,27,30,31,35,37})
            assertFalse(HomePolicy.allowBottom(1L<<bit));
    }
}
