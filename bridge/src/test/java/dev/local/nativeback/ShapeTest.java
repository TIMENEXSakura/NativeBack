package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;

public final class ShapeTest {
    static final class Mock {
        private String f;
        private int a,b;
        private void x(float x,float y,int key,int edge,int display) {}
        private void k(boolean selected) {}
        private void y() {}
        private void z() {}
        private static void q(boolean selected) {}
    }
    @Test public void renamedMethodsUseExactDescriptor() throws Exception {
        assertEquals("x",Shape.method(Mock.class,"onBackMotion",void.class,
                float.class,float.class,int.class,int.class,int.class).getName());
        assertEquals("k",Shape.method(Mock.class,"setTriggerBack",void.class,boolean.class).getName());
        assertEquals("q",Shape.select(Mock.class,"old",true,void.class,boolean.class).getName());
    }
    @Test public void multipleCandidatesAreNeverGuessed() {
        assertThrows(NoSuchMethodException.class,()->Shape.method(Mock.class,"onThresholdCrossed",void.class));
        assertThrows(NoSuchFieldException.class,()->Shape.field(Mock.class,"missing",int.class));
    }
    @Test public void returnTypeIsChecked() {
        assertThrows(NoSuchMethodException.class,()->Shape.method(Mock.class,"k",boolean.class,boolean.class));
    }
    @Test public void exactNamesAndUniqueFields() throws Exception {
        assertEquals("y",Shape.method(Mock.class,"y",void.class).getName());
        assertEquals("a",Shape.field(Mock.class,"a",int.class).getName());
        assertEquals("f",Shape.field(Mock.class,"info",String.class).getName());
    }
}
