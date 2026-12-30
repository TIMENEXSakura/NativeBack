#pragma once
#include <cstdint>
#include <cstddef>
#include <cstring>
#include "overview_hold.h"

namespace home {
// Resolve the Home app gesture decision, not a global Flutter animation.
// Verify the dispatcher's enum switch as well as both existing pool loads.
// Reject ambiguous snapshots and any change in the Dart register contract.
struct ChoiceSite {
    const uint32_t *up=nullptr,*hold=nullptr,*from=nullptr;
    bool find(const uint32_t* p,size_t n){
        if(!p || n<300)return false;
        ChoiceSite site{};
        constexpr uint32_t app[]={0xa9bf79fd,0xaa0f03fd,0xd100c1ef,0xaa0303e0,
            0xf81e83a3,0xaa0103e3,0xf81f83a1,0xf81f03a2,0xb8417061,0x8b1c8021,
            0x6b16003f,0x54000fe0};
        constexpr uint32_t choice[]={0xa9bf79fd,0xaa0f03fd,0xd10021ef,0xaa0103e0,
            0xf81f83a1,0xb8467001,0x8b1c8021,0x6b16003f,0x540000a0,0xaa0103e0,
            0xaa1d03ef,0xa8c179fd,0xd65f03c0,0xaa0003e1};
        constexpr uint32_t first[]={0x91417360,0xf9422800,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        constexpr uint32_t back[]={0x91417360,0xf9423400,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        constexpr uint32_t cases[]={0xf85e03a0,0xf8407001,0xf1000c3f,0x540003ec,0xf100043f,
            0x540001ac,0xf100003f,0x5400010c,0xf85f83a1};
        constexpr uint32_t holdQuery[]={0xb847b001,0x8b1c8021};
        constexpr uint32_t holdFalse[]={0x372000a0,0x9100c2c0,0xaa1d03ef,0xa8c179fd,
            0xd65f03c0,0xf85f83a0,0xb8417001,0x8b1c8021,0x6b16003f,0x540000a0,
            0x9400000c,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        for(size_t i=0;i+160<n;i++){
            if(p[i]!=0xa9bf79fd || p[i+1]!=0xaa0f03fd)continue;
            if(p[i+2]==0xd10021ef && p[i+3]==0xf81f83a1 && p[i+4]==0xf9403f40 &&
                    !memcmp(p+i+11,holdQuery,sizeof(holdQuery)) &&
                    !memcmp(p+i+14,holdFalse,sizeof(holdFalse)) &&
                    p[i+36]==0xa9bf79fd && p[i+41]==0x94000009){
                if(site.hold)return false;
                site.hold=p+i;
            }
            if(p[i+2]!=0xd100c1ef || memcmp(p+i,app,sizeof(app)) ||
                memcmp(p+i+42,cases,sizeof(cases)) || p[i+12]>>26!=0x25 ||
                p[i+51]>>26!=0x25 || p[i+55]>>26!=0x25 || p[i+58]>>26!=0x25)continue;
            int32_t delta=int32_t(p[i+12]&0x3ffffffu);
            if(delta&0x2000000)delta-=0x4000000;
            ptrdiff_t k=ptrdiff_t(i)+12+delta;
            if(k<0 || size_t(k)+66>=n || memcmp(p+k,choice,sizeof(choice)) ||
               memcmp(p+k+16,first,sizeof(first)) || memcmp(p+k+40,back,sizeof(back)))continue;
            if(site.up)return false;
            site.up=p+k;site.from=p+i+13;
        }
        if(!site.up || !site.hold || !site.from)return false;
        *this=site;
        return true;
    }
};
struct alignas(16) HomeChoice {
    void *original=nullptr,*hold=nullptr;
    const uint32_t* from=nullptr;
    uint64_t until=0;
    uint32_t phase=0,stops=0,homes=0,restores=0,errors=0;
    void set(int value){
        uint64_t now,speed;
        asm volatile("mrs %0, cntfrq_el0\nisb\nmrs %1, cntvct_el0":"=r"(speed),"=r"(now));
        const uint64_t expire=value==1 ? now+speed*13 : value?now+speed*3/4:0;
        __atomic_store_n(&until,expire,__ATOMIC_RELEASE);
        __atomic_store_n(&phase,uint32_t(value),__ATOMIC_RELEASE);
    }
};
static_assert(offsetof(HomeChoice,phase)==32 && offsetof(HomeChoice,errors)==48);
extern "C" {
__attribute__((visibility("hidden"))) HomeChoice nbChoice{};
void nbSideTarget();
void nbSideNoHold();
}
}
