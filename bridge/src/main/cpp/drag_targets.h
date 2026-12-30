#pragma once
#include <cstdint>
#include <cstddef>
#include <cstring>
#include <cmath>
namespace home {
// Identify app-drag X/Y, the crop-activation query and the two existing
// radius updates by independent call patterns. Do not alter the launcher
// view tree or the animation driver's clock, spring constants or end poses.
struct DragSite {
    const uint32_t *target=nullptr,*x=nullptr,*y=nullptr,*crop=nullptr,*blur=nullptr,
        *progress=nullptr,*set=nullptr;
    template<size_t N> static bool same(const uint32_t* p,const uint32_t (&a)[N]){
        return !memcmp(p,a,sizeof(a));
    }
    static size_t dest(const uint32_t *p,size_t i,size_t n){
        if(i>=n || p[i]>>26!=0x25)return n;
        int d=int(p[i]&0x3ffffff);
        if(d&0x2000000)d-=0x4000000;
        ptrdiff_t to=ptrdiff_t(i)+d;
        return to>=0 && size_t(to)<n?size_t(to):n;
    }
    bool find(const uint32_t* p,size_t n){
        if(!p || n<512)return false;
        DragSite v{};
        constexpr uint32_t rect[]={0xa9bf79fd,0xaa0f03fd,0xd10181ef,0x6e201c00,0xaa0203e0,
            0xf81d83a2,0xaa0103e2,0xf81e03a1,0xf81d03a3,0xfc417001,0xfc407002,0x1e623823,
            0xfc1b83a3,0x1e632000,0x540000ea,0xfc41f001,0xfc40f002,0x1e623824,0xfc1c03a4};
        constexpr uint32_t targetHead[]={0xa9bf79fd,0xaa0f03fd,0xd10101ef,0xaa0103e6,
            0xaa0303e0,0xf81e03a3,0xaa0203e3,0xf81f03a1};
        constexpr uint32_t cropHead[]={0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xaa0103e0,0xf81f83a1,
            0xb8453001,0x8b1c8021,0x37200301,0xb84c7001,0x8b1c8021,0x36200201,0xf9403f41};
        constexpr uint32_t cropEnd[]={0x37200060,0x94000006,0x14000002,0x9100c2c0,
            0xaa1d03ef,0xa8c179fd,0xd65f03c0};
        constexpr uint32_t radius[]={0xa9bf79fd,0xaa0f03fd,0xd10041ef,0xfc1f03a0,0xb842f020,
            0x8b1c8000,0xaa0003e1,0xf81f83a0};
        for(size_t i=0;i+252<n;i++){
            if(p[i]!=0xa9bf79fd)continue;
            if(same(p+i,rect)){
                size_t q=i+126,r=i+145,t=dest(p,q,n);
                if(t>=n-9 || !same(p+t,targetHead) || dest(p,r,n)!=t || dest(p,r+8,n)!=t ||
                    dest(p,r+16,n)!=t || dest(p,q-16,n)==n || dest(p,q-16,n)!=dest(p,q+2,n) ||
                    p[q-15]!=0xfc407000 || p[q+3]!=0xfc40f000 ||
                    p[r-10]!=0xfc5c03a2 || p[r-9]!=0xfc5b83a1)continue;
                if(v.target)return false;
                v.target=p+t;v.x=p+q+1;v.y=p+r+1;
            }
            if(same(p+i,cropHead) && same(p+i+28,cropEnd)){
                if(v.crop)return false;
                v.crop=p+i;
            }
            if(same(p+i,radius) && p[i+9]==0xfc407000 && p[i+10]==0xfc5f03a1){
                if(v.blur)return false;
                v.blur=p+i;
            }
        }
        if(!v.target || !v.crop || !v.blur)return false;
        size_t k=size_t(v.blur-p);
        for(size_t i=5;i+6<n;i++){
            if(p[i]>>26!=0x25 || dest(p,i,n)!=k)continue;
            if(p[i-2]==0xfc5c83a0 && p[i-1]==0xfc1b83a4 && p[i+1]==0xf85f83a1 && p[i+2]==0xfc5b03a0){
                if(v.progress)return false;
                v.progress=p+i+1;
            } else if(p[i-4]==0xb8417001 && p[i-3]==0x8b1c8021 && p[i-2]==0xfc407020 && p[i-1]==0xf85f83a1){
                if(v.set)return false;
                v.set=p+i+1;
            }
        }
        if(!v.progress || !v.set)return false;
        *this=v;
        return true;
    }
};
struct alignas(16) DragParams {
    void *target=nullptr,*crop=nullptr,*blur=nullptr;
    const uint32_t *x=nullptr,*y=nullptr,*progress=nullptr,*set=nullptr;
    double aspect=0,horizontal=0,vertical=.3125,blurStrength=.875;
    double center=0,xTarget=0,yTarget=0,w=0,h=0,yBefore=0,radius=0;
    uint32_t frames=0,crops=0,blurUpdates=0,blurSets=0;
    // Fraction of the *unused* height, independent of the physical screen
    // scale and the vertical point where this gesture first touched the edge.
    double followY=0;
    double followGain=1,curveGain=1,reachGain=1;
    void configure(float axes,float response,float finish){
        if(!(axes>=65536 && axes<=65536+120*256+140 && response>=0 &&
             response<=130*256+150 && finish>=55 && finish<=110*256+110))return;
        int a=int(axes)-65536,b=int(response),c=int(finish);
        if(axes!=float(a+65536)||response!=float(b)||finish!=float(c))return;
        if((a&255)>140 || (b&255)>150 || (c&255)<55 || (c&255)>110)return;
        horizontal*=double(a>>8)/100.;
        vertical*=double(a&255)/100.;
        followGain=double(b>>8)/100.;
        curveGain=double(b&255)/100.;
        blurStrength*=double(c>>8)/100.;
        reachGain=double(c&255)/100.;
    }
    void follow(float deltaY,int height){
        double v=height>0 && std::isfinite(deltaY)?3.2*followGain*double(deltaY)/height:0;
        // Rubber-band near the limits. At most 35% of exposed height in
        // either direction leaves room for the launcher's own upward bias.
        double fraction=.35*v/std::sqrt(1+v*v);
        __atomic_store(&followY,&fraction,__ATOMIC_RELEASE);
    }
    // Side-back only. Integral of a smooth decreasing sensitivity.
    // f''(p) = -59.4 p^2 (1-p)^2. Keep a small positive derivative at
    // the end, and use absolute displacement so reversing has no hysteresis.
    static double response(double p){
        if(!(p>0.0))return 0;
        if(p>=1.0)return 1;
        double q=1-p,q2=q*q;
        return .99*(1-q2*q2*(1+2*p+2*p*p))+.01*p;
    }
    static float travel(float progress,int width,int height){
        const double reach=width*.98,limit=height*.46;
        return static_cast<float>(response(progress)*(reach<limit?reach:limit));
    }
    float displacement(float p,int width,int height) const {
        double stock=response(p);
        double value=curveGain<=1 ? p+(stock-p)*curveGain : 1-std::pow(1-stock,curveGain);
        const double reach=width*.98,limit=height*.46;
        return static_cast<float>(value*(reach<limit?reach:limit)*reachGain);
    }
    void begin(int side,int width,int height){
        vertical=.3125;blurStrength=.875;followGain=curveGain=reachGain=1;
        follow(0,height);
        aspect=double(height)/width;
        horizontal=side==0?.40625:-.40625;
        xTarget=yTarget=w=h=center=yBefore=radius=0;
        frames=crops=blurUpdates=blurSets=0;
    }
};
static_assert(offsetof(DragParams,aspect)==56 && offsetof(DragParams,frames)==144
              && offsetof(DragParams,followY)==160);
extern "C" {
__attribute__((visibility("hidden"))) DragParams nbDrag{};
void nbAppTarget();
void nbCropQuery();
void nbRadius();
}
}
