#pragma once
#include "edge_match.h"

namespace home {
// The start callback is for the launcher scene, not arbitrary windows. Match
// the scene's own start, pause, stop and resume callbacks independently. All
// three lifecycle methods must use the same scene receiver and dispatcher.
struct PreviewSite {
    const uint32_t *start=nullptr,*inactive=nullptr,*dispatch=nullptr;
    static bool match(const HomeImage& image,PreviewSite& out) {
        const auto* p=image.code;
        const auto n=image.words;
        if(!p || !image.ro || n<512) return false;
        auto label=[&](size_t i,const char* text)->bool{
            if(i>=n-1) return false;
            size_t off=image.reference(i)-image.constants,len=strlen(text);
            return off<image.bytes && len<=image.bytes-off && !memcmp(image.ro+off,text,len);
        };
        auto call=[&](size_t i)->size_t {
            if(i>=n || p[i]>>26!=0x25) return n;
            ptrdiff_t t=ptrdiff_t(i)+HomeImage::branchWords(p[i]);
            return t<0 || size_t(t)>=n ? n : size_t(t);
        };
        constexpr uint32_t prologue[]={0xd102c3ff,0xa9067bfd,0xa90767fa,0xa9085ff8,0xa90957f6,
                                         0xa90a4ff4,0x910183fd};
        constexpr uint32_t finish[]={0xa94a4ff4,0xa94957f6,0xa9485ff8,0xa94767fa,
                                      0xa9467bfd,0x9102c3ff,0xd65f03c0};
        size_t start=n,pause=n,stop=n,resume=n;
        for(size_t i=0;i+0x320/4<=n;i++){
            if(p[i]==prologue[0] && !memcmp(p+i,prologue,sizeof(prologue)) &&
                    p[i+8]==0xaa0003f3 && p[i+12]==0xf9404274 && p[i+13]==0xf9400e96 &&
                    p[i+0x9c/4]==0xf9404274 && !memcmp(p+i+0x304/4,finish,sizeof(finish)) &&
                    label(i+0x58/4,"!PlatformScene on_start, ui_token:") &&
                    label(i+0xd8/4,"LauncherUi on_startLauncherUi on_start: engine changed")) {
                if(start!=n) return false;
                start=i;
            } else if(p[i]==0xd101c3ff && p[i+6]==0xaa0003f3 &&
                    p[i+0x94/4]==0xf9404275 && p[i+0x98/4]==0x910042a0 &&
                    label(i+0x50/4,"!PlatformScene on_pause, ui_token:")) {
                if(pause!=n) return false;
                pause=call(i+0x9c/4);
            } else if(p[i]==0xd10383ff && p[i+10]==0xaa0003f3 &&
                    p[i+0xa4/4]==0xf9404276 && p[i+0xa8/4]==0x910042c0 &&
                    label(i+0x60/4," PlatformScene on_stop, ui_token:")) {
                if(stop!=n) return false;
                stop=call(i+0xac/4);
            } else if(p[i]==0xd10603ff && p[i+10]==0xaa0003f3 &&
                    p[i+0xa8/4]==0xf9404274 && p[i+0xac/4]==0x91004280 &&
                    label(i+0x64/4,"\"PlatformScene on_resume, ui_token:")) {
                if(resume!=n) return false;
                resume=call(i+0xb0/4);
            }
        }
        constexpr uint32_t helper[]={0xa9be7bfd,0xa9014ff4,0x910003fd,0xf9400414,
                                     0x91028288,0xc8dffd08,0xf100091f};
        constexpr uint32_t route[]={0xd10343ff,0xa9087bfd,0xa90967fa,0xa90a5ff8,0xa90b57f6,
                                    0xa90c4ff4,0x910203fd,0xaa0103e8,0xaa0103f5};
        auto state=[&](size_t i,int value) {
            if(i+0x70/4>n || memcmp(p+i,helper,sizeof(helper))) return n;
            size_t k=i+0x38/4;
            if(value && p[k++]!=(0x52800008u|(unsigned(value)<<5))) return n;
            if(p[k]!=0x9102a280 || p[k+1]!=0x9102e281 ||
               p[k+2]!=(value?0x3903a688u:0x3903a69fu) || p[k+11]!=0xd65f03c0) return n;
            return call(k+3);
        };
        size_t dispatcher=state(pause,1);
        if(start==n || dispatcher>=n-40 || state(stop,2)!=dispatcher ||
            state(resume,0)!=dispatcher || memcmp(p+dispatcher,route,sizeof(route)) ||
            !label(dispatcher+0x98/4,"\x0blifecycle: \xc0\x04 -> \xc0\r, main_scene:")) return false;
        out={p+start,p+pause,p+dispatcher};
        return true;
    }
};
}
