package dev.local.nativeback;

import org.junit.Test;
import static dev.local.nativeback.GestureStyle.Option.*;
import static org.junit.Assert.*;

public final class BallToneTest {
    @Test public void primaryStatusIconsOnlySeedAStableContrast() {
        assertEquals(Boolean.FALSE,BallTone.fromDarkIcons(0f));
        assertEquals(Boolean.TRUE,BallTone.fromDarkIcons(1f));
        for(float value:new float[]{-.1f,.45f,.5f,.55f,1.1f,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertNull(BallTone.fromDarkIcons(value));
        }
    }

    @Test public void majorityWinsForEveryBlackWhiteArrangement() {
        for (int mask=0; mask < (1 << BallTone.COUNT); ++mask) {
            int bright=Integer.bitCount(mask);
            boolean expected=bright > BallTone.COUNT/2;
            for (int order : new int[]{1,4,8}) {
                BallTone vote=new BallTone();
                for (int i=0;i<BallTone.COUNT;++i) {
                    int index=i*order%BallTone.COUNT;
                    vote.add(index, (mask & (1 << index)) == 0 ? .05f : .95f);
                    Boolean decision=vote.bright();
                    if (i < 4) assertNull(decision);
                    if (decision!=null) assertEquals(expected,decision.booleanValue());
                }
                assertTrue(vote.full());
                assertEquals(Boolean.valueOf(expected),vote.bright());
            }
        }
    }

    @Test public void proportionBeatsTheAverageOfALargeHighlight() {
        BallTone vote=new BallTone();
        for(int i=0;i<4;i++) vote.add(i,1f);
        for(int i=4;i<8;i++) vote.add(i,.36f);
        assertNull(vote.bright());
        vote.add(8,.36f);
        assertEquals(Boolean.FALSE,vote.bright());
    }

    @Test public void unresolvedGreyFallsBackAndTiesRequireAVisibleDifference() {
        for(float v:new float[]{.45f,.49f,.5f,.51f,.55f}){
            BallTone grey=new BallTone();
            for(int i=0;i<BallTone.COUNT;i++)grey.add(i,v);
            assertTrue(grey.full());
            assertNull(grey.bright());
        }
        for(int side:new int[]{0,1}) {
            BallTone tie=new BallTone();
            for(int i=0;i<4;i++)tie.add(i,side==1?1f:.60f);
            for(int i=4;i<8;i++)tie.add(i,side==1?.40f:0f);
            assertNull(tie.bright());
            tie.add(8,.5f);
            assertEquals(Boolean.valueOf(side==1),tie.bright());
        }
    }

    @Test public void invalidAndDuplicateResultsNeverVoteTwice() {
        BallTone vote=new BallTone();
        for(float value:new float[]{Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY,1.01f,-.01f})
            for(int i=0;i<BallTone.COUNT;i++) vote.add(i,value);
        for(int i=-1;i<=3;i++)vote.add(i,1f);
        for(int i=0;i<40;i++) { vote.add(i%4,1f); vote.add(BallTone.COUNT+i,1f); }
        assertNull(vote.bright());
        assertFalse(vote.full());
        for(int i=0;i<BallTone.COUNT;i++) vote.add(i,0f);
        assertTrue(vote.full());
        assertEquals(Boolean.FALSE,vote.bright());
    }

    @Test public void automaticIsIndependentForOrdinaryAndWaterDrop() {
        int[] raw=new int[GestureStyle.Option.values().length];
        raw[RIM.ordinal()]=70;
        raw[FILL_FADE.ordinal()]=100;
        for(int glass=0;glass<=1;glass++)
            for(int palette=0;palette<=GestureStyle.MONO_AUTO;palette++)
                for(int direction=0;direction<=2;direction++) {
                    raw[PALETTE.ordinal()]=palette;
                    raw[LIQUID.ordinal()]=glass;
                    raw[INVERT.ordinal()]=direction;
                    GestureStyle style=new GestureStyle(raw);
                    boolean automatic=glass==1 ? direction==2 : palette==GestureStyle.MONO_AUTO;
                    assertEquals(automatic,style.automatic());
                    for(boolean night:new boolean[]{true,false}) {
                        assertEquals(0,style.fillAlpha(1f));
                        if(automatic) {
                            assertTrue(style.monochrome());
                            assertTrue(style.rimAlpha(1f)>0);
                            assertEquals(!night,style.whiteBase(night,null));
                            assertTrue(style.whiteBase(night,true));
                            assertFalse(style.whiteBase(night,false));
                        } else {
                            assertEquals(style.whiteBase(night),style.whiteBase(night,true));
                            assertEquals(style.whiteBase(night),style.whiteBase(night,false));
                        }
                    }
                }
    }
}
