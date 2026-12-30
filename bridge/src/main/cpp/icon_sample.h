#pragma once
#include "release_pose.h"
#include <cstdint>
#include <cstddef>
#include <cstring>
#include <time.h>
#include <cmath>

namespace home {
struct alignas(16) IconSample {
    uint64_t serial;
    const uint32_t* from;
    void* original;
    uint64_t rectClass,ticks,reason;
    uint64_t values[8];
};
static_assert(sizeof(IconSample)==112 && offsetof(IconSample,from)==8
        && offsetof(IconSample,original)==16 && offsetof(IconSample,rectClass)==24
        && offsetof(IconSample,ticks)==32 && offsetof(IconSample,reason)==40
        && offsetof(IconSample,values)==48);
// The launcher's primary engine is 0. Only publish the boolean from the
// two verified lifecycle branches. No runtime pointer escapes the call.
struct FrameSignal {
    void* original;
    const uint32_t *enable,*disable;
    uint64_t state; // 0: unknown, 1: disabled, 2: enabled
    int current() const {return int(__atomic_load_n(&state,__ATOMIC_ACQUIRE));}
};
static_assert(offsetof(FrameSignal,state)==24);
extern "C" {
__attribute__((visibility("hidden"))) FrameSignal nbFrames{};
void nbObserveFrames();
__attribute__((visibility("hidden"))) IconSample nbIconState{};
void nbObserveIcon();
}
struct IconCopy {
    uint64_t serial=0;
    int64_t time=0;
    int reason=-1;
    float values[8]{};

    bool read(const IconSample& src){
        auto id=__atomic_load_n(&src.serial,__ATOMIC_ACQUIRE);
        if(!id || (id&1)) return false;
        auto captured=__atomic_load_n(&src.ticks,__ATOMIC_RELAXED);
        reason=int(__atomic_load_n(&src.reason,__ATOMIC_RELAXED));
        for(int i=0;i<8 && !reason;i++){
            auto u=__atomic_load_n(&src.values[i],__ATOMIC_RELAXED);
            double v;
            memcpy(&v,&u,8);
            if(!std::isfinite(v) || v< -16384 || v>16384) {reason=3;break;}
            values[i]=float(v);
        }
        __atomic_thread_fence(__ATOMIC_ACQUIRE);
        if(id!=__atomic_load_n(&src.serial,__ATOMIC_RELAXED) || !captured) return false;
        serial=id;
        uint64_t now,frequency;
        timespec boot{};
        if(clock_gettime(CLOCK_BOOTTIME,&boot)!=0) return false;
        asm volatile("mrs %0, cntfrq_el0\nisb\nmrs %1, cntvct_el0":"=r"(frequency),"=r"(now));
        if(frequency<1000 || now<captured || now-captured>frequency*24*60*60) return false;
        time=boot.tv_sec*1000LL+boot.tv_nsec/1000000-int64_t((now-captured)*1000/frequency);
        return time>0;
    }
};
}
