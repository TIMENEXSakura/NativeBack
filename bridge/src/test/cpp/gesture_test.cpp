// Host test of the production packet queue and drag parameters. No device libraries.
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include "drag_targets.h"
namespace home {
#include "quickstep_frames.h"
}
using namespace home;

static Packet frame(int64_t id, int64_t time, int action, int flags=ACCEPT) {
    Packet p{};
    p.down = id;
    p.time = time;
    p.action = action;
    p.flags = flags;
    return p;
}

static void testQueue() {
    StreamFrames q;
    Packet first = frame(1, 1, DOWN);
    Packet second = frame(1, 2, MOVE);
    q.add(second);
    assert(!q.find(second));
    q.add(first);
    assert(q.find(first) && !q.superseded(second));
    for (int i=2; i<=50; ++i) q.add(frame(1, i, MOVE));
    assert(!q.find(second) && q.superseded(second));
    Packet last = frame(1, 50, MOVE);
    Packet sameTime = frame(1, 50, UP);
    assert(q.find(last) && !q.find(sameTime));
    q.add(frame(1, 50, MOVE, ACCEPT | TRACKING));
    assert(q.find(last) && last.flags == (ACCEPT | TRACKING));
    q.add(frame(53, 53, DOWN, 0));
    q.add(frame(1, 54, MOVE));
    assert(!q.find(last) && q.superseded(last));
    assert(q.superseded(frame(53, 54, MOVE)));
    q.clear();
    assert(!q.find(last) && !q.count && !q.owner);
}

static void testDrag() {
    DragParams p;
    p.begin(0,1200,2608);
    assert(p.horizontal>0 && p.vertical==.3125);
    p.follow(1000,2608);
    const auto y = p.followY;
    assert(y>0 && y<.35);
    p.follow(-1000,2608);
    assert(p.followY == -y);
    p.follow(NAN,2608);
    assert(p.followY == 0);
    p.begin(1,1200,2608);
    assert(p.horizontal<0 && p.followY==0);
    p.configure(0, 0, 0); // old peer
    p.configure(65536+256*115+141, 0, 55); // invalid low byte
    p.configure(NAN, 0, 55);
    assert(p.reachGain == 1 && p.horizontal==-.40625);
    for(int i=0; i<=1000; ++i) {
        float t = float(i) / 1000;
        assert(p.displacement(t,1200,2608)==DragParams::travel(t,1200,2608));
    }
    p.configure(65536+256*120+80, 0, 55);
    assert(std::abs(p.horizontal+.4875)<1e-9 && p.vertical==.25);
    assert(p.followGain==0 && p.curveGain==0 && p.blurStrength==0);
    assert(std::abs(p.displacement(.5f,1200,2608)-323.4)<.001);
    p.begin(0,2608,1200);
    p.configure(65536, 256*130+150, 256*110+110);
    assert(p.horizontal==0 && p.vertical==0 && p.followGain==1.3);
    float previous=0;
    for(int i=0; i<=1000; ++i) {
        float result=p.displacement(float(i)/1000,2608,1200);
        assert(result>=previous && result<=607.201f);
        previous=result;
    }
    assert(std::abs(previous-607.2)<.001);
}

int main() {
    testQueue();
    testDrag();
    std::puts("NativeBack frame queue and drag tests passed.");
}
