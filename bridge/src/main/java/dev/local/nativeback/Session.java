package dev.local.nativeback;

/** One owner per gesture. No persistent coordinates or application history. */
final class Session {
    static final int START = 2, MOVE = 3, COMMIT = 4, CANCEL = 5;
    final int id, edge, type;
    final float downX, downY;
    float x, y;
    int moves;
    int terminal;
    boolean running;

    Session(int id, int edge, int type, float x, float y) {
        this.id=id; this.edge=edge; this.type=type;
        downX=this.x=x; downY=this.y=y;
    }

    static boolean valid(int type, int edge, float x, float y) {
        return (type == 2 || type == 3) && (edge == 0 || edge == 1)
                && Float.isFinite(x) && Float.isFinite(y)
                && Math.abs(x) < 16384 && Math.abs(y) < 16384;
    }

    static boolean fromResetStub(NullPointerException error) {
        StackTraceElement[] trace=error.getStackTrace();
        return trace.length>0 && "com.android.wm.shell.back.BackAnimationBackground".equals(trace[0].getClassName())
                && "resetStatusBarCustomization".equals(trace[0].getMethodName());
    }

    static boolean matchesProbe(int type, String pkg, String page) {
        return "dev.local.backprobe".equals(pkg)
                && ((type==2 && "dev.local.backprobe.Detail".equals(page))
                    || (type==3 && "dev.local.backprobe.Task".equals(page)));
    }

    boolean receive(int seq, int op, float px, float py) {
        if (id != seq || terminal != 0) return false;
        if (op == MOVE && valid(type, edge, px, py)) {
            moves++; x=px; y=py;
        } else if (op == COMMIT || op == CANCEL) {
            terminal = op;
        } else return false;
        return true;
    }
}
