#pragma once
#include <link.h>
#include <cstdint>
#include <cstring>

// The newer Xiaomi Home implements GestureInputBackHelper in the launcher
// library, outside InputEventReceiver_new. Locate an unambiguous method by
// its own two diagnostics plus the AArch64 caller/ownership contract.
// No offsets from the start of the launcher executable are used.
namespace home {
struct HomeImage {
    const unsigned char* ro=nullptr;
    const uint32_t* code=nullptr;
    size_t bytes=0, words=0;
    uintptr_t pc=0,constants=0;

    bool load(const dl_phdr_info& lib,uintptr_t bridge,bool file=false){
        bool owner=false;
        for(unsigned i=0;i<lib.dlpi_phnum;i++){
            auto& p=lib.dlpi_phdr[i];
            if(p.p_type!=PT_LOAD || !(p.p_flags&PF_R) || (p.p_flags&PF_W)) continue;
            auto mem=lib.dlpi_addr+(file?p.p_offset:p.p_vaddr);
            auto addr=file?p.p_vaddr:mem;
            if(p.p_flags&PF_X){
                if(p.p_filesz<4096 || p.p_filesz>48*1024*1024 || code) return false;
                pc=addr; code=reinterpret_cast<const uint32_t*>(mem);
                words=p.p_filesz/4;
                owner=bridge>=addr && bridge-addr<p.p_filesz;
            } else if(!p.p_offset && p.p_filesz>=4096 && p.p_filesz<=32*1024*1024){
                constants=addr; ro=reinterpret_cast<const unsigned char*>(mem);
                bytes=p.p_filesz;
            }
        }
        if(!owner || !ro || !code) return false;
        auto* hdr=reinterpret_cast<const Elf64_Ehdr*>(ro);
        return !memcmp(hdr->e_ident,ELFMAG,SELFMAG) && hdr->e_machine==EM_AARCH64
            && hdr->e_type==ET_DYN && hdr->e_ident[EI_CLASS]==ELFCLASS64;
    }
    static int visitOwner(dl_phdr_info* lib,size_t,void* value) {
        auto& self=*static_cast<HomeImage*>(value);
        const uintptr_t site=self.pc;
        if(!lib || !site) return 0;
        HomeImage local{};
        if(!local.load(*lib,site)) return 0;
        self=local;
        return 1;
    }
    // Resolve ADRP X0 + ADD X0, X0, #imm. This is a reference, never a patch.
    uintptr_t reference(size_t i) const {
        uint32_t page=code[i],add=code[i+1];
        if((page&0x9f00001fu)!=0x90000000u || (add&0xffc003ffu)!=0x91000000u) return 0;
        int32_t delta=int32_t(((page>>29)&3)|(((page>>5)&0x7ffff)<<2));
        if(delta&0x100000) delta-=0x200000;
        return ((pc+i*4)&~uintptr_t(4095))+intptr_t(delta)*4096+((add>>10)&4095);
    }
    static ptrdiff_t branchWords(uint32_t w) {
        int32_t delta=int32_t(w&0x03ffffffu);
        if(delta&0x02000000) delta-=0x04000000;
        return delta;
    }
    bool singleBorrowedCaller(size_t method) const {
        int callers=0;
        for(size_t i=2;i+2<words;i++){
            if((code[i]>>26)!=0x25 || ptrdiff_t(i)+branchWords(code[i])!=ptrdiff_t(method)) continue;
            // MOV X0,self; MOV X1,event; BL helper; B drop. The caller owns
            // the event, ignores the result and disposes of it independently.
            if(code[i-2]!=0xaa1403e0 || code[i-1]!=0xaa1303e1 ||
                    (code[i+1]>>26)!=5 || ++callers>1) return false;
            auto end=ptrdiff_t(i+1)+branchWords(code[i+1]);
            if(end<=ptrdiff_t(i+1) || end+1>=ptrdiff_t(words) || code[end]!=0xaa1303e0
                    || (code[end+1]>>26)!=0x25) return false;
        }
        return callers==1;
    }
    const uint32_t* resolve() const {
        if(!code || !ro || words<512 || bytes<512) return nullptr;
        constexpr char first[]="on_touch_event DHT MyBack Started";
        constexpr char second[]=".GestureInputBackHelper on_touch_event: action=";
        constexpr size_t length=sizeof(first)-1;
        const auto* mark=static_cast<const unsigned char*>(memmem(ro,bytes,first,sizeof(first)-1));
        if(!mark) return nullptr;
        size_t index=mark-ro;
        if(index+length+sizeof(second)>bytes ||
             memcmp(mark+length,second,sizeof(second)-1) ||
             memmem(mark+length,bytes-index-length,first,length)) return nullptr;
        constexpr uint32_t saves[]={0xfc160fee,0x6d0133ed,0x6d022beb,0x6d0323e9,
                0xa9047bfd,0xa9056ffc,0xa90667fa,0xa9075ff8,0xa90857f6,0xa9094ff4};
        size_t start=0;
        for(size_t i=0;i+191<words;i++) {
            if(code[i]!=saves[0] || memcmp(code+i,saves,sizeof(saves))) continue;
            bool self=false,event=false,one=false,two=false;
            for(size_t k=i+10;k<i+190;k++){
                if(k<i+28){
                    self|=code[k]==0xaa0003f3;
                    event|=code[k]==0xaa0103f5;
                }
                uintptr_t target=reference(k);
                if(target==constants+index) one=true;
                if(one && target==constants+index+length) two=true;
            }
            if(!self || !event || !one || !two) continue;
            if(start) return nullptr;
            start=i;
        }
        return start && singleBorrowedCaller(start) ? code+start : nullptr;
    }
};
}
