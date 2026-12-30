#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

namespace home {
// GestureAnimRecentsController.startToTargetRectEx is shared by several
// animation types. Select only the FolmeAnimationDriver.startPush call site.
// The launcher constructs both the local and SF paths from these same two
// logical Rects. A renamed method does not change its register convention.
struct IconSite {
    const uint32_t* entry=nullptr;
    const uint32_t* after=nullptr;
    uint32_t rectClass=0;
    const uint32_t *pop=nullptr,*scalar=nullptr;
    const uint32_t* points[7]{};
    const uint32_t *scheduler=nullptr,*enable=nullptr,*disable=nullptr;
    const uint32_t *scene[3]{},*reset[3]{};
};
class IconMatcher {
    const uint32_t* p;
    size_t n;
    template<size_t N> bool same(size_t i,const uint32_t (&a)[N]) const {
        return i<n && n-i>=N && !memcmp(p+i,a,sizeof(a));
    }
    size_t call(size_t i) const {
        if(i>=n || p[i]>>26!=0x25) return n;
        ptrdiff_t d=p[i]&0x03ffffffu;
        if(d&0x02000000) d-=0x04000000;
        const ptrdiff_t dst=static_cast<ptrdiff_t>(i)+d;
        return dst>=0 && dst<static_cast<ptrdiff_t>(n) ? size_t(dst) : n;
    }
    // Recover the animation builder from the shape of the physical-pixel
    // calculations, then verify every start/end pair reaches the same entry.
    bool exitRoute(IconSite& site) const {
        constexpr uint32_t pop[]={0xa9bf79fd,0xaa0f03fd,0xd10821ef,0xaa0203e0,
            0x92802af1,0xf8316ba2,0xaa0503e2,0x928029f1};
        constexpr uint32_t invoke[]={0xf90001e1,0x928036f1,0xf8716ba1,0x92803cf1,0xf8716ba2,
            0x92802bf1,0xf8716ba3,0x928034f1,0xf8716ba5};
        constexpr uint32_t builder[]={0xa9bf79fd,0xaa0f03fd,0xd10681ef,0xaa0103e0,0xfc1303a0};
        constexpr uint32_t rect[]={0xfc41f081,0xfc40f082,0x1e623823,0x928027f1,0xfc316ba3,
             0xfc417081,0xfc407082,0x1e623824,0x928026f1,0xfc316ba4,0x1e641861,0x928025f1,0xfc316ba1};
        constexpr uint32_t single[]={0xa9bf79fd,0xaa0f03fd,0xd10141ef,0xaa0103e5,0xaa0203e0,
            0xf81f03a1,0xf81e83a2,0xf81e03a3,0xfc1d83a0,0xfc1d03a1};
        constexpr uint32_t setter[]={0xfc5d83a0,0xfc007000,0xfc5d03a0,0xfc00f000,0xf801701f};
        constexpr uint32_t center[]={0x928028f1,0xfc716ba0,0xf85f83a3};
        constexpr uint32_t width[]={0x928026f1,0xfc716ba0,0x928023f1,0xfc716ba1,0xf85f83a3};
        constexpr uint32_t height[]={0x928027f1,0xfc716ba0,0x928024f1,0xfc716ba1,0xf85f83a3};
        constexpr uint32_t ratio[]={0x928025f1,0xfc716ba0,0x928022f1,0xfc716ba1,0xf85f83a3};
        constexpr uint32_t radius[]={0x928032f1,0xfc716ba0,0x928031f1,0xfc716ba1,0xf85f83a3};
        constexpr uint32_t norm[]={0xfc5003a0,0xfc5203a1,0xf85f83a3};
        constexpr size_t args[]={0xf8c,0x1018,0x1090,0x1108,0x1134,0x1184,0x11f4};
        size_t caller=n,base=n,scalar=n;
        for(size_t i=0;i+0x1958/4<n;i++) {
            if(p[i]!=builder[0] || p[i+1]!=builder[1]) continue;
            if(same(i,pop) && same(i+0x1928/4,invoke) &&
                    call(i+0x1950/4)==size_t(site.entry-p)){
                if(caller!=n) return false;
                caller=i+0x1954/4;
            }
            if(!same(i,builder) || !same(i+0xb88/4,rect) ||
                    !same(i+0xf70/4,center) || !same(i+0xffc/4,center) ||
                    !same(i+0x106c/4,width) || !same(i+0x10e4/4,height) ||
                    !same(i+0x1110/4,ratio) || !same(i+0x1160/4,radius) ||
                    !same(i+0x11d8/4,norm)) continue;
            size_t dst=call(i+args[0]/4);
            if(!same(dst,single) || !same(dst+0x17c/4,setter)) continue;
            for(size_t at:args) if(call(i+at/4)!=dst) return false;
            if(base!=n) return false;
            scalar=dst;base=i;
        }
        if(caller==n || scalar==n || base==n) return false;
        site.pop=p+caller;site.scalar=p+scalar;
        for(int k=0;k<7;k++) site.points[k]=p+base+args[k]/4+1;
        return true;
    }
    // Locate both lifecycle branches on the same binding. Capture their
    // distinct return sites to reject unrelated Flutter engine events.
    bool schedule(IconSite& site) const {
        constexpr uint32_t lifecycle[]={0xf8407040,0xf100081f,0x5400010c,0xf100041f,
            0x5400006c,0xf100001f,0x5400008d,0x910082c2};
        constexpr uint32_t decision[]={0x14000003,0x9100c2c2};
        constexpr uint32_t update[]={0xa9bf79fd,0xaa0f03fd,0xd10081ef,0xaa0103e3,0xaa0203e0,
            0xf81f83a1,0xf81f03a2,0xb8467061,0x8b1c8021,0x6b00003f,0x540000a1,
            0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0,0xb8067060};
        constexpr uint32_t engine[]={0xf9403f40,0xf9451400,0xf9402370,0x6b10001f,
                                     0x54000061,0xf946e762};
        constexpr uint32_t engineId[]={0xb8423001,0x8b1c8021};
        constexpr uint32_t draw[]={0xf85f03a0,0x37200060,0xf85f83a1};
        constexpr uint32_t done[]={0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        size_t hit=n;
        for(size_t i=0;i+16<n;i++){
            if(p[i]!=lifecycle[0] || !same(i,lifecycle) || !same(i+9,decision)
               || !same(i+12,done)) continue;
            size_t entry=call(i+8);
            if(entry==n || call(i+11)!=entry || !same(entry,update)
               || !same(entry+0x80/4,engine) || !same(entry+0x9c/4,engineId)
               || !same(entry+0xbc/4,draw) || call(entry+0xc8/4)==n
               || !same(entry+0xcc/4,done)) continue;
            if(hit!=n) return false;
            hit=i;
        }
        if(hit==n) return false;
        site.scheduler=p+call(hit+8);
        site.enable=p+hit+9;
        site.disable=p+hit+12;
        return true;
    }
    // Only one setTo from closingRemoteAnimationOpen for each scene. The
    // normal animTo calls and every other setTo call must remain intact.
    bool scenes(IconSite& site) const {
        constexpr uint32_t shortcut[]={0xa9bf79fd,0xaa0f03fd,0xd10141ef,0xf81f83a1,0xf81f03a2,0xd2800041};
        constexpr uint32_t app[]={0xf9476210,0xf90001f0,0xf9402b64};
        constexpr uint32_t set[]={0xa9bf79fd,0xaa0f03fd,0xd100c1ef,0xf81f83a1,0xf81f03a2,0xd2800021};
        constexpr uint32_t blur[]={0xa9bf79fd,0xaa0f03fd,0xd10141ef,0xf81f83a1,0xf81f03a2,0xd2800081};
        constexpr uint32_t off[]={0xf85f83a1,0xf85e03a3,0x91421f62,0xf9405442,0x9100c2c5,0xf9435b64};
        constexpr uint32_t on[]={0xf85f83a1,0xf85d83a3,0x91421f62,0xf9405442,0x910082c5,0xf9435b64};
        constexpr uint32_t toggle[]={0xa9bf79fd,0xaa0f03fd,0xd100a1ef,0xf81e83a2,0xf81e03a3,
                                     0xb8413080,0xb841f081,0x8b1c8021};
        constexpr uint32_t paper[]={0xa9bf79fd,0xaa0f03fd,0xd100e1ef,0xf81f83a1,0xf81f03a2,0xd2800061};
        constexpr uint32_t cmd[]={0x91412f70,0xf9462e10,0xf90001f0,0xf85f83a1,0x91412f64,0xf9461484};
        // SetTo uses a distinct named action argument. The no-animation
        // reconcile-to-home call uses that same constant, while AnimateTo
        // uses the method's default. Never intercept the animation commands.
        constexpr uint32_t reset[]={0x91412f70,0xf9461210,0xf90001f0,0xf85f83a1,0x91412f64,0xf9461484};
        constexpr uint32_t appScene[]={0xb840b001,0x8b1c8021,0x91409770,0xf946fe10,0x6b10003f,0x54002341};
        constexpr uint32_t fallback[]={0x91412f62,0xf9462c42,0xaa0003e1};
        constexpr uint32_t apply[]={0xa9bf79fd,0xaa0f03fd,0xd10021ef,0xaa0103e0,0xf81f83a1,
                                     0xb8413081,0xb841f082,0x8b1c8042};
        size_t hits[3]={n,n,n};
        for(size_t i=0;i+0xec0/4<n;i++){
            if(p[i]!=shortcut[0] || p[i+1]!=shortcut[1]) continue;
            if(same(i,shortcut)){
                size_t at=i+0xe28/4;
                if(!same(at-6,app) || p[at-2]!=0xaa0003e1 || p[at-1]!=0xf85f83a2 ||
                   p[at+1]!=0x9100c2d0 || !same(call(at),set) || call(at)!=call(i+0x540/4) ||
                   call(i+0x4f0/4)==n || call(i+0x4f0/4)!=call(i+0xdd8/4) ||
                   call(i+0xe38/4)==n || call(i+0xe88/4)==n) continue;
                if(hits[0]!=n) return false;
                hits[0]=at;
            } else if(same(i,blur)){
                size_t at=i+0xe2c/4,anim=i+0xeb4/4;
                if(!same(at-6,off) || !same(anim-6,on) || !same(call(at),toggle) ||
                        call(at)!=call(anim) || p[at+1]!=0x14000013) continue;
                if(hits[1]!=n) return false;
                hits[1]=at;
            } else if(same(i,paper)) {
                size_t at=i+0x3c0/4,toApp=call(at);
                if(!same(at-6,reset) || !same(i+0x61c/4,reset) || !same(i+0x374/4,appScene)
                        || !same(toApp,apply) || !same(toApp+0x4c/4,fallback)
                        || !same(i+0x66c/4,cmd) || call(i+0x684/4)!=toApp
                        || call(i+0x2e0/4)!=toApp || call(i+0x634/4)==toApp
                        || call(i+0x634/4)==n || p[at+1]!=0x1400010b) continue;
                if(hits[2]!=n) return false;
                hits[2]=at;
            }
        }
        if(hits[0]==n || hits[1]==n || hits[2]==n) return false;
        for(int i=0;i<3;i++){
            site.scene[i]=p+call(hits[i]);
            site.reset[i]=p+hits[i]+1;
        }
        return true;
    }
    bool driver(size_t i) const {
        constexpr uint32_t entry[]={0xa9bf79fd,0xaa0f03fd,0xd10081ef,0xf81f03a2,
            0xf81e83a3,0xf81e03a5,0xb8413080,0xd1002004,0x7100089f};
        constexpr uint32_t forward[]={0xaa0003e1,0xf85f03a2,0xf85e83a3,0xf85e03a5,0xf85f83a6};
        constexpr uint32_t inner[]={0xa9bf79fd,0xaa0f03fd,0xd100e1ef,0xf81f83a1,
            0xf81f03a2,0xf81e83a3,0xf81e03a5,0xf81d83a6,0xd2800041};
        return same(i,entry) && same(i+25,forward) && same(call(i+30),inner);
    }
    uint32_t rectClass(size_t factory) const {
        // Decode the Dart object tag from the unique Rect allocation stub.
        // Verify four consecutive double fields, not only the class number.
        constexpr uint32_t head[]={0xa9bf79fd,0xaa0f03fd,0xd100a1ef,0x6b16003f};
        constexpr uint32_t coords[]={0xfc5e03a0,0xfc007000,0xfc5e83a0,0xfc00f000,
            0xfc5f03a0,0xfc017000,0xfc5f83a0,0xfc01f000};
        if(!same(factory,head) || !same(factory+57,coords)) return 0;
        auto a=call(factory+56);
        if(a>=n || n-a<3 || (p[a]&0xffe0001fu)!=0xd2800002u ||
                (p[a+1]&0xffe0001fu)!=0xf2a00002u || p[a+2]>>26!=5) return 0;
        uint32_t tag=((p[a]>>5)&0xffffu)|(((p[a+1]>>5)&0xffffu)<<16);
        return (tag&0xfffu)==0x31c ? tag>>12 : 0;
    }
public:
    IconMatcher(const uint32_t* code,size_t count):p(code),n(count){}
    bool resolve(IconSite& result) const {
        result={};
        if(!p || n<4096 || n>24*1024*1024) return false;
        constexpr uint32_t push[]={0xa9bf79fd,0xaa0f03fd,0xd10321ef,0xf81f83a1,
            0xf81f03a2,0xf81e83a3,0xf81e03a5,0xd2800021};
        constexpr uint32_t sourceFlag[]={0xaa0003e7,0xf85f83a0,0xf85f03a4,0xf85c03a3,
            0xaa0003e1,0xaa0403e2,0xf81a83a7};
        constexpr uint32_t begin[]={0xf85f83a0,0x910082c2,0xb804b002,0xaa0003e1};
        constexpr uint32_t storeEnd[]={0xaa0003e2,0xf85b83a0,0xf81c83a2,0x37200080,0xaa1603e1};
        constexpr uint32_t issue[]={0xf90001e1,0xf85e03a1,0xf85803a2,0xf85a03a3,0xf85c83a5};
        constexpr uint32_t resultPair[]={0xaa0003e2,0xaa0103e3,0xf81e83a3};
        IconSite only{};
        for(size_t i=0;i+1568<n;i++){
            if(p[i]!=push[0] || !same(i,push)) continue;
            if(!same(i+179,sourceFlag) || call(i+178)==n ||
                    !same(i+484,begin) || !same(i+489,storeEnd)) continue;
            size_t factory=call(i+494);
            if(factory==n || factory!=call(i+542)) continue;
            uint32_t cid=rectClass(factory);
            if(!cid || cid>=65536) continue;
            size_t at=i+1564;
            if(!same(at-6,issue) || (p[at-1]&0xffc003ffu)!=0xf9400364u ||
                    !same(at+1,resultPair)) continue;
            auto target=call(at);
            if(!driver(target)) continue;
            if(only.entry) return false;
            only={p+target,p+at+1,cid};
        }
        if(!only.entry) return false;
        if(exitRoute(only) && schedule(only)) scenes(only);
        result=only;
        return true;
    }
};
}
