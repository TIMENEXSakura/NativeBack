#pragma once
#include <cstdint>
#include <cstddef>
#include <cstring>

// Keep OEM swipe-up rendering, its real input ACK and every terminal decision.
// Only the two hold predicates may yield to the agreed SystemUI overview.
namespace home {
struct OverviewSite {
    const uint32_t* homeHold=nullptr;
    bool find(const uint32_t* p,size_t count){
        // isToHoldState -> isToHomeHoldState. Require the receiver load, null
        // check, leaf call/return, throw tail, and the independent callee frame.
        constexpr uint32_t entry[]={0xa9bf79fd,0xaa0f03fd,0xb8417020,0x8b1c8000,
            0x6b16001f,0x540000c0,0xaa0003e1,0x9400000c,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        constexpr uint32_t next[]={0xd4200000,0xa9bf79fd,0xaa0f03fd,0xd10021ef,0xf81f83a1};
        constexpr uint32_t test[]={0x37200160,0xf85f83a1,0x9400005d,0x37200060,0x910082c0,0x14000003};
        const uint32_t* match=nullptr;
        if(!p)return false;
        for(size_t i=0;i+31<count;i++){
            if(p[i]!=entry[0] || memcmp(p+i,entry,sizeof(entry)) ||
                    p[i+11]>>26!=0x25 || p[i+17]>>26!=0x25 ||
                    memcmp(p+i+18,next,sizeof(next)) || p[i+23]>>26!=0x25 ||
                    memcmp(p+i+24,test,sizeof(test))) continue;
            if(match)return false;
            match=p+i;
        }
        homeHold=match;
        return match!=nullptr;
    }
};
struct alignas(16) OverviewHold {
    void* original=nullptr;
    uint64_t expires=0;
    uint32_t appCount=0,homeCount=0,sideCount=0;
    void clear(){__atomic_store_n(&expires,uint64_t(0),__ATOMIC_RELEASE);}
    void arm(){
        uint64_t now,hz;
        asm volatile("mrs %0, cntfrq_el0\nisb\nmrs %1, cntvct_el0":"=r"(hz),"=r"(now));
        __atomic_store_n(&expires,now+hz*12,__ATOMIC_RELEASE);
    }
};
static_assert(offsetof(OverviewHold,expires)==8 && offsetof(OverviewHold,homeCount)==20 && offsetof(OverviewHold,sideCount)==24);
extern "C" {
__attribute__((visibility("hidden"))) OverviewHold nbOverview{};
void nbOverviewHomeHold();
}
}
