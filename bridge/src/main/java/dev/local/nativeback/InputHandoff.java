package dev.local.nativeback;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** The input looper never waits for a UI frame. Overload cancels the entire
 * queue once, without replaying old gestures or claiming a newer pointer. */
final class InputHandoff {
    static final int LIMIT = 16;
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicBoolean resetting = new AtomicBoolean();
    // Object identity separates even two gestures starting in the same
    // millisecond. Release the physical contact on the input thread. This
    // never ends an already claimed gesture until its real terminal is delivered.
    static final class Contact {
        final long down;
        volatile boolean held = true;
        Contact(long down) { this.down=down; }
    }
    private volatile Contact latest;
    private volatile int peak, resets;

    // Exactly one looper gets each event. A failed replacement means the
    // UI already took the event, so the producer must enqueue a new one.
    static final class Move<T> {
        private final Object area;
        private final long down;
        private final AtomicReference<T> value;
        Move(Object area,long down,T initial){
            this.area=area;
            this.down=down;
            value=new AtomicReference<>(initial);
        }
        T replace(Object area,long down,T next){
            if(this.area!=area || this.down!=down)return null;
            T old=value.get();
            return old!=null && value.compareAndSet(old,next) ? old : null;
        }
        T take(){return value.getAndSet(null);}
    }

    boolean behind(){return pending.get()>=3;}
    Contact down(long time) {
        Contact old=latest;
        if(old!=null)old.held=false;
        Contact contact=new Contact(time);
        latest=contact;
        return contact;
    }
    void finish(Contact contact) { if(contact!=null)contact.held=false; }
    boolean canClaim(Contact contact) {
        return contact!=null && contact.down>0 && contact==latest && contact.held && !resetting.get();
    }
    boolean reserve() {
        if (resetting.get()) return false;
        int n = pending.incrementAndGet();
        if (n > LIMIT || resetting.get()) {
            pending.decrementAndGet();
            return false;
        }
        peak = Math.max(peak, n);
        return true;
    }
    void release() { pending.decrementAndGet(); }
    boolean reset() {
        if (!resetting.compareAndSet(false, true)) return false;
        latest = null;
        resets++;
        return true;
    }
    boolean dropping() { return resetting.get(); }
    void resume() { resetting.set(false); }
    String report() { return "inputQueue=" + pending.get() + "," + peak + "," + resets; }
}
