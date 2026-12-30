package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;
public class OverviewPolicyTest {
    @Test public void preferOnlyTheRegisteredAndConnectedHome() {
        for(int mask=0;mask<128;mask++){
            boolean stock=(mask&1)!=0, advertised=(mask&2)!=0, configured=(mask&4)!=0;
            boolean bound=(mask&8)!=0, verified=(mask&16)!=0, wantsMiui=(mask&32)!=0, miui=(mask&64)!=0;
            var c=OverviewPolicy.choose(stock,advertised,configured,bound,verified,wantsMiui,miui);
            if(stock)assertEquals(OverviewPolicy.STOCK,c.target);
            else if(advertised && configured && bound && verified) {
                assertEquals(OverviewPolicy.HOME,c.target);
                assertEquals(OverviewPolicy.READY,c.reason);
            } else {
                assertEquals(wantsMiui && miui?OverviewPolicy.XIAOMI:OverviewPolicy.AOSP,c.target);
                assertEquals(wantsMiui && !miui,c.fallbackMissing);
                assertNotEquals(OverviewPolicy.READY,c.reason);
            }
        }
    }
    @Test public void warningDistinguishesMissingFromInactive(){
        assertEquals(OverviewPolicy.NO_SERVICE,OverviewPolicy.choose(false,false,false,false,false,false,true).reason);
        assertEquals(OverviewPolicy.DIFFERENT_PROVIDER,OverviewPolicy.choose(false,true,false,true,true,false,true).reason);
        assertEquals(OverviewPolicy.DISCONNECTED,OverviewPolicy.choose(false,true,true,false,true,false,true).reason);
        assertEquals(OverviewPolicy.UNVERIFIED,OverviewPolicy.choose(false,true,true,true,false,false,true).reason);
    }
}
