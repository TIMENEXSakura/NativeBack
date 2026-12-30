#pragma once
#include "icon_match.h"
#include "icon_sample.h"
#include "registration_page.h"
#include <cstdio>
#include <sys/stat.h>

namespace home {
template<class Matcher> inline bool findLauncherMethods(Matcher match){
    // The Flutter snapshot is mapped directly from this launcher's APK.
    // Adjacent mappings may be split by the existing drawer module.
    constexpr char base[]="/product/priv-app/MiuiHome/MiuiHome.apk";
    struct stat st{};
    if(stat(base,&st)!=0) return false;
    FILE* maps=fopen("/proc/self/maps","re");
    if(!maps) return false;
    uintptr_t start=0,last=0,offset=0;
    int matches=0;
    auto check=[&](){
        if(!start || last<=start) return;
        const size_t bytes=last-start;
        if(bytes<12*1024*1024 || bytes>80*1024*1024) return;
        if(match(reinterpret_cast<const uint32_t*>(start),bytes/4))matches++;
    };
    char line[1536];
    while(fgets(line,sizeof(line),maps)) {
        unsigned long lo=0,hi=0,off=0,ino=0;
        char permissions[5]{};
        if(sscanf(line,"%lx-%lx %4s %lx %*s %lu",&lo,&hi,permissions,&off,&ino)!=5
            || hi<=lo || strcmp(permissions,"r-xp") || ino!=st.st_ino) continue;
        auto path=strchr(line,'/');
        if(!path) continue;
        path[strcspn(path,"\r\n")]=0;
        if(strcmp(path,base)) continue;
        if(!start || lo!=last || off!=offset+(lo-start)) {
            check();
            start=lo;
            offset=off;
        }
        last=hi;
    }
    fclose(maps);
    check();
    return matches==1;
}

inline bool findLaunchIcon(IconSite& result){
    return findLauncherMethods([&](const uint32_t* p,size_t n){return IconMatcher(p,n).resolve(result);});
}
// Send once on a later physical input, never on the render path. The
// receiving side binds this sample to the matching launch transition.
inline void publishOrigin(){
    if(!(caps.load()&CAP_ICON) || !connected.load()) return;
    static std::atomic<uint64_t> sent{0};
    auto serial=__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE);
    if(!serial || serial==sent.load()) return;
    IconCopy sample{};
    if(!sample.read(nbIconState)) return;
    Packet frame{};
    frame.action=ICON;
    frame.flags=sample.reason;
    frame.time=sample.time;
    frame.down=int64_t(sample.serial);
    if(!sample.reason) {
        static_assert(offsetof(Packet,x)+sizeof(sample.values)==sizeof(Packet));
        memcpy(reinterpret_cast<char*>(&frame)+offsetof(Packet,x),sample.values,sizeof(sample.values));
    }
    std::unique_lock<std::mutex> lk(channel.lock,std::try_to_lock);
    if(lk && sample.serial>sent.load() && channel.sendFrame(frame)) sent.store(sample.serial);
}
}
