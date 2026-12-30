#pragma once
#include "edge_match.h"

namespace home {
// Xiaomi Home builds a separate animation surface around the Change leash.
// Require both known ways to enter setup, the independent reset of the child
// and the common position setter. The original two callers ignore the return.
struct LeashSite {
    const uint32_t* entry=nullptr;
    const uint32_t* afterWrap=nullptr;
    const uint32_t* afterDirect=nullptr;

    static bool match(const HomeImage& image,LeashSite& result) {
        const auto* code=image.code;
        const size_t size=image.words;
        if(!code || size<512) return false;
        constexpr uint32_t start[]={
             0xd10243ff,0x6d0223e9,0xa9037bfd,0xa9046ffc,0xa90567fa,0xa9065ff8,
             0xa90757f6,0xa9084ff4,0x9100c3fd,0xf90003e0,0xaa0303e0,0x2a0503fa,
             0xaa0403f4,0xaa0303f7,0x2a0203f6,0xaa0103f5};
        constexpr uint32_t move[]={0xf94003e1,0xaa1403e0,0x4b130129,0x4b080148,
                                    0x1e220120,0x1e220101};
        constexpr uint32_t end[]={0xa9484ff4,0xa94757f6,0xa9465ff8,0xa94567fa,0xa9446ffc,
                                  0xa9437bfd,0x6d4223e9,0x910243ff,0xd65f03c0};
        auto target=[&](size_t i)->ptrdiff_t{
            if(i>=size || (code[i]>>26)!=0x25) return -1;
            ptrdiff_t at=ptrdiff_t(i)+HomeImage::branchWords(code[i]);
            return at>=0 && size_t(at)<size ? at : -1;
        };
        LeashSite found{};
        ptrdiff_t position=-1;
        for(size_t i=0;i+0x424/4<size;i++) {
            if(code[i]!=start[0] || memcmp(code+i,start,sizeof(start)) ||
                    memcmp(code+i+0xe8/4,move,sizeof(move)) ||
                    memcmp(code+i+0x404/4,end,sizeof(end))) continue;
            if(found.entry) return false;
            found.entry=code+i;
            position=target(i+0x100/4);
        }
        if(!found.entry || position<0) return false;
        constexpr uint32_t wrap[]={0xaa1a03e0,0xaa1403e1,0xaa1b03e3,0xaa1703e4,
                                    0x2a1603e5,0x4b080262,0xaa1b03f3};
        constexpr uint32_t child[]={0xaa1703e0,0xaa1903e1,0xaa1a03e2};
        constexpr uint32_t zero[]={0x2f00e400,0x2f00e401,0xaa1703e0,0xaa1903e1};
        constexpr uint32_t direct[]={0xaa1603e0,0xaa1403e1,0xaa1a03e3,0xaa1703e4,0x2a1f03e5};
        constexpr uint32_t existing[]={0xf9403be2,0xaa1703e0,0xaa1603e1};
        ptrdiff_t reparent=-1;
        for(size_t i=0;i<size;i++){
            if(target(i)!=found.entry-code) continue;
            if(i<7 || i+0x5c/4>=size) return false;
            if(!memcmp(code+i-7,wrap,sizeof(wrap)) && !memcmp(code+i+1,child,sizeof(child)) &&
                    !memcmp(code+i+0x4c/4,zero,sizeof(zero)) && target(i+0x5c/4)==position) {
                if(found.afterWrap) return false;
                found.afterWrap=code+i+1;
            } else if(!memcmp(code+i-5,direct,sizeof(direct)) &&
                      !memcmp(code+i+1,existing,sizeof(existing))) {
                if(found.afterDirect) return false;
                found.afterDirect=code+i+1;
            } else return false;
            ptrdiff_t call=target(i+4);
            if(call<0 || (reparent>=0 && call!=reparent)) return false;
            reparent=call;
        }
        if(!found.afterWrap || !found.afterDirect || reparent==position) return false;
        result=found;
        return true;
    }
};
}
