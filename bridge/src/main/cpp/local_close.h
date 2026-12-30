#pragma once
#include "home_symbols.h"
#include "local_match.h"
#include "icon_sample.h"
#include <algorithm>

namespace home {
// CheckRectHelper.buildNoSrcRect ends at 1/15 of the full window on this
// launcher. Rebase only its *remaining* spring displacement. Position,
// opacity and frame times come from Home. Center only the no-source result.
struct LocalClose {
    using Consumer=void(*)(void*,void*);
    using Get=float(*)(const void*,int);
    using Pair=void(*)(void*,float,float);
    using Layer=int(*)(const void*);
    using Valid=bool(*)(const void*);
    LocalSite site{};
    Consumer original=nullptr;
    Get get=nullptr;
    Pair scale=nullptr,translate=nullptr;
    Layer layer=nullptr;
    Valid valid=nullptr;
    bool resolve(const Image& ui,const Image& graphics) {
        get=graphics.find<Get>("RustMatrix_get");
        scale=graphics.find<Pair>("RustMatrix_pre_scale");
        translate=graphics.find<Pair>("RustMatrix_post_translate");
        layer=ui.find<Layer>("SurfaceControl_get_layer_id");
        valid=ui.find<Valid>("SurfaceControl_is_valid");
        return get && scale && translate && layer && valid;
    }
    template<class T> static T read(const void* p,size_t off) {
        T v;
        memcpy(&v,static_cast<const unsigned char*>(p)+off,sizeof(T));
        return v;
    }
    // The caller moves one native matrix into a by-value Rust parameter.
    // Home immediately applies and drops it. Never retain the pointer, clone
    // a surface, edit Dart objects or submit another transaction.
    bool adjust(const uint32_t* from,void* param) const {
        auto& p=nbPose;
        uint64_t end=__atomic_load_n(&p.until,__ATOMIC_ACQUIRE);
        if(!end || !param || !from || (from!=site.first && from!=site.second)
                || __atomic_load_n(&p.confirmed,__ATOMIC_ACQUIRE)!=end
                || __atomic_load_n(&p.mask,__ATOMIC_ACQUIRE)!=0
                || __atomic_load_n(&p.reason,__ATOMIC_RELAXED)!=0) return false;
        uint64_t serial=__atomic_load_n(&p.serial,__ATOMIC_RELAXED);
        uint64_t id=__atomic_load_n(&p.outer,__ATOMIC_ACQUIRE);
        uint64_t count=__atomic_load_n(&p.localCount,__ATOMIC_RELAXED);
        if(!id || id>INT32_MAX || !p.noSource() || serial!=__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE)) return false;
        auto skip=[&](unsigned bit){
            __atomic_fetch_or(&p.localSkip,1U<<bit,__ATOMIC_RELAXED);
            return false;
        };
        // The optional Rust visibility field is false (0), true (1), or
        // unchanged (2). The ordinary no-source animation uses unchanged.
        uint8_t visibility=read<uint8_t>(param,0x7c);
        if(!visibility || visibility>2 || read<uint32_t>(param,0x68)!=1) return skip(0);
        uint64_t now,hz;
        asm volatile("mrs %0,cntfrq_el0\nisb\nmrs %1,cntvct_el0":"=r"(hz),"=r"(now));
        if(now>end+(count?hz*4/10:0)) return skip(1);
        auto* sc=read<const void*>(param,0x40);
        auto* m=read<void*>(param,0x48);
        if(!sc || !m || !valid(sc)) return skip(2);
        if(layer(sc)!=int(id)) return skip(layer(sc)==int(__atomic_load_n(&p.target,__ATOMIC_RELAXED))?3:4);
        double a[6],w,h;
        for(int k=0;k<6;k++) __atomic_load(&p.start[k],&a[k],__ATOMIC_RELAXED);
        __atomic_load(&p.displayW,&w,__ATOMIC_RELAXED);
        __atomic_load(&p.displayH,&h,__ATOMIC_RELAXED);
        // Reject split-screen crops and rotated/skewed windows.
        if(!(w>=320 && h>w && h<=16384) || read<int>(param,0x6c) || read<int>(param,0x70)
                || read<int>(param,0x74)!=int(w) || read<int>(param,0x78)!=int(h)) return skip(5);
        float s=get(m,0),yScale=get(m,4),x=get(m,2),y=get(m,5);
        if(!(s>.04f && s<=1.001f && std::abs(s-yScale)<.0001f &&
              std::abs(x-w*.5*(1-s))<3 && y>=-2 && y<=h &&
              get(m,1)==0 && get(m,3)==0) || (!count && s<.84f)) return skip(6);
        const float start=float(a[2]/w);
        const float left=float(a[0]-a[2]*.5),top=float(a[1]-a[3]*.5);
        if(!(start>=MinPreviewScale && start<=1.001f && left>=-1 && top>=-1 && left<=w && top<=h)) return skip(7);
        // Keep the width spring and the center spring independent. Home's
        // source is full screen. Its ordinary no-icon target has center H/3,
        // while the centered variant has no translation to sample.
        const float sizeLeft=(15.f*s-1)/14.f;
        const float adjusted=s-(1.f-start)*sizeLeft;
        double targetTop,targetBottom;
        __atomic_load(&p.endRect[1],&targetTop,__ATOMIC_RELAXED);
        __atomic_load(&p.endRect[3],&targetBottom,__ATOMIC_RELAXED);
        const bool stationary=std::abs(targetTop-7*(targetBottom-targetTop))<.25;
        const float nativeCenter=y+float(h*.5)*s;
        const float travelLeft=stationary?sizeLeft:(nativeCenter-float(h/3))/float(h/6);
        if(!(travelLeft>=-.25f && travelLeft<=1.04f)) return skip(9);
        if(!(adjusted>0 && adjusted<=1.002f) ||
           __atomic_load_n(&p.until,__ATOMIC_ACQUIRE)!=end ||
           __atomic_load_n(&p.mask,__ATOMIC_ACQUIRE) ||
           __atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE)!=serial) return skip(8);
        scale(m,adjusted/s,adjusted/s);
        const float cx=float(w*.5)*(1-adjusted)+float(a[0]-w*.5)*travelLeft;
        const float cy=float(h*.5)*(1-adjusted)+float(a[1]-h*.5)*travelLeft;
        translate(m,cx-x,cy-y);
        if(!count) __atomic_store_n(&p.localFirst,uint64_t(adjusted*1000+.5f),__ATOMIC_RELAXED);
        __atomic_store_n(&p.localLast,uint64_t(adjusted*1000+.5f),__ATOMIC_RELAXED);
        __atomic_fetch_add(&p.localCount,1,__ATOMIC_RELEASE);
        return true;
    }
};
}
