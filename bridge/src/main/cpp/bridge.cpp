#include "home_symbols.h"
#include "leash_seed.h"
#include "local_close.h"
#include "preview_match.h"
#include "home_choice.h"
#include "drag_targets.h"
#include "quickstep_socket.h"
#include "registration_page.h"
#include "icon_origin.h"
#include <android/log.h>
#include <pthread.h>
#include <algorithm>
#include <cerrno>
#include <iterator>
#include <sys/timerfd.h>

using Hook=int(*)(void*,void*,void**);
using Loaded=void(*)(const char*,void*);
struct NativeAPI {uint32_t version;Hook hook;int(*unhook)(void*);};
namespace home {
static Hook install=nullptr;
static std::atomic_bool once{false},ready{false},backReady{false};
struct Result {uint64_t storage[5];};
struct Pair {uint64_t tag;void* value;};
using Monitor=Pair(*)(const char*,size_t,int);
using Receiver=Result(*)(void*,void*,const void*);
using OnMotion=void(*)(void*,uintptr_t,uintptr_t,void*);
using Int=int(*)(const void*);
using Time=int64_t(*)(const void*);
using Count=size_t(*)(const void*);
using Coordinate=float(*)(const void*);
using Raw=float(*)(const void*,size_t);
using SetLocation=void(*)(void*,float,float);
using Back=Result(*)(void*,const void*);
using End=Result(*)(void*);
static Monitor realMonitor;
static Receiver realReceiver;
static OnMotion realMotion;
static Int action,display,source,swipeEdge;
static Time eventTime,downTime;
static Count count;
static Coordinate backY;
static Raw rawX,rawY;
static SetLocation location;
static Back realStart,realProgress;
static End realCancel,realInvoke;
static thread_local int64_t monitorAt=0;
static thread_local uintptr_t monitorSite=0;
static thread_local int64_t activeDown=0;
static std::atomic<void*> muted{nullptr};
static uintptr_t forwardedTable[8]={};
using EdgeTouch=void(*)(void*,const void*);
static EdgeTouch realEdge;
static std::atomic_uintptr_t homeSite{0};

struct Callback {const uintptr_t* table;void* instance;const void* drop;};
#include "stock_consumer.h"

// Acknowledgements, batching, velocity history, task states and final animation
// ownership all stay with the real Quickstep channel. The wrapper submits only
// bottom navigation samples for the primary display, in their original order.
static void forward(void* event){
    int kind=action(event);
    if(kind==DOWN) {
        nbOverview.clear();
        activeDown=0;
        if(display(event)!=0 || (source(event)&0x1002)!=0x1002 || count(event)!=1) return;
        float y=rawY(event,0);
        if(!(y>=screenHeight.load()-bottomPx.load() && y<screenHeight.load())) return;
    } else if(!activeDown) return;
    int64_t down=downTime(event);
    if(kind!=DOWN && down!=activeDown) return;
    if(count(event)!=1 || (kind!=DOWN && kind!=UP && kind!=MOVE)) kind=CANCEL;
    Packet frame{};
    frame.action=kind;
    frame.down=down;
    frame.time=eventTime(event);
    // The existing input timestamp is the rendezvous key. No coordinates
    // go to SystemUI from the bottom receiver. It has its own native stream.
    float x=kind==CANCEL?0:rawX(event,0);
    float y=kind==CANCEL?0:rawY(event,0);
    if(!std::isfinite(x) || !std::isfinite(y)) {activeDown=0;return;}
    if(kind==UP || kind==CANCEL) activeDown=0;
    if(!channel.exchange(frame)) {
        if(frame.flags&TERMINAL) activeDown=0;
        return;
    }
    if(kind==DOWN) {activeDown=down;return;}
    if(!(frame.flags&TRACKING) || (kind!=MOVE && kind!=UP)) return;
    // Convert the SystemUI displacement back into the launcher's physical
    // coordinate space. Do not move or mirror the actual system pointer.
    float resolvedX=frame.x+frame.dx;
    float displacement=frame.lift>=0 ? frame.shift*frame.length+frame.slop : frame.lift;
    float resolvedY=frame.y-displacement;
    if(!std::isfinite(resolvedX) || !std::isfinite(resolvedY)
        || std::abs(x-resolvedX)>.51f || std::abs(y-resolvedY)>.51f) return;
    if((frame.flags&PAUSED) && frame.pause==1.f) {
        // Only settle subpixel jitter while holding. Keep the real event time
        // so native pause detection, release velocities and springs agree.
        resolvedY=std::round(resolvedY);
    }
    location(event,resolvedX,resolvedY);
    channel.applied(kind==UP);
}
static bool primaryFinger(const void*);
struct RoutedTouch {
    int64_t down=0;
    void* receiver=nullptr;
    int nativeSurface=0;
};
static thread_local RoutedTouch routed{};
static void dispatch(void* self,uintptr_t a,uintptr_t b,void* event) {
    if(!event){realMotion(self,a,b,event);return;}
    const int kind=action(event);
    const bool terminal=kind==UP || kind==CANCEL;
    bool online=connected.load(std::memory_order_acquire);
    if(kind==DOWN){
        routed={};
        activeDown=0;
        nbOverview.clear();
        if(online)channel.inputReady();
        // This receiver is the launcher's isolated swipe-up channel only.
        // Do not intercept regular app, launcher view, stylus, or secondary-display input.
        if(channel.forceEdge.load() && stock.finish && stock.verified.load()==self && self &&
                (caps.load()&CAP_BOTTOM_CONTROL) && primaryFinger(event)){
            const int h=screenHeight.load(),w=screenWidth.load(),band=bottomPx.load();
            float y=rawY(event,0),x=rawX(event,0);
            if(w>=320 && h>=320 && band>0 && y>=h-band && y<h && x>=0 && x<w && downTime(event)>0){
                int surface=channel.bottomSurface(downTime(event),eventTime(event));
                routed={downTime(event),self,surface};
                if(surface)nbChoice.set(0);
            }
        }
    }
    bool direct=routed.down && self==routed.receiver && downTime(event)==routed.down;
    if(direct && routed.nativeSurface){
        // Workspace and recent tasks must retain the original input receiver, from
        // DOWN all the way through UP/CANCEL, even if focus changes mid-swipe.
        if(online && (routed.nativeSurface&2))forward(event);
        realMotion(self,a,b,event);
        if(terminal){routed={};nbOverview.clear();}
        return;
    }
    if(online)stock.sample(self,event,kind,direct);
    if(direct){
        // Reproduce exactly the verified receiver's ACK and release convention;
        // the application and InputDispatcher keep their independent event copies.
        const int id=stock.eventId(event);
        stock.finish(b,a,id,1);
        stock.destroy(event);
        channel.bottomAcks++;
        if(online)channel.claimBottom(routed.down);
        if(terminal)routed={};
        return;
    }
    if(online)forward(event);
    realMotion(self,a,b,event);
    if(terminal)nbOverview.clear();
}

// The launcher calls GestureInputBackHelper with a borrowed MotionEvent.
// Its parent always acknowledges and drops the real event, even when this
// window yields. Do not mutate MotionEvent or fabricate another CANCEL.
struct EdgeSequence {
    void* view=nullptr;
    int64_t down=0;
    int side=-1;
    float x=0;
    int checks=0;
    bool taken=false,hiddenDown=false,deferred=false;
    int64_t possibleAt=0;
};
static thread_local EdgeSequence edge{};
using ToolType=int(*)(const void*,size_t);
static ToolType toolType;
static bool primaryFinger(const void* e){
    if(!toolType || display(e)!=0 || count(e)!=1 || (source(e)&0x1002)!=0x1002)return false;
    const int tool=toolType(e,0);
    return tool==0 || tool==1;
}
static void edgeTouch(void* self,const void* e) {
    if(!e || !self || !ready.load()) {edge={};realEdge(self,e);return;}
    const int kind=action(e);
    // Latch ownership for the whole sequence. No timeout, missing reservation,
    // or socket change can give an orphaned MOVE or a replayed DOWN to Home.
    if(kind==DOWN && channel.forceEdge.load() && primaryFinger(e)){
        if(connected.load())publishOrigin();
        edge={};
        edge.view=self;edge.down=downTime(e);
        // Only dispatch() may ask for the native bottom channel. A HOME
        // focus snapshot can lag an app launch. It must never admit the
        // launcher side recognizer, even for the first frame of the drag.
        edge.hiddenDown=edge.taken=true;
        const float x=rawX(e,0);
        if(x<channel.gateWidth.load() || x>=screenWidth.load()-channel.gateWidth.load())
            channel.heldEdges++;
        return;
    }
    if(kind!=DOWN && edge.hiddenDown && edge.view==self && edge.down==downTime(e)){
        if(kind==UP || kind==CANCEL) edge={};
        return;
    }
    if(!connected.load()) {edge={};realEdge(self,e);return;}
    if(kind==DOWN){
        publishOrigin();
        edge={};
        if(display(e)==0 && count(e)==1 && (source(e)&0x1002)==0x1002) {
            float x=rawX(e,0);
            int width=screenWidth.load();
            if(width>=320 && std::isfinite(x) && x>=0 && x<width) {
                edge.view=self;edge.down=downTime(e);edge.x=x;
                edge.side=x<width*.5f?0:1;
                const int margin=channel.gateWidth.load();
                const float y=rawY(e,0);
                if((x<margin || x>=width-margin) && y>=channel.gateTop.load() &&
                           y<screenHeight.load()-bottomPx.load()) edge.possibleAt=nowMillis();
                if(channel.reserved(edge.side,edge.down,true)) {
                    edge.hiddenDown=edge.taken=true;
                    return;
                }
            }
        }
    } else if(kind==MOVE && count(e)==1 && edge.view==self && edge.down>0
                && edge.down==downTime(e)){
        float dx=(rawX(e,0)-edge.x)*(edge.side?-1.f:1.f);
        if(!edge.taken && channel.reserved(edge.side,edge.down,false)) edge.taken=true;
        if(!edge.taken && edge.possibleAt>0 && dx>=0 &&
                channel.deferMove(edge.down,edge.possibleAt,!edge.deferred)){
            edge.deferred=true;
            return;
        }
        if(!edge.taken && dx>bottomPx.load()*.18f && edge.checks<3){
            Packet ask{};
            ask.action=STUB;ask.flags=edge.side;ask.down=edge.down;ask.time=eventTime(e);
            edge.checks++;
            // The permission reply and an asynchronously pushed
            // reservation can arrive in either order on the same socket.
            edge.taken=channel.exchange(ask) || channel.reserved(edge.side,edge.down,false);
        }
        if(edge.taken) return;
    } else edge={};
    realEdge(self,e);
}

static Pair monitor(const char* text,size_t len,int displayId){
    Pair value=realMonitor(text,len,displayId);
    monitorAt=0;
    monitorSite=0;
    if(ready.load() && !(value.tag&1) && value.value && !displayId && text && keyIs(text,len,"swipe-up")){
        monitorAt=nowMillis();
        monitorSite=reinterpret_cast<uintptr_t>(__builtin_return_address(0));
        homeSite.store(monitorSite);
        caps.fetch_or(4);
    }
    return value;
}
static bool sameInitializer(uintptr_t origin,uintptr_t next,int64_t at,int64_t now){
    return at>0 && now>=at && now-at<=160 && origin && next>origin
           && next-origin<=1024 && ((next-origin)&3)==0;
}

static Result receiver(void* manager,void* input,const void* callback) {
    // The two registrations occur in sequence in one launcher initializer.
    // Never hook the short InputMonitor.getChannel wrapper.
    auto site=reinterpret_cast<uintptr_t>(__builtin_return_address(0));
    bool wanted=input && sameInitializer(monitorSite,site,monitorAt,nowMillis());
    monitorAt=0;
    monitorSite=0;
    if(!wanted || !callback) return realReceiver(manager,input,callback);
    caps.fetch_or(8);
    auto copy=*static_cast<const Callback*>(callback);
    // The known FFI trait contains a bit mask and seven available methods.
    // Change only this instance's on_motion_event entry. Key, focus, drag,
    // batching and disposal keep their stock handlers.
    if(copy.table && copy.instance && copy.table[0]==0x7f && copy.table[4]
       && (!realMotion || reinterpret_cast<uintptr_t>(realMotion)==copy.table[4])) {
        if(!realMotion) {
            realMotion=reinterpret_cast<OnMotion>(copy.table[4]);
            memcpy(forwardedTable,copy.table,sizeof(forwardedTable));
            forwardedTable[4]=reinterpret_cast<uintptr_t>(dispatch);
        }
        const bool stockSupport=stock.install(copy,dropStock);
        copy.table=forwardedTable;
        auto result=realReceiver(manager,input,&copy);
        if(!(result.storage[0]&255)){
            const int approval=stockSupport && stock.finish && toolType ? CAP_BOTTOM_CONTROL:0;
            caps.fetch_or(16|(stockSupport?CAP_STOCK:0)|approval);
        }
        channel.state();
        return result;
    }
    return realReceiver(manager,input,callback);
}

// Suppress the redundant launcher's app-side begin/progress/cancel sequence
// solely while SystemUI confirms the same edge gesture. Never swallow an
// actual launcher invocation. Let WM dispose its original monitor normally.
static Result started(void* cb,const void* e){
    muted.store(nullptr);
    if(cb && e && backReady.load() && connected.load()){
        Packet p{};
        p.action=SIDE;p.flags=swipeEdge(e);p.y=backY(e);
        if((p.flags==0 || p.flags==1) && std::isfinite(p.y) && channel.exchange(p)){
            muted.store(cb);
            return {};
        }
    }
    return realStart(cb,e);
}
static Result progressed(void* cb,const void* e){
    if(cb && muted.load()==cb) return {};
    return realProgress(cb,e);
}
static Result cancelled(void* cb){
    void* match=cb;
    if(cb && muted.compare_exchange_strong(match,nullptr)) return {};
    return realCancel(cb);
}
static Result invoked(void* cb){
    void* match=cb;
    muted.compare_exchange_strong(match,nullptr);
    return realInvoke(cb);
}

static bool plainEntry(const uint32_t* code){
    if(!code) return false;
    // Reject short forwarding stubs and any PC-relative instructions in
    // the prologue. The module only accepts the known straight-line ABI.
    for(int i=0;i<5;i++){
        uint32_t w=code[i];
        if((w&0x7c000000u)==0x14000000u || (w&0xff000000u)==0x54000000u
           || (w&0x7c000000u)==0x34000000u || (w&0x1f000000u)==0x10000000u
           || (w&0x3b000000u)==0x18000000u || (w&0xfe000000u)==0xd6000000u) return false;
    }
    return true;
}
template<class T> bool bind(T address,T replacement,T& original){
    return address && plainEntry(reinterpret_cast<const uint32_t*>(address))
        && install(reinterpret_cast<void*>(address),reinterpret_cast<void*>(replacement),
           reinterpret_cast<void**>(&original))==0 && original;
}
static LeashSeed leashSeed{};
using SceneCallback=void(*)(void*);
static SceneCallback realSceneStart=nullptr,renderInactive=nullptr;
[[maybe_unused]] static void sceneStart(void* self) {
    realSceneStart(self);
    constexpr int required=CAP_PREVIEW|CAP_FRAMES|CAP_WRAPPER;
    if(!self || !renderInactive || !connected.load() || (caps.load()&required)!=required) return;
    int64_t down=channel.beginPreview();
    if(!down) return;
    int state=nbFrames.current();
    if(state==1) {
        // The same borrowed receiver as the launcher's lifecycle callbacks.
        // Request rendering without dispatching onResume or requesting focus.
        // Normal on_stop/on_resume own any subsequent state transition.
        unsigned char* scene=nullptr;
        memcpy(&scene,static_cast<unsigned char*>(self)+0x80,sizeof(scene));
        if(!scene || (uintptr_t(scene)&7)) return;
        renderInactive(scene+0x10);
    }
    channel.previewStarted(down,state);
}
static LocalClose local{};
static bool leashAbi=false,localAbi=false;
__attribute__((noinline,unused)) static void applyLocal(void* tx,void* param){
    auto* from=static_cast<const uint32_t*>(__builtin_return_address(0));
    if(tx && (caps.load()&CAP_LOCAL) && connected.load()) local.adjust(from,param);
    local.original(tx,param);
}
__attribute__((noinline,unused)) static void setupLeash(void* outer,const void* change,int order,
                                                  const void* info,void* tx,int flags) {
    auto* from=static_cast<const uint32_t*>(__builtin_return_address(0));
    leashSeed.original(outer,change,order,info,tx,flags);
    if((caps.load()&CAP_WRAPPER)!=0 && connected.load())
        leashSeed.apply(from,tx,outer,change);
}
static void setup(Libraries& libs){
    auto& ui=libs.ui;
    stock.resolve(ui);
    toolType=ui.find<ToolType>("input_MotionEvent_getToolType");
    leashAbi=leashSeed.resolve(ui);
    localAbi=libs.graphicsOk && local.resolve(ui,libs.graphics);
    auto get=libs.schema.find<GetBinder>("Bundle_get_spibinder");
    auto newMonitor=ui.find<Monitor>("input_InputManager_monitorGestureInput");
    auto create=ui.find<Receiver>("input_InputEventReceiver_new");
    action=ui.find<Int>("input_MotionEvent_getActionMasked");
    display=ui.find<Int>("input_MotionEvent_getDisplayId");
    source=ui.find<Int>("input_MotionEvent_getSource");
    count=ui.find<Count>("input_MotionEvent_getPointerCount");
    eventTime=ui.find<Time>("input_MotionEvent_getEventTime");
    downTime=ui.find<Time>("input_MotionEvent_getDownTime");
    rawX=ui.find<Raw>("input_MotionEvent_getRawX");
    rawY=ui.find<Raw>("input_MotionEvent_getRawY");
    location=ui.find<SetLocation>("input_MotionEvent_setLocation");
    swipeEdge=ui.find<Int>("BackMotionEvent_get_swipe_edge");
    backY=ui.find<Coordinate>("BackMotionEvent_get_touch_y");
    descriptor=AIBinder_Class_define(NAME,[](void* p)->void*{return p;},[](void*){},
            [](AIBinder*,transaction_code_t,const AParcel*,AParcel*)->binder_status_t{return STATUS_UNKNOWN_TRANSACTION;});
    if(!descriptor || !get) return;
    bool bottom=action && display && source && count && eventTime && downTime && rawX && rawY && location
        && bind(create,receiver,realReceiver)
        && bind(newMonitor,monitor,realMonitor);
    if(bottom) caps.fetch_or(1|CAP_STREAM|CAP_GATE|(toolType?CAP_EXCLUSIVE:0));
    ready.store(bottom);
    bool side=swipeEdge && backY
        && bind(ui.find<End>("IOnBackInvokedCallback_on_back_cancelled"),cancelled,realCancel)
        && bind(ui.find<End>("IOnBackInvokedCallback_on_back_invoked"),invoked,realInvoke)
        && bind(ui.find<Back>("IOnBackInvokedCallback_on_back_progress"),progressed,realProgress)
        && bind(ui.find<Back>("IOnBackInvokedCallback_on_back_started"),started,realStart);
    if(side) caps.fetch_or(2);
    backReady.store(side);
    if(!bind(get,bundleGet,originalBinder)) return;
    __android_log_print(ANDROID_LOG_INFO,"NativeBack","Quickstep capabilities %d",caps.load());
}
static void attachEdge(){
    // The actual swipe-up call site identifies the loaded Home image. Never
    // search or patch an unrelated library. Scan outside the linker callback.
    HomeImage image{};
    image.pc=homeSite.load();
    if(!image.pc || !dl_iterate_phdr(HomeImage::visitOwner,&image)) return;
    auto entry=image.resolve();
    if(!entry || !plainEntry(entry)) return;
    caps.fetch_or(32);
    EdgeTouch address=reinterpret_cast<EdgeTouch>(const_cast<uint32_t*>(entry));
    if(bind(address,edgeTouch,realEdge)) {
        edgePinned.store(retainEntryPage(entry));
        caps.fetch_or(64|CAP_RESERVE|(toolType?CAP_EDGE_POLICY:0));
    }
    channel.state();
}
static void attachDrag(){
    DragSite v{};
    if(!findLauncherMethods([&](const uint32_t* p,size_t n){return v.find(p,n);}))return;
    if(!plainEntry(v.target)||!plainEntry(v.crop)||!plainEntry(v.blur))return;
    nbDrag.x=v.x;nbDrag.y=v.y;nbDrag.progress=v.progress;nbDrag.set=v.set;
    auto bindLeaf=[](const uint32_t* addr,void (*hook)(),void*& base){
        return bind<void*>(const_cast<uint32_t*>(addr),reinterpret_cast<void*>(hook),base)
            && retainEntryPage(addr)>0;
    };
    if(bindLeaf(v.crop,nbCropQuery,nbDrag.crop) && bindLeaf(v.target,nbAppTarget,nbDrag.target)
            && bindLeaf(v.blur,nbRadius,nbDrag.blur))caps.fetch_or(CAP_DRAG);
}
static void attachOverview(){
    OverviewSite site{};
    if(!findLauncherMethods([&](const uint32_t* p,size_t n){return site.find(p,n);}))return;
    if(bind<void*>(const_cast<uint32_t*>(site.homeHold),reinterpret_cast<void*>(nbOverviewHomeHold),
                    nbOverview.original) && retainEntryPage(site.homeHold)>0)caps.fetch_or(CAP_OVERVIEW);
}
static bool attachHomeChoice(){
    ChoiceSite site{};
    if(!findLauncherMethods([&](const uint32_t *p,size_t n){return site.find(p,n);}))return false;
    if(!plainEntry(site.up) || !plainEntry(site.hold) || !install)return true;
    nbChoice.from=site.from;
    if(bind<void*>(const_cast<uint32_t*>(site.hold),reinterpret_cast<void*>(nbSideNoHold),nbChoice.hold)
            && retainEntryPage(site.hold)>0
            && bind<void*>(const_cast<uint32_t*>(site.up),reinterpret_cast<void*>(nbSideTarget),nbChoice.original)
            && retainEntryPage(site.up)>0){
        attachDrag();
        attachOverview();
        caps.fetch_or(CAP_CHOICE);
        channel.state();
    }
    return true;
}
static void* init(void*){
    for(int i=0;i<300;i++){
        Libraries libs{};
        dl_iterate_phdr(visit,&libs);
        if(libs.uiOk && libs.schemaOk){setup(libs);break;}
        usleep(5000);
    }
    for(int i=0;i<500 && ready.load();i++){
        if(homeSite.load()){attachEdge();break;}
        usleep(10000);
    }
    // Under memory pressure Flutter can map its snapshot after the first
    // few seconds. Retry only while no matching entry has been touched.
    constexpr int delaysMs[]={180,180,180,180,250,350,500,750,1000,1500,2000,3000,5000,8000,12000,16000};
    for(int delay:delaysMs){
        if(!(caps.load()&64))break;
        timespec wait{delay/1000,(delay%1000)*1000000L};
        while(nanosleep(&wait,&wait)!=0 && errno==EINTR){}
        if(attachHomeChoice())break;
    }
    return nullptr;
}
static void loaded(const char*,void*){}
} // namespace home
extern "C" __attribute__((visibility("default"),used))
Loaded native_init(const NativeAPI* api){
    using namespace home;
    if(!api || !api->hook || !launcher() || once.exchange(true)) return loaded;
    install=api->hook;
    pthread_t worker;
    if(!pthread_create(&worker,nullptr,init,nullptr)) pthread_detach(worker);
    return loaded;
}
