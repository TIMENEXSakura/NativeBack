#pragma once
#include "edge_match.h"

namespace home {
// Local (Flutter-driven) closes use SurfaceTransactionApplier. Verify both
// ownership-transferring callers, all six matrix getters and both setters.
// Only the 128-byte parameter being consumed by Home is borrowed for this call.
struct LocalSite {
    const uint32_t *entry=nullptr,*first=nullptr,*second=nullptr;
    static bool match(const HomeImage& lib,LocalSite& out){
        auto* p=lib.code;
        auto n=lib.words;
        if(!p || !lib.ro || n<512) return false;
        auto call=[&](size_t i)->ptrdiff_t {
            if(i>=n || p[i]>>26!=0x25) return -1;
            auto dest=ptrdiff_t(i)+HomeImage::branchWords(p[i]);
            return dest>=0 && size_t(dest)<n ? dest : -1;
        };
        constexpr char text[]=")SurfaceTransactionApplier param sc_valid=";
        constexpr uint32_t begin[]={0xfc160fee,0x6d0133ed,0x6d022beb,0x6d0323e9,0xa9047bfd,
            0xa9056ffc,0xa90667fa,0xa9075ff8,0xa90857f6,0xa9094ff4,0x910103fd,0xd10583ff,
            0xf9402435,0xaa0103f8,0xaa0003f4};
        constexpr uint32_t sc[]={0xf9402b17,0xf9403316,0xb9405b1c,0xf9402314};
        constexpr uint32_t flags[]={0xa9406b1b,0x3941f308,0x34000b48,0x29452309,0xb90037fc,
                                      0xb9401b1c,0xaa1403e0,0xbd401f08};
        constexpr uint32_t matrix[]={0x1e204120,0xaa1903e0,0x1e204181,0x1e204162,0xaa1403e1,0x1e204143};
        constexpr uint32_t pos[]={0x1e2041a0,0x1e2041c1,0xaa1903e0,0xaa1403e1};
        constexpr uint32_t end[]={0x910583ff,0xa9494ff4,0xa94857f6,0xa9475ff8,0xa94667fa,
            0xa9456ffc,0xa9447bfd,0x6d4323e9,0x6d422beb,0x6d4133ed,0xfc4a07ee,0xd65f03c0};
        LocalSite s{};
        for(size_t i=0;i+0x578/4<n;i++){
            if(p[i]!=begin[0] || memcmp(p+i,begin,sizeof(begin))
                    || memcmp(p+i+0x160/4,sc,sizeof(sc)) || memcmp(p+i+0x284/4,flags,sizeof(flags))
                    || memcmp(p+i+0x328/4,matrix,sizeof(matrix)) || memcmp(p+i+0x344/4,pos,sizeof(pos))
                    || memcmp(p+i+0x548/4,end,sizeof(end))) continue;
            auto off=lib.reference(i+0x1e8/4)-lib.constants;
            if(off>=lib.bytes || lib.bytes-off<sizeof(text)
                    || memcmp(lib.ro+off,text,sizeof(text)-1)) continue;
            auto getter=call(i+0x48/4);
            if(getter<0 || s.entry) return false;
            for(int k=0;k<6;k++) if(call(i+0x48/4+k*4)!=getter ||
                                      call(i+0x2d0/4+k*4)!=getter) return false;
            if(call(i+0x340/4)<0 || call(i+0x354/4)<0 || call(i+0x340/4)==call(i+0x354/4)) return false;
            s.entry=p+i;
        }
        if(!s.entry) return false;
        constexpr uint32_t a[]={0x91002321,0x52800f02,0xf9002be8};
        constexpr uint32_t b[]={0x52800f02,0x91040317,0xf81603a8};
        ptrdiff_t copy=-1;
        for(size_t i=0;i<n;i++){
            if(call(i)!=s.entry-p) continue;
            if(i<6 || i+1>=n || call(i-3)<0 || (copy>=0 && copy!=call(i-3))) return false;
            copy=call(i-3);
            if(!s.first && !memcmp(p+i-6,a,sizeof(a)) && p[i-2]==0x910143e1 &&
                    p[i-1]==0xaa1503e0 && p[i+1]==0x91020328) s.first=p+i+1;
            else if(!s.second && !memcmp(p+i-6,b,sizeof(b)) && p[i-2]==0xd10283a1 &&
                    p[i-1]==0xaa1603e0 && p[i+1]==0x91020308) s.second=p+i+1;
            else return false;
        }
        if(!s.first || !s.second) return false;
        out=s;
        return true;
    }
};
}
