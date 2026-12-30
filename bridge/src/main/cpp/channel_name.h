#pragma once
#include <cstdint>
#include <cstddef>
#include <cstring>

// Exact public InputChannel ABI on the audited HyperOS UI library.
// Only request a name during registration. Never keep it or the channel.
namespace home {
struct ChannelName {
    const char* data;
    size_t length, capacity;
    const uintptr_t* ops;
};
static_assert(sizeof(ChannelName)==32);
using ReadName=ChannelName(*)(const void*);
static ReadName inputName=nullptr;

inline int edgeFromName(const char* text,size_t size) {
    if(!text || size<15 || size>76) return -1;
    size_t i=0;
    while(i<size && i<16 && ((text[i]>='a' && text[i]<='f')
            || (text[i]>='A' && text[i]<='F') || (text[i]>='0' && text[i]<='9'))) ++i;
    if(i==0 || i>=size || text[i]!=' ') return -1;
    ++i;
    constexpr char left[]="GestureStubLeft",right[]="GestureStubRight";
    if(size-i==sizeof(left)-1 && !memcmp(text+i,left,sizeof(left)-1)) return 0;
    if(size-i==sizeof(right)-1 && !memcmp(text+i,right,sizeof(right)-1)) return 1;
    return -1;
}
inline int edgeChannel(const void* input) {
    if(!inputName || !input) return -1;
    auto value=inputName(input);
    if(!value.ops || !value.ops[3] || !value.data || value.length>value.capacity) return -1;
    int result=edgeFromName(value.data,value.length);
    reinterpret_cast<void(*)(ChannelName*)>(value.ops[3])(&value);
    return result;
}
}
