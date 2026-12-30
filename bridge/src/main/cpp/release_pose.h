#pragma once
#include <cstdint>
#include <cstddef>
#include <cmath>

namespace home {
// HomeMotion.MIN_SCALE minus 0.5% to allow pixel rounding when the
// physical preview bounds are passed back to the launcher.
inline constexpr float MinPreviewScale=.655f;
// This structure contains no handles to Dart objects. Positions, dimensions
// and radii are in physical display pixels, like SfAnimParamsBuilder.
struct alignas(16) ReleasePose {
    void* original;                                  // 0
    const uint32_t* fromPop;                         // 8
    const uint32_t* calls[7];                        // 16
    uint64_t until;                                  // 72
    uint64_t serial,confirmed,mask;                  // 80,88,96
    double start[7];                                 // 104
    double displayW,displayH;                        // 160
    uint64_t kind,reason;                            // 176,184
    uint64_t target,seeded;                          // 192,200
    int64_t ticket;                                  // 208
    uint64_t outer,localCount,localFirst,localLast;   // 216..240
    uint64_t scene;                                  // 248 (8=active, 1/2/4=applied)
    double endRect[4];                               // 256, logical pixels
    uint64_t localSkip;
    bool noSource() const {
        double e[4],w,h;
        for(int i=0;i<4;i++) __atomic_load(&endRect[i],&e[i],__ATOMIC_RELAXED);
        __atomic_load(&displayW,&w,__ATOMIC_RELAXED);
        __atomic_load(&displayH,&h,__ATOMIC_RELAXED);
        // The actual, adjusted destination produced by CheckRectHelper.
        // A missing launch record by itself is not proof of a missing icon.
        double dx=e[2]-e[0],dy=e[3]-e[1];
        return w>=320 && h>w && dx>1 && dy>dx && std::abs(dx*h/w-dy)<.2 &&
               std::abs(e[0]-7*dx)<.25 &&
               (std::abs(e[1]-4.5*dy)<.25 || std::abs(e[1]-7*dy)<.25);
    }
    // For real Recents transitions Shell creates the wrapper. Do not
    // adjust a different task on a delayed or duplicate bind.
    bool bind(int64_t session,int inner,int wrapper,uint64_t icon) {
        const auto end=__atomic_load_n(&until,__ATOMIC_ACQUIRE);
        if(!end || !session || inner<=0 || wrapper<=0 || inner==wrapper ||
            session!=__atomic_load_n(&ticket,__ATOMIC_ACQUIRE) ||
            icon!=__atomic_load_n(&serial,__ATOMIC_RELAXED) ||
            uint64_t(inner)!=__atomic_load_n(&target,__ATOMIC_RELAXED)) return false;
        uint64_t now;
        asm volatile("isb\nmrs %0,cntvct_el0":"=r"(now));
        uint64_t expected=0;
        if(now>end || !__atomic_compare_exchange_n(&seeded,&expected,3ULL,false,
                                                   __ATOMIC_ACQ_REL,__ATOMIC_RELAXED)) return false;
        __atomic_store_n(&outer,uint64_t(wrapper),__ATOMIC_RELEASE);
        return true;
    }
    void clear() {
        __atomic_store_n(&until,0,__ATOMIC_RELEASE);
        __atomic_store_n(&confirmed,0,__ATOMIC_RELAXED);
    }
    bool arm(uint64_t id,int width,int height,float x,float y,float w,float h,float radius,int layer=0,int64_t session=0,bool live=false) {
        clear();
        // A positive ticket is bound to a captured icon. For a passive
        // close Home selects its own target. Bind it to the unique layer
        // instead and invalidate it if a different launch starts.
        if(session<0 && (layer<=0 || session!=-int64_t(layer))) return false;
        if(session>0 && uint64_t(session)!=id) return false;
        if((!id && session>=0) || (id&1) || width<320 || height<=width || height>16384 ||
                !std::isfinite(x) || !std::isfinite(y) || !std::isfinite(w) ||
                !std::isfinite(h) || !std::isfinite(radius) ||
                w<MinPreviewScale*width || w>width+1 || h<(MinPreviewScale-.055f)*height || h>height+1 ||
                x< -1 || y< -1 || x+w>width+1 || y+h>height+1 ||
                radius<0 || radius>w*.5f) return false;
        double diagonal=std::hypot(double(w),double(h));
        double values[]={double(x)+.5*w,double(y)+.5*h,w,h,double(h)/w,
                         radius,radius/diagonal};
        for(int i=0;i<7;i++) __atomic_store(&start[i],&values[i],__ATOMIC_RELAXED);
        double dw=width,dh=height;
        __atomic_store(&displayW,&dw,__ATOMIC_RELAXED);
        __atomic_store(&displayH,&dh,__ATOMIC_RELAXED);
        __atomic_store_n(&serial,id,__ATOMIC_RELAXED);
        __atomic_store_n(&ticket,session?session:int64_t(id),__ATOMIC_RELAXED);
        __atomic_store_n(&target,layer>0?uint64_t(layer):0,__ATOMIC_RELAXED);
        double empty=0;
        for(auto& v:endRect) __atomic_store(&v,&empty,__ATOMIC_RELAXED);
        __atomic_store_n(&scene,live?8:0,__ATOMIC_RELAXED);
        __atomic_store_n(&outer,0,__ATOMIC_RELAXED);
        __atomic_store_n(&localCount,0,__ATOMIC_RELAXED);
        __atomic_store_n(&localSkip,0,__ATOMIC_RELAXED);
        __atomic_store_n(&localFirst,0,__ATOMIC_RELAXED);
        __atomic_store_n(&localLast,0,__ATOMIC_RELAXED);
        __atomic_store_n(&seeded,0,__ATOMIC_RELAXED);
        __atomic_store_n(&mask,0,__ATOMIC_RELAXED);
        __atomic_store_n(&kind,0,__ATOMIC_RELAXED);
        __atomic_store_n(&reason,0,__ATOMIC_RELAXED);
        uint64_t now,hz;
        asm volatile("mrs %0,cntfrq_el0\nisb\nmrs %1,cntvct_el0":"=r"(hz),"=r"(now));
        if(hz<1000) return false;
        __atomic_store_n(&until,now+hz*3/10,__ATOMIC_RELEASE);
        return true;
    }
};
static_assert(offsetof(ReleasePose,calls)==16 && offsetof(ReleasePose,until)==72 &&
    offsetof(ReleasePose,serial)==80 && offsetof(ReleasePose,confirmed)==88 &&
    offsetof(ReleasePose,mask)==96 && offsetof(ReleasePose,start)==104 &&
    offsetof(ReleasePose,displayW)==160 && offsetof(ReleasePose,kind)==176 &&
    offsetof(ReleasePose,reason)==184 && offsetof(ReleasePose,target)==192 &&
    offsetof(ReleasePose,seeded)==200 && offsetof(ReleasePose,ticket)==208 && offsetof(ReleasePose,outer)==216 && offsetof(ReleasePose,scene)==248 && offsetof(ReleasePose,endRect)==256 && sizeof(ReleasePose)==304);
struct SceneSetter {
    void* original;
    const uint32_t* after;
};
static_assert(sizeof(SceneSetter)==16);
extern "C" {
__attribute__((visibility("hidden"))) SceneSetter nbScene[3]{};
void nbShortcut();
void nbBlur();
void nbWallpaper();
__attribute__((visibility("hidden"))) ReleasePose nbPose{};
void nbStartValue();
}
}
