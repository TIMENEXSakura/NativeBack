#pragma once
#include <cerrno>
#include <cstddef>
#include <cstdint>
#include <sys/mman.h>
#include <unistd.h>

namespace home {
// The launcher maps libapp_launcher from its APK using MAP_PRIVATE. On this
// ROM the page containing its edge registration was reclaimed while the
// process and the Quickstep socket were still alive. Limit the request to
// the single page we registered. Never touch or re-register DrawerOrigin.
inline int retainEntryPage(const void* entry) {
    if(!entry) return -EINVAL;
    const long size=sysconf(_SC_PAGESIZE);
    if(size<4096 || size>65536) return -EINVAL;
    const uintptr_t p=reinterpret_cast<uintptr_t>(entry);
    const uintptr_t page=p-p%static_cast<uintptr_t>(size);
    if(mlock(reinterpret_cast<void*>(page),static_cast<size_t>(size))) return -errno;
    return static_cast<int>(size);
}
}
