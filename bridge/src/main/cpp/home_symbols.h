#pragma once
#include <elf.h>
#include <link.h>
#include <cstdint>
#include <cstring>
#include <cstddef>
#include <cstdio>
#include <unistd.h>

// Resolve only public functions from read-only, platform-supplied ARM64
// libraries. Build IDs and offsets vary across updates. A function must be
// unique, fully in image bounds, and pass each consumer's structural checks.
namespace home {
struct Image {
    uintptr_t base=0;
    const Elf64_Sym* symbols=nullptr;
    const char* names=nullptr;
    size_t count=0,bytes=0;
    const Elf64_Phdr* segments=nullptr;
    size_t sections=0;

    bool covers(uintptr_t addr,size_t size,unsigned permissions=PF_R) const {
        if(!addr || !size || addr+size<addr)return false;
        for(size_t i=0;i<sections;i++){
            const auto& p=segments[i];
            if(p.p_type!=PT_LOAD || (p.p_flags&permissions)!=permissions || p.p_filesz<size)continue;
            auto start=base+p.p_vaddr;
            if(start>=base && addr>=start && addr-start<=p.p_filesz-size)return true;
        }
        return false;
    }
    bool read(const dl_phdr_info& lib) {
        if(!lib.dlpi_addr || !lib.dlpi_phdr || !lib.dlpi_phnum || lib.dlpi_phnum>128)return false;
        base=lib.dlpi_addr;
        segments=lib.dlpi_phdr;sections=lib.dlpi_phnum;
        if(!covers(base,sizeof(Elf64_Ehdr)))return false;
        const auto& eh=*reinterpret_cast<const Elf64_Ehdr*>(base);
        if(memcmp(eh.e_ident,ELFMAG,SELFMAG) || eh.e_machine!=EM_AARCH64 ||
           eh.e_type!=ET_DYN || eh.e_ident[EI_CLASS]!=ELFCLASS64 ||
           eh.e_ident[EI_DATA]!=ELFDATA2LSB)return false;
        const Elf64_Dyn* dyn=nullptr;
        size_t n=0;
        for(size_t i=0;i<sections;i++) {
            const auto& p=segments[i];
            if(p.p_type!=PT_DYNAMIC)continue;
            auto start=base+p.p_vaddr;
            if(dyn || !covers(start,p.p_filesz) || (start&7))return false;
            dyn=reinterpret_cast<const Elf64_Dyn*>(start);
            n=p.p_filesz/sizeof(*dyn);
        }
        if(!dyn || n>4096)return false;
        for(size_t j=0;j<n && dyn[j].d_tag!=DT_NULL;j++){
            uintptr_t v=dyn[j].d_un.d_ptr;
            auto addr=v>=base?v:base+v;
            switch(dyn[j].d_tag) {
                case DT_SYMTAB: symbols=reinterpret_cast<const Elf64_Sym*>(addr);break;
                case DT_STRTAB: names=reinterpret_cast<const char*>(addr);break;
                case DT_STRSZ: bytes=v;break;
                case DT_SYMENT: if(v!=sizeof(Elf64_Sym))return false;break;
                case DT_HASH:
                    if((addr&3) || !covers(addr,8))return false;
                    count=reinterpret_cast<const uint32_t*>(addr)[1];break;
            }
        }
        return symbols && names && count>0 && count<100000 && bytes>0 &&
            covers(reinterpret_cast<uintptr_t>(symbols),count*sizeof(*symbols)) &&
            !(reinterpret_cast<uintptr_t>(symbols)&7) &&
            covers(reinterpret_cast<uintptr_t>(names),bytes) && names[bytes-1]==0;
    }
    template<class T> T find(const char* name) const {
        T found=nullptr;
        for(size_t i=0;i<count;i++){
            const auto& s=symbols[i];
            if(ELF64_ST_TYPE(s.st_info)!=STT_FUNC || s.st_shndx==SHN_UNDEF || s.st_name>=bytes
                || strcmp(name,names+s.st_name)) continue;
            uintptr_t f=base+s.st_value;
            if(found || f<base || s.st_size<12 || (f&3) ||
                !covers(f,s.st_size,PF_R|PF_X))return nullptr;
            found=reinterpret_cast<T>(f);
        }
        return found;
    }
};
struct Libraries {
    Image ui,schema,graphics;
    bool uiOk=false,schemaOk=false,graphicsOk=false;
};
inline int visit(dl_phdr_info* p,size_t,void* data){
    if(!p || !p->dlpi_name) return 0;
    auto& l=*static_cast<Libraries*>(data);
    const char* path=p->dlpi_name;
    if(strncmp(path,"/system_ext/lib64/",18) && strncmp(path,"/system/lib64/",14)
            && strncmp(path,"/product/lib64/",15))return 0;
    const char* leaf=strrchr(path,'/');
    if(!leaf)return 0;
    Image candidate{};
    if(!strcmp(leaf,"/libhyper_os_ui_public.so") && candidate.read(*p)){
        l.ui=candidate;l.uiOk=true;
    } else if(!strcmp(leaf,"/libhyper_os_schema_public.so") && candidate.read(*p)){
        l.schema=candidate;l.schemaOk=true;
    } else if(!strcmp(leaf,"/libhyper_os_graphics_public.so") && candidate.read(*p)){
        l.graphics=candidate;l.graphicsOk=true;
    }
    return l.uiOk && l.schemaOk && l.graphicsOk;
}
inline bool launcher(){
    if(getuid()<10000 || getuid()>=100000) return false;
    FILE *f=fopen("/proc/self/cmdline","re");
    if(!f) return false;
    char name[64]={};
    size_t n=fread(name,1,sizeof(name)-1,f);
    fclose(f);
    return n>0 && !strcmp(name,"com.miui.home");
}
}
