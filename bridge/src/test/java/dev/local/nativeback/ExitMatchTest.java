package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;

public class ExitMatchTest {
    @Test public void realPair(){
        assertTrue(ExitMatch.full(3,2,1));
        assertTrue(ExitMatch.full(2,4,1));
        assertTrue(ExitMatch.layer(false,45284,45284,88,88,2,0xa020000));
        assertTrue(ExitMatch.layer(true,44484,44484,86,86,3,0x2120001));
        assertTrue(ExitMatch.leashes(45284,45309));
    }
    @Test public void unrelatedClose(){
        assertFalse(ExitMatch.full(9,2,1));
        assertFalse(ExitMatch.full(3,13,1));
        assertFalse(ExitMatch.full(3,2,2));
        assertFalse(ExitMatch.layer(true,44484,44484,86,86,3,0x2100001));
        assertFalse(ExitMatch.layer(true,44484,44484,86,99,3,0x2120001));
        assertFalse(ExitMatch.layer(false,45284,45285,88,88,2,0xa020000));
        assertFalse(ExitMatch.layer(false,45284,45284,88,88,2,0xa020100));
        assertFalse(ExitMatch.layer(false,45284,45284,88,88,3,0xa020000));
        assertFalse(ExitMatch.leashes(45284,45284));
        assertFalse(ExitMatch.leashes(-1,2));
    }
    @Test public void embeddedActivityStaysInItsTask(){
        assertTrue(ExitMatch.full(4,4,1));
        assertTrue(ExitMatch.embedded(0x20600,4,4,true,88,-1,0));
        assertTrue(ExitMatch.embedded(0x20600,4,4,false,88,88,0));
        assertFalse(ExitMatch.embedded(0x20600,4,4,false,88,-1,0));
        assertFalse(ExitMatch.embedded(0x20600,4,4,true,88,89,0));
        assertFalse(ExitMatch.embedded(0x20600,4,2,true,88,88,0));
        assertFalse(ExitMatch.embedded(0x20600,4,4,true,88,88,1));
        assertFalse(ExitMatch.embedded(0x20200,4,4,true,88,88,0));
        assertFalse(ExitMatch.embedded(0x600,4,4,true,88,88,0));
    }
    @Test public void retainStandaloneMiuiElements(){
        assertTrue(ExitMatch.element(0x80000000,4,106,102,103,102,102,1200,2608));
        assertFalse(ExitMatch.element(0x80000020,4,106,102,103,102,102,1200,2608));
        assertFalse(ExitMatch.element(0x80000000,3,106,102,103,102,102,1200,2608));
        assertFalse(ExitMatch.element(0x80000000,4,103,102,103,102,102,1200,2608));
        assertFalse(ExitMatch.element(0x80000000,4,106,102,103,1400,102,1200,2608));
    }
    @Test public void noRotationOrSplit(){
        assertTrue(ExitMatch.bounds(1200,2608,0,0,1200,2608,-1,0));
        assertFalse(ExitMatch.bounds(1200,2608,0,0,1200,2608,1,0));
        assertFalse(ExitMatch.bounds(1200,2608,0,0,1200,1304,0,0));
        assertFalse(ExitMatch.bounds(1200,2608,60,0,1200,2608,0,0));
    }
}
