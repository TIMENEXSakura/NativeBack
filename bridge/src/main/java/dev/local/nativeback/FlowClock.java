package dev.local.nativeback;

/**
 * Independent, frame-rate invariant gradient clock for About. Durations and
 * speed targets follow the phone profile. There is no dependency on a vendor runtime.
 */
final class FlowClock {
    private final double resting, peak, halfPeriod;
    private double time, velocity, speed, burst;
    private double direction=1, wall;
    private int previous;
    FlowClock(boolean dark){
        resting=dark?1.0:1.05;
        peak=dark?1.0:1.6;
        halfPeriod=dark?4:2.5;
        speed=resting;
    }
    float advance(double elapsed){
        if(!Double.isFinite(elapsed) || elapsed<=0)return (float)time;
        // Substeps keep the same spring response across 60, 90 and 120 Hz.
        double left=Math.min(.25,elapsed);
        while(left>1e-8) {
            double dt=Math.min(1./240,left);
            left-=dt;
            double omega=2*Math.PI/(burst>0?1.30:.60);
            double target=burst>0?peak:resting;
            velocity+=(omega*omega*(target-speed)-1.80*omega*velocity)*dt;
            speed+=velocity*dt;
            time+=direction*speed*dt;
            wall+=dt;
            if(wall>=120){wall-=120;direction=-direction;}
            int step=(int)Math.floor(time/halfPeriod);
            burst=step!=previous?.30:Math.max(0,burst-dt);
            previous=step;
        }
        return (float)time;
    }
    double speed(){return speed;}
}
