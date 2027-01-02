#pragma once
#include "icon_sample.h"
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/looper.h>
#include <sys/socket.h>
#include <unistd.h>
#include <poll.h>
#include <time.h>
#include <atomic>
#include <mutex>
#include <cstdint>
#include <cstring>
#include <cmath>

namespace home {
constexpr int MAGIC=0x4e420203;
constexpr char NAME[]="dev.local.nativeback.IQuickstepProgress";
constexpr char KEY[]="dev.local.nativeback.quickstep.v3";
#include "quickstep_frames.h"
constexpr int CAP_STREAM=128, CAP_ICON=256, ICON=10, CAP_RESERVE=512, RESERVE=11;
constexpr int CAP_RELEASE=1024, RELEASE=12, RETIRE=13, BIND_RECENTS=17, CAP_GATE=2048, CAP_WRAPPER=4096, CAP_FRAMES=8192;
constexpr int WAIT_FRAME=16, CAP_LOCAL=32768, CAP_PREVIEW=16384, PREVIEW=14, CAP_SCENES=65536;
constexpr int EDGE_POLICY=23, CAP_EDGE_POLICY=1<<21, CAP_EXCLUSIVE=1<<22;
constexpr int EXCLUSIVE_STATUS=24,SURFACE=25,CAP_BOTTOM_CONTROL=1<<23;
constexpr int CAP_OVERVIEW=1<<20, OVERVIEW_ACK=21, HOLD_REPORT=22, OVERVIEW_ELIGIBLE=16;
constexpr int CAP_DRAG=1<<19, DRAG_REPORT=20, CAP_CHOICE=1<<18, CAP_STOCK=1<<17, STOCK_FRAME=18, STOCK_STATUS=19;
static void stockPacket(const Packet&,bool);
static void stockReset();
constexpr int HIDE=0, ARM=1, SAMPLE=2;
struct PreviewGate {
    int64_t down=0,since=0;
    bool consumed=false;
    void accept(const Packet& p,int64_t key,int64_t now) {
        if(p.flags==HIDE && down==p.down){*this={};return;}
        if(p.flags!=ARM || p.down<=0 || p.down!=key || p.down==down ||
                p.time<p.down || p.time>now || now-p.time>135) return;
        down=p.down;since=p.time;consumed=false;
    }
    int64_t take(int64_t key,int64_t now){
        if(!down || down!=key || consumed || now<since || now-since>155) return 0;
        consumed=true;
        return down;
    }
};
static std::atomic_int caps{0};
static std::atomic_int edgePinned{0};
static std::atomic_int iconPinned{0};
static std::atomic_int screenWidth{0},screenHeight{0},bottomPx{0};
static std::atomic_bool connected{false};
static AIBinder_Class* descriptor=nullptr;
static AIBinder *peer=nullptr;
static std::mutex handshake;
using GetBinder=AIBinder* (*)(const void*,const char*,size_t);
static GetBinder originalBinder;

inline int64_t nowMillis(){
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC,&ts);
    return ts.tv_sec*1000LL+ts.tv_nsec/1000000;
}
struct Quickstep {
    std::mutex lock;
    int fd=-1,serial=0,used=0,received=0,holds=0,timeouts=0;
    int delivered=0,unmatched=0;
    bool streaming=false;
    StreamFrames stream;
    int64_t retired=0;
    int64_t lastHold=0,active=0,direct=0;
    std::atomic_int64_t bottomOwner{0};
    std::atomic_int bottomAcks{0},bottomBegins{0},bottomMoves{0},bottomEnds{0},bottomStops{0},bottomErrors{0};
    int announcedCaps=-1;
    void publishCapabilities(){
        if(fd<0)return;
        Packet p{};p.action=STATE;p.flags=caps.load();p.reserved=edgePinned.load();
        p.down=iconPinned.load();
        if(announcedCaps!=p.flags && sendFrame(p))announcedCaps=p.flags;
    }
    void reportOwnership(){
        publishCapabilities(); // retry a missed nonblocking announcement
        if(!(caps.load()&CAP_EXCLUSIVE))return;
        Packet note{};
        note.action=EXCLUSIVE_STATUS;
        note.flags=forceEdge.load()?1:0;
        note.reserved=heldEdges.load();
        note.down=bottomAcks.load();note.time=bottomBegins.load();
        note.x=float(bottomMoves.load());note.y=float(bottomEnds.load());
        note.dx=float(bottomStops.load());note.lift=float(bottomErrors.load());
        sendFrame(note);
    }
    int64_t reservedDown=0;
    PreviewGate preview{};
    int deferred=0;
    std::atomic_bool forceEdge{false};
    std::atomic_int heldEdges{0},lateEdges{0};
    std::atomic_int gateWidth{0},gateTop{0};
    int reservedEdge=-1,reservations=0,fromDown=0;
    // The launcher stub consumes reservedEdge once. The HOME controller
    // independently verifies the same physical DOWN and side afterwards.
    int homeEdge=-1;
    ALooper* loop=nullptr;
    bool sendFrame(const Packet& p) const {
        return fd>=0 && send(fd,&p,sizeof(p),MSG_NOSIGNAL|MSG_DONTWAIT)==sizeof(p);
    }
    void reportHolds(){
        if(!(caps.load()&CAP_OVERVIEW))return;
        Packet p{};p.action=HOLD_REPORT;
        p.flags=__atomic_load_n(&nbOverview.appCount,__ATOMIC_RELAXED);
        p.reserved=__atomic_load_n(&nbOverview.homeCount,__ATOMIC_RELAXED);
        p.down=__atomic_load_n(&nbOverview.sideCount,__ATOMIC_RELAXED);
        sendFrame(p);
    }
    void report(){
        Packet m{};
        m.action=REPORT;
        m.flags=used; m.reserved=timeouts; m.down=holds; m.time=received;
        memcpy(&m.x,&delivered,sizeof(delivered));
        memcpy(&m.y,&unmatched,sizeof(unmatched));
        memcpy(&m.dx,&reservations,sizeof(reservations));
        memcpy(&m.lift,&fromDown,sizeof(fromDown));
        memcpy(&m.shift,&deferred,sizeof(deferred));
        int held=heldEdges.load(),late=lateEdges.load();
        memcpy(&m.length,&held,sizeof(held));memcpy(&m.slop,&late,sizeof(late));
        sendFrame(m);reportOwnership();
    }
    int64_t overviewDown=0;
    void agreeOverview(const Packet& p){
        if(p.down<=0 || p.down!=active || p.down==overviewDown ||
                (p.flags&(ACCEPT|TRACKING|OVERVIEW_ELIGIBLE))!=(ACCEPT|TRACKING|OVERVIEW_ELIGIBLE) ||
                p.action!=MOVE || !(caps.load()&CAP_OVERVIEW) || !streaming)return;
        const auto age=nowMillis()-p.time;
        if(age<0 || age>100 || p.time<p.down || p.time-p.down>1800)return;
        Packet reply{};
        reply.action=OVERVIEW_ACK;reply.down=p.down;reply.time=p.time;
        reply.flags=__atomic_load_n(&nbOverview.appCount,__ATOMIC_RELAXED);
        reply.reserved=__atomic_load_n(&nbOverview.homeCount,__ATOMIC_RELAXED);
        nbOverview.arm();
        if(sendFrame(reply))overviewDown=p.down;
        else nbOverview.clear();
    }
    void disconnect(){
        nbOverview.clear();overviewDown=0;
        // Drop only this connection's input ownership. The persistent switch
        // lives in SystemUI. A dead peer must never keep blocking new swipes.
        forceEdge.store(false);
        connected.store(false);
        stockReset();
        nbPose.clear();
        if(loop) {ALooper_removeFd(loop,fd);ALooper_release(loop);loop=nullptr;}
        if(fd>=0) close(fd);
        fd=-1;active=direct=0;bottomOwner.store(0);lastHold=0;retired=0;streaming=false;
        reservedDown=0;reservedEdge=homeEdge=-1;reservations=fromDown=deferred=0;
        preview={};
        gateWidth.store(0);gateTop.store(0);
        stream.clear();
    }
    bool newConnection(int handle,int width,int height,int band){
        std::lock_guard<std::mutex> lk(lock);
        disconnect();
        fd=handle;announcedCaps=-1;
        screenWidth.store(width);
        screenHeight.store(height);
        bottomPx.store(band);
        Packet msg{};msg.action=READY;msg.flags=caps.load();msg.reserved=edgePinned.load();
        msg.down=iconPinned.load();
        pollfd pf{fd,POLLIN,0};
        if(!sendFrame(msg) || poll(&pf,1,40)<=0 || !(pf.revents&POLLIN)
            || recv(fd,&msg,sizeof(msg),MSG_DONTWAIT)!=sizeof(msg)
            || msg.action!=READY || msg.flags!=MAGIC) {
            disconnect();
            return false;
        }
        streaming=(msg.reserved&CAP_STREAM)!=0;
        forceEdge.store(streaming && (msg.reserved&CAP_EXCLUSIVE) &&
                (caps.load()&CAP_EXCLUSIVE) && msg.dx==1.f);
        if(streaming && (msg.reserved&CAP_GATE) && msg.x>=10 && msg.x<=150 && msg.y>=50 && msg.y<=650){
            gateTop.store(int(msg.y));gateWidth.store(int(msg.x));
        }
        used=received=holds=timeouts=delivered=unmatched=0;
        connected.store(true);
        return true;
    }
    void state(){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0) return;
        publishCapabilities();
    }
    void rememberHold(const Packet& p){
        if(p.down==active && p.down>0 && lastHold!=p.down && p.pause==1.f && (p.flags&PAUSED)){
            lastHold=p.down;holds++;report();
        }
    }
    // All commands originate from SystemUI. Home may receive the physical
    // timestamp first or the matching approved samples first. Join by DOWN,
    // without retaining Android events or waiting for the other process.
    void publishBottom(const Packet& p){
        if(p.down!=direct || !direct)return;
        agreeOverview(p);
        stockPacket(p,true);
        received++;
        if(p.action==UP || p.action==CANCEL || !(p.flags&ACCEPT)){
            retired=std::max(retired,direct);
            direct=active=0;
            report();
        }
    }
    void syncBottom(){
        auto id=bottomOwner.load();
        if(!id || id<=retired || id==direct || !streaming)return;
        if(direct)retired=std::max(retired,direct);
        direct=active=id;lastHold=0;
        if(stream.owner!=id)return;
        for(int i=0;i<stream.count && direct==id;i++){
            const auto& p=stream.queue[(stream.next+StreamFrames::N-stream.count+i)%StreamFrames::N];
            publishBottom(p);
        }
        stream.clear();
    }
    void claimBottom(int64_t id){
        if(id<=0)return;
        bottomOwner.store(id);
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0 || !streaming)return;
        watch();
        syncBottom();
        drain();
    }
    void pushed(const Packet& p){
        if(p.id) return;
        if(p.action==STOCK_FRAME){
            if(streaming && (caps.load()&CAP_STOCK)) {
                const bool permit=p.down==reservedDown && p.reserved==homeEdge && homeEdge>=0 && homeEdge<=1;
                if(p.flags==DOWN && permit)homeEdge=-1;
                stockPacket(p,permit);
            }
            return;
        }
        if(p.action==PREVIEW) {
            if(!streaming || !(caps.load()&CAP_PREVIEW)) return;
            if(p.flags==SAMPLE && preview.consumed && p.down==reservedDown && p.down==preview.down) {
                Packet result{};
                result.down=p.down;result.action=PREVIEW;result.time=preview.since;
                result.flags=SAMPLE;result.reserved=nbFrames.current();
                sendFrame(result);
            } else preview.accept(p,reservedDown,nowMillis());
            return;
        }
        if(p.action==BIND_RECENTS) {
            const int64_t age=nowMillis()-p.time;
            if(age>=0 && age<48)
                nbPose.bind(p.down,p.flags,p.reserved,__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE));
            return;
        }
        if(p.action==RELEASE || p.action==RETIRE) {
            Packet reply{};
            reply.action=p.action;
            reply.down=p.down;
            reply.time=p.time;
            if(p.action==RELEASE) {
                const int64_t age=nowMillis()-p.time;
                const uint64_t id=__atomic_load_n(&nbIconState.serial,__ATOMIC_ACQUIRE);
                constexpr int required=CAP_RELEASE|CAP_WRAPPER|CAP_FRAMES;
                const int scheduler=nbFrames.current();
                reply.reserved=scheduler;
                if((caps.load()&required)==required && p.reserved>0 && age>=0 && age<48 &&
                        ((p.down>0 && id==uint64_t(p.down)) || p.down==-int64_t(p.reserved)) &&
                        !(id&1) && p.length==float(screenWidth.load()) &&
                        p.slop==float(screenHeight.load())) {
                    if(scheduler!=2) reply.flags=WAIT_FRAME;
                    else if(nbPose.arm(id,screenWidth.load(),screenHeight.load(),
                                       p.x,p.y,p.dx,p.lift,p.shift,p.reserved,p.down,
                                       p.pause==1.f && (caps.load()&CAP_SCENES))) reply.flags=ACCEPT;
                }
            } else if(p.down!=0 && p.down==__atomic_load_n(&nbPose.ticket,__ATOMIC_ACQUIRE)){
                reply.flags=int(__atomic_load_n(&nbPose.mask,__ATOMIC_ACQUIRE));
                reply.reserved=int(__atomic_load_n(&nbPose.kind,__ATOMIC_RELAXED));
                reply.x=__atomic_load_n(&nbPose.confirmed,__ATOMIC_ACQUIRE)?1.f:0.f;
                reply.y=float(__atomic_load_n(&nbPose.reason,__ATOMIC_RELAXED));
                reply.dx=float(__atomic_load_n(&nbPose.seeded,__ATOMIC_ACQUIRE));
                reply.lift=float(__atomic_load_n(&nbPose.localCount,__ATOMIC_ACQUIRE));
                if(!reply.lift) reply.lift=-float(__atomic_load_n(&nbPose.localSkip,__ATOMIC_RELAXED));
                reply.shift=float(__atomic_load_n(&nbPose.localFirst,__ATOMIC_RELAXED));
                reply.length=float(__atomic_load_n(&nbPose.localLast,__ATOMIC_RELAXED));
                reply.slop=float(__atomic_load_n(&nbPose.scene,__ATOMIC_ACQUIRE));
                reply.pause=nbPose.noSource()?1.f:0.f;
                nbPose.clear();
            }
            sendFrame(reply);
            return;
        }
        if(p.action==EDGE_POLICY){
            if(p.id==0 && streaming && (caps.load()&CAP_EXCLUSIVE) && (p.flags==0 || p.flags==2)){
                forceEdge.store(p.flags==2);
                report();
            }
            return;
        }
        if(p.action==RESERVE){
            if(p.down>0 && p.down>=reservedDown && p.flags>=0 && p.flags<=3) {
                reservedDown=p.down;reservedEdge=homeEdge=p.flags;
            }
            return;
        }
        if(p.action==HOLD) {rememberHold(p);return;}
        if(p.action==STATE && p.down>=320 && p.down<=16384 && p.time>=320 && p.time<=16384 && p.flags>=20 && p.flags<=200){
            screenWidth.store(int(p.down));
            screenHeight.store(int(p.time));
            bottomPx.store(p.flags);
            return;
        }
        if(!streaming || p.action<DOWN || p.action>CANCEL || p.down<=0 || p.time<p.down) return;
        delivered++;
        syncBottom();
        if(p.down==direct){publishBottom(p);return;}
        agreeOverview(p);
        if(p.down>retired && p.time>=nowMillis()-110) stream.add(p);
        if(p.action==UP || p.action==CANCEL || !(p.flags&ACCEPT)) report();
    }
    void drain(){
        for(int i=0;i<40;i++){
            Packet pkt;
            ssize_t n=recv(fd,&pkt,sizeof(pkt),MSG_DONTWAIT);
            if(n==0) {disconnect();return;}
            if(n!=sizeof(pkt)) return;
            pushed(pkt);
        }
    }
    // Only a matching and still active TYPE_RETURN_TO_HOME may wake the
    // launcher. No lock is held across a call into the launcher engine.
    int64_t beginPreview(){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0 || !streaming) return 0;
        drain();
        if(fd<0) return 0;
        return preview.take(reservedDown,nowMillis());
    }
    void previewStarted(int64_t down,int state){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0 || !preview.consumed || preview.down!=down || reservedDown!=down) return;
        Packet ack{};
        ack.action=PREVIEW;ack.time=nowMillis();ack.down=down;ack.flags=ARM;ack.reserved=state;
        sendFrame(ack);
    }
    // Only the redundant edge recognizer yields. Never suppress raw input
    // to WM, the app, swipe-up, the drawer, or a different gesture.
    bool reserved(int side,int64_t down,bool begin){
        if(side<0 || side>1 || down<=0) return false;
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0 || !streaming) return false;
        drain();
        if(begin && fd>=0 && reservedDown<down && nowMillis()-down<25){
            pollfd p{fd,POLLIN,0};
            constexpr timespec limit{0,2350000};
            if(ppoll(&p,1,&limit,nullptr)>0) drain();
        }
        if(fd<0 || reservedDown!=down || reservedEdge!=side) return false;
        const int64_t age=nowMillis()-down;
        if(age<0 || age>330) return false;
        reservedEdge=-1;
        reservations++;
        if(begin) fromDown++;
        report();
        return true;
    }
    // Defer only the redundant recognizer's first movement while SystemUI
    // is checking focus. The monitor, app and Home input ACKs never wait.
    // A refusal, another edge, lost peer or a missed deadline passes through.
    bool deferMove(int64_t down,int64_t at,bool first) {
        const int64_t delta=nowMillis()-at;
        if(down<=0 || delta<0 || delta>=24 || !gateWidth.load()) return false;
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0 || !streaming || reservedDown>=down) return false;
        if(first) deferred++;
        return true;
    }
    static int readable(int handle,int events,void* context){
        auto& self=*static_cast<Quickstep*>(context);
        std::unique_lock<std::mutex> lk(self.lock,std::try_to_lock);
        if(!lk) return 1;
        if(self.fd!=handle) return 0;
        if(events&(ALOOPER_EVENT_HANGUP|ALOOPER_EVENT_ERROR|ALOOPER_EVENT_INVALID)){
            self.disconnect();
            return 0;
        }
        self.drain();
        return self.fd==handle?1:0;
    }
    // Keep incoming release messages independent of future finger motion.
    // Register only on the looper receiving the real primary display events.
    void inputReady(){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(lk && fd>=0 && !loop) watch();
    }
    void watch(){
        if(loop) return;
        auto* l=ALooper_forThread();
        if(l && ALooper_addFd(l,fd,ALOOPER_POLL_CALLBACK,ALOOPER_EVENT_INPUT,readable,this)>=0){
            ALooper_acquire(l);
            loop=l;
        }
    }
    // No round trip on the normal path. Keep the stock DOWN while waiting
    // for SystemUI to finish its foreground/exclusion checks. Never replay
    // a late sample or block a whole vsync for an unmatched timestamp.
    bool take(Packet& f){
        drain();
        if(fd<0) return false;
        if(stream.owner==f.down && stream.count==1 && !stream.queue[0].flags) {
            retired=f.down;active=0;stream.clear();f.flags=TERMINAL;
            return false;
        }
        bool found=stream.find(f);
        if(!found && f.action==DOWN) return true;
        if(!found && f.action!=CANCEL && !stream.superseded(f)) {
            pollfd pf{fd,POLLIN,0};
            const timespec budget{0,1350000};
            if(ppoll(&pf,1,&budget,nullptr)>0){
                drain();
                found=stream.find(f);
            }
        }
        if(fd<0) return false;
        const bool accepted=found && (f.flags&ACCEPT);
        if(accepted)agreeOverview(f);
        if(accepted) received++;
        else if(!found && f.action!=CANCEL) unmatched++;
        if(f.action==UP || f.action==CANCEL || (found && !(f.flags&ACCEPT))){
            if(overviewDown==f.down)reportHolds();
            retired=f.down;active=0;stream.clear();report();
            if(!accepted) f.flags=TERMINAL;
        }
        return accepted;
    }
    // A late transport frame never replaces a newer physical event. Neither
    // the input dispatcher nor the launcher UI waits indefinitely for Shell.
    bool exchange(Packet& f){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk || fd<0) return false;
        if(f.action==DOWN) {watch();active=f.down;lastHold=0;}
        if(streaming && f.action<=CANCEL) return take(f);
        serial=serial>=0x7ffffffe?1:serial+1;
        f.id=serial;
        if(!sendFrame(f)) return false;
        pollfd pf{fd,POLLIN,0};
        int64_t limit=nowMillis()+(f.action==SURFACE ? 6 :
                (f.action==DOWN ? 8 : (f.action==SIDE ? 5 : (f.action==STUB ? 4 : 3))));
        for(int i=0;i<(f.action==SURFACE?24:6);i++){
            int wait=int(limit-nowMillis());
            if(wait<0 || poll(&pf,1,wait)<=0) break;
            if(pf.revents & (POLLERR|POLLHUP|POLLNVAL)) {disconnect();return false;}
            Packet reply{};
            if(recv(fd,&reply,sizeof(reply),MSG_DONTWAIT)!=sizeof(reply)) break;
            if(!reply.id) {pushed(reply);continue;}
            if(reply.id!=f.id || f.action!=reply.action || f.down!=reply.down) continue;
            f=reply;
            if(f.action<=CANCEL && (reply.flags&ACCEPT)) received++;
            if(f.action==UP || f.action==CANCEL) {active=0;report();}
            return (reply.flags&ACCEPT)!=0;
        }
        timeouts++;report();
        return false;
    }
    // Only once per physical DOWN. No coordinates leave the input receiver.
    // The normal gesture handler receives the original event object and ack.
    int bottomSurface(int64_t down,int64_t when){
        if(down<=0 || when<down || !connected.load())return 0;
        Packet query{};
        query.action=SURFACE;
        query.flags=0; // Only the physical swipe-up receiver can use this path.
        query.down=down;
        query.time=when;
        return exchange(query) ? query.flags : 0;
    }
    void applied(bool terminal){
        std::unique_lock<std::mutex> lk(lock,std::try_to_lock);
        if(!lk) return;
        used++;
        if(terminal || used%16==0) report();
    }
};
static Quickstep channel;

// Require a connected local sequenced-packet socket from the platform domain.
inline bool localPlatformSocket(int fd) {
    ucred cred{};
    socklen_t n=sizeof(cred);
    int type=0;
    if(getsockopt(fd,SOL_SOCKET,SO_PEERCRED,&cred,&n) || n!=sizeof(cred)
        || cred.uid<10000 || cred.uid>=100000 || cred.pid<=0 || cred.uid==getuid()) return false;
    n=sizeof(type);
    if(getsockopt(fd,SOL_SOCKET,SO_TYPE,&type,&n) || type!=SOCK_SEQPACKET) return false;
    char context[160]={};
    n=sizeof(context)-1;
    return !getsockopt(fd,SOL_SOCKET,SO_PEERSEC,context,&n)
        && (!strncmp(context,"u:r:platform_app:",17) || !strncmp(context,"u:r:system_ui:",14));
}
inline int openQuickstep(AIBinder* p,int& width,int& height,int& band) {
    AParcel *req=nullptr,*out=nullptr;
    if(!AIBinder_isRemote(p) || !AIBinder_associateClass(p,descriptor)
       || AIBinder_prepareTransaction(p,&req)!=STATUS_OK) return -1;
    if(AParcel_writeInt32(req,MAGIC)!=STATUS_OK || AParcel_writeInt32(req,caps.load())!=STATUS_OK) {
        AParcel_delete(req);return -1;
    }
    int32_t magic=0,handle=-1;
    bool ok=AIBinder_transact(p,1,&req,&out,0)==STATUS_OK && out
        && AParcel_readInt32(out,&magic)==STATUS_OK && magic==MAGIC
        && AParcel_readInt32(out,&width)==STATUS_OK && width>=320 && width<=16384
        && AParcel_readInt32(out,&height)==STATUS_OK && height>=320 && height<=16384
        && AParcel_readInt32(out,&band)==STATUS_OK && band>=20 && band<=200
        && AParcel_readParcelFileDescriptor(out,&handle)==STATUS_OK && handle>=0
        && localPlatformSocket(handle);
    if(out) AParcel_delete(out);
    if(!ok && handle>=0) close(handle);
    return ok?handle:-1;
}
template<size_t N> bool keyIs(const char* k,size_t len,const char (&name)[N]){
    return len==N-1 && !memcmp(k,name,len);
}
static AIBinder* bundleGet(const void* bundle,const char* name,size_t length) {
    auto* result=originalBinder(bundle,name,length);
    if(!descriptor || !name || !bundle || !result ||
        !(keyIs(name,length,"extra_sysui_proxy") || keyIs(name,length,"extra_miui_sysui_proxy")
        || keyIs(name,length,"com.android.systemui.shared.recents.ISystemUiProxy")
        || keyIs(name,length,"extra_shell_recent_tasks")
        || keyIs(name,length,"com.android.wm.shell.recents.IRecentTasks"))) return result;
    AIBinder* p=originalBinder(bundle,KEY,sizeof(KEY)-1);
    if(!p) return result;
    std::unique_lock<std::mutex> guard(handshake,std::try_to_lock);
    if(guard && (peer!=p || !connected.load())) {
        int w=0,h=0,band=0;
        int handle=openQuickstep(p,w,h,band);
        if(handle>=0 && channel.newConnection(handle,w,h,band)) {
            if(peer) AIBinder_decStrong(peer);
            peer=p;
            return result;
        }
    }
    AIBinder_decStrong(p);
    return result;
}
}
