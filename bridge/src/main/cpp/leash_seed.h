#pragma once
#include "home_symbols.h"
#include "leash_match.h"
#include "icon_sample.h"

namespace home {
// The launcher resets the position of the child after setup. Seed the
// surface that will actually be driven by the native app-to-icon spring.
// No surface or transaction is saved, submitted or released by this code.
struct LeashSeed {
    using Setup=void(*)(void*,const void*,int,const void*,void*,int);
    using Leash=const void*(*)(const void*);
    using Layer=int(*)(const void*);
    using Matrix=void(*)(void*,const void*,float,float,float,float);
    using Pair=void(*)(void*,const void*,float,float);
    using Crop=void(*)(void*,const void*,int,int,int,int);
    Setup original=nullptr;
    Leash child=nullptr;
    Layer layer=nullptr;
    Matrix matrix=nullptr;
    Pair position=nullptr,corner=nullptr;
    Crop crop=nullptr;
    LeashSite site{};

    bool resolve(const Image& ui) {
        child=ui.find<Leash>("Change_leash");
        layer=ui.find<Layer>("SurfaceControl_get_layer_id");
        matrix=ui.find<Matrix>("SurfaceControlTransaction_set_matrix");
        position=ui.find<Pair>("SurfaceControlTransaction_set_position");
        corner=ui.find<Pair>("SurfaceControlTransaction_set_corner_radius");
        crop=ui.find<Crop>("SurfaceControlTransaction_set_window_crop");
        return child && layer && matrix && position && corner && crop;
    }
    bool apply(const uint32_t* from,void* tx,const void* outer,const void* change) const {
        auto& p=nbPose;
        const uint64_t deadline=__atomic_load_n(&p.until,__ATOMIC_ACQUIRE);
        if(!deadline || !tx || !change || !outer || !from ||
           (from!=site.afterWrap && from!=site.afterDirect)) return false;
        uint64_t now;
        asm volatile("isb\nmrs %0,cntvct_el0":"=r"(now));
        const auto key=__atomic_load_n(&p.serial,__ATOMIC_RELAXED);
        const auto id=__atomic_load_n(&p.target,__ATOMIC_RELAXED);
        if(now>deadline || !id || id>INT32_MAX ||
               key!=__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE)
               || __atomic_load_n(&p.seeded,__ATOMIC_RELAXED)) return false;
        const auto* slot=child(change);
        if(!slot || layer(slot)!=int(id)) return false;
        int parentId=layer(outer);
        if(parentId<=0 || (from==site.afterWrap ? parentId==int(id) : parentId!=int(id))) return false;
        double a[6],width,height;
        for(int i=0;i<6;i++) __atomic_load(&p.start[i],&a[i],__ATOMIC_RELAXED);
        __atomic_load(&p.displayW,&width,__ATOMIC_RELAXED);
        __atomic_load(&p.displayH,&height,__ATOMIC_RELAXED);
        float scale=float(a[2]/width);
        float x=float(a[0]-a[2]*.5),y=float(a[1]-a[3]*.5);
        float radius=float(a[5]/scale);
        if(!(scale>=MinPreviewScale && scale<=1.005f) || !(width>=320 && height>width && height<=16384)
             || !(x>=-1 && y>=-1 && radius>=0 && radius<=width*.5)) return false;
        int h=int(std::round(a[3]/scale));
        if(h<=0 || h>int(height)) return false;
        __atomic_thread_fence(__ATOMIC_ACQUIRE);
        if(deadline!=__atomic_load_n(&p.until,__ATOMIC_RELAXED)
           || key!=__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE)) return false;
        uint64_t expected=0;
        if(!__atomic_compare_exchange_n(&p.seeded,&expected,from==site.afterWrap?1ULL:2ULL,
                                       false,__ATOMIC_ACQ_REL,__ATOMIC_RELAXED)) return false;
        __atomic_store_n(&p.outer,uint64_t(parentId),__ATOMIC_RELEASE);
        if(from==site.afterWrap){
            // Only the validated NativeBack slot may be unscaled here.
            // Its new parent receives the exact same transform in this
            // transaction, so the app never sees zero or two transforms.
            matrix(tx,slot,1.f,0.f,0.f,1.f);
            position(tx,slot,0.f,0.f);
            corner(tx,slot,0.f,0.f);
        }
        matrix(tx,outer,scale,0.f,0.f,scale);
        position(tx,outer,x,y);
        crop(tx,outer,0,0,int(width),h);
        corner(tx,outer,radius,radius);
        return true;
    }
};
}
