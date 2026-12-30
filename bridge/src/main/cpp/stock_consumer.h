#pragma once

// This file lives in namespace home (after the public FFI declarations).
extern "C" void nbConsumeGesture(void*,void*,int,int,const uint32_t*);

struct StockConsumer {
    using Drop=void(*)(void*,uint32_t,uint32_t);
    using NewEvent=void*(*)(int64_t,int64_t,int,float,float,float,float,
                            int,float,float,int,int,int,int);
    using Finish=uint64_t(*)(uintptr_t,uintptr_t,int,int);
    Finish finish=nullptr;
    std::atomic<void*> verified{nullptr};
    int64_t bottomTime=0,bottomUntil=0,bottomKey=0;
    float bottomX=0,bottomY=0;
    bool bottomStarted=false;
    NewEvent create=nullptr;
    Int eventId=nullptr;
    using Destroy=void(*)(void*);
    Destroy destroy=nullptr;
    const uint32_t* entry=nullptr;
    Drop prior=nullptr;
    uintptr_t lifetime[4]{};
    void* receiver=nullptr;
    ALooper* owner=nullptr;
    // The queue lock protects ONLY the IPC inbox. Never call the launcher
    // under this lock or the socket lock.
    std::mutex inbox;
    std::recursive_mutex lifetimeLock;
    int wake=-1;
    Packet queue[48]{};
    unsigned len=0;
    bool restart=false;
    int64_t physical=0,active=0,origin=0,last=0,until=0,seen=0;
    bool released=false,notifyLater=false;
    std::atomic_int ingress{0};
    int edge=-1,width=0,height=0;
    float distance=0;
    int starts=0,moves=0,ends=0,cancels=0,refused=0,reason=0,waits=0;
    void resolve(const Image& ui){
        create=ui.find<NewEvent>("input_MotionEvent_newWithDisplayId");
        finish=ui.find<Finish>("input_InputEventReceiver_finish_input_event");
        eventId=ui.find<Int>("input_MotionEvent_getId");
        destroy=ui.find<Destroy>("input_MotionEvent_drop");
    }
    static bool verify(const uint32_t* pc,const uint32_t* drop) {
        // Match the actual callback handed to swipe-up registration, its
        // complete frame and epilogue, and the instance destructor. The three
        // calls in this prefix only query id/action and ACK. A local frame
        // has no dispatcher acknowledgement. Never patch the ACK function.
        constexpr uint32_t pre[]={
            0xd10583ff,0xfd0073ea,0x6d0f23e9,0xa9107bfd,0xa9116ffc,0xa91267fa,
            0xa9135ff8,0xa91457f6,0xa9154ff4,0x910403fd,0xaa0003f3,0xaa0303e0,
            0xaa0303f5,0xaa0203f6,0xaa0103f7,0xd101a3bc,0x941bb790,0x2a0003f8,
            0xaa1503e0,0x941bb48d,0x2a0003f4,0xaa1603e0,0xaa1703e1,0x2a1803e2,
            0x52800023,0x941bb8af,0xf9400276,0xb10006df,0x540004c0};
        constexpr uint32_t end[]={0xa9554ff4,0xfd4073ea,0xa95457f6,0xa9535ff8,
            0xa95267fa,0xa9516ffc,0xa9507bfd,0x6d4f23e9,0x910583ff,0xd65f03c0};
        constexpr uint32_t dispose[]={0xa9be7bfd,0xa9014ff4,0x910003fd,0x2a0203f4,
            0xaa0003f3,0x350001e1,0xf9400260,0xb100041f,0x54000120,0x91002008,0xc85f7d09};
        return !memcmp(pc,pre,sizeof(pre)) && !memcmp(pc+249,end,sizeof(end))
            && !memcmp(drop,dispose,sizeof(dispose));
    }
    // Override only this callback's drop notification. The real destructor
    // always runs, including when the input registration is replaced.
    bool install(Callback& copy,Drop notice) {
        if(!create || !eventId || !destroy || !copy.instance || !copy.drop) return false;
        HomeImage image{};
        image.pc=homeSite.load();
        if(!image.pc || !dl_iterate_phdr(HomeImage::visitOwner,&image)) return false;
        auto table=static_cast<const uintptr_t*>(copy.drop);
        auto pc=reinterpret_cast<const uint32_t*>(copy.table[4]);
        if(table[0]!=7 || !table[3]) return false;
        auto drop=reinterpret_cast<const uint32_t*>(table[3]);
        auto inside=[&image](uintptr_t ptr){
            return !(ptr&3) && ptr>=image.pc && ptr-image.pc<image.words*4-0x2100;
        };
        if(!inside(copy.table[4]) || !inside(table[3]) || !verify(pc,drop)) return false;
        std::lock_guard<std::recursive_mutex> lk(lifetimeLock);
        if(!prior) {
            prior=reinterpret_cast<Drop>(table[3]);
            entry=pc+26;
            memcpy(lifetime,table,sizeof(lifetime));
            lifetime[3]=reinterpret_cast<uintptr_t>(notice);
        }
        if(prior!=reinterpret_cast<Drop>(table[3]) || entry!=pc+26 ||
            memcmp(table,lifetime,3*sizeof(uintptr_t))) return false;
        copy.drop=lifetime;
        verified.store(copy.instance);
        return true;
    }
    void release(void* instance) {
        std::lock_guard<std::recursive_mutex> lk(lifetimeLock);
        if(!instance)return;
        void* expected=instance;
        verified.compare_exchange_strong(expected,nullptr);
        if(receiver!=instance)return;
        bottomKey=bottomTime=bottomUntil=0;bottomStarted=false;
        receiver=nullptr;physical=active=0;released=false;nbChoice.set(0);
        std::lock_guard<std::mutex> guard(inbox);
        if(owner && wake>=0) ALooper_removeFd(owner,wake);
        if(owner)ALooper_release(owner);
        if(wake>=0)close(wake);
        owner=nullptr;wake=-1;len=0;restart=false;
    }
    void timer(int ms) const {
        if(wake<0)return;
        itimerspec t{};
        t.it_value.tv_sec=ms/1000;
        t.it_value.tv_nsec=ms>0?(ms%1000)*1000000:1;
        timerfd_settime(wake,0,&t,nullptr);
    }
    void push(const Packet& p,bool reserved) {
        std::lock_guard<std::mutex> guard(inbox);
        bool side=p.action==STOCK_FRAME;
        if(side && p.flags==DOWN)ingress.store(wake<0?1:reserved?3:2);
        if(wake<0 || (side && p.flags==DOWN && !reserved))return;
        if(len==std::size(queue)){
            const Packet& tail=queue[len-1];
            bool replace=(side && tail.action==p.action && tail.flags==MOVE && p.flags==MOVE) ||
                        (!side && tail.action==MOVE && p.action==MOVE);
            if(replace && tail.down==p.down)--len;
            else {len=0;restart=true;}
        }
        queue[len++]=p;
        timer(0);
    }
    void reset() {
        std::lock_guard<std::mutex> guard(inbox);
        len=0;restart=true;
        timer(0);
    }
    void status(){
        Packet p{};
        p.action=STOCK_STATUS;p.flags=starts;p.reserved=moves;p.down=ends;p.time=cancels;
        memcpy(&p.x,&refused,sizeof(refused));memcpy(&p.y,&reason,sizeof(reason));
        memcpy(&p.dx,&waits,sizeof(waits));
        int stage=(active?2:physical?1:0)+ingress.load()*10;
        memcpy(&p.lift,&stage,sizeof(stage));
        uint32_t stats[4]={__atomic_load_n(&nbChoice.stops,__ATOMIC_RELAXED),
            __atomic_load_n(&nbChoice.homes,__ATOMIC_RELAXED),__atomic_load_n(&nbChoice.restores,__ATOMIC_RELAXED),
            __atomic_load_n(&nbChoice.errors,__ATOMIC_RELAXED)};
        memcpy(&p.shift,stats,sizeof(stats));
        std::unique_lock<std::mutex> lk(channel.lock,std::try_to_lock);
        if(lk && channel.fd>=0) {
            channel.sendFrame(p);
            channel.reportOwnership();
            if(!active)channel.reportHolds();
            Packet r{};r.action=DRAG_REPORT;
            r.flags=__atomic_load_n(&nbDrag.frames,__ATOMIC_ACQUIRE);
            r.reserved=__atomic_load_n(&nbDrag.crops,__ATOMIC_ACQUIRE);
            r.down=__atomic_load_n(&nbDrag.blurUpdates,__ATOMIC_ACQUIRE);
            r.time=__atomic_load_n(&nbDrag.blurSets,__ATOMIC_ACQUIRE);
            auto sample=[](double& value) {
                double result;
                __atomic_load(&value,&result,__ATOMIC_RELAXED);
                return std::isfinite(result)?std::round(float(result)*10)/10:0.f;
            };
            r.x=sample(nbDrag.center);r.y=sample(nbDrag.yBefore);
            r.dx=sample(nbDrag.xTarget);r.lift=sample(nbDrag.yTarget);
            r.shift=sample(nbDrag.w);r.length=sample(nbDrag.h);
            r.slop=sample(nbDrag.radius);
            channel.sendFrame(r);
        }
    }
    void reject(int error){refused++;reason=error;status();}
    void sample(void* self,const void* event,int kind,bool direct=false){
        if(!entry || !self || !event || !connected.load() || !(caps.load()&CAP_STOCK))return;
        if(kind!=DOWN && kind!=UP && kind!=CANCEL)return;
        std::lock_guard<std::recursive_mutex> lk(lifetimeLock);
        if(kind!=DOWN) {
            if(receiver==self && bottomKey>0 && downTime(event)==bottomKey){
                // A terminal may reach SystemUI a few frames later. A missing
                // terminal cancels the local animation, never changes ownership.
                bottomUntil=nowMillis()+220;
                std::lock_guard<std::mutex> lk2(inbox);
                timer(len?0:220);
            }
            if(receiver==self && physical>0 && downTime(event)==physical){
                released=true;
                std::lock_guard<std::mutex> lk2(inbox);
                if(len)timer(0);
            }
            return;
        }
        if(active || bottomKey)drain();
        if(active)end(false);
        if(bottomKey)stopBottom();
        physical=0;released=false;
        if(display(event)!=0 || count(event)!=1 || (source(event)&0x1002)!=0x1002)return;
        auto w=screenWidth.load(),h=screenHeight.load();
        int band=channel.gateWidth.load();
        float x=rawX(event,0),y=rawY(event,0);
        if(y>=h-bottomPx.load())nbChoice.set(0);
        if(!direct && !(x>=0 && x<w && (x<band || x>=w-band) && y>=channel.gateTop.load() && y<h-bottomPx.load()))return;
        auto* current=ALooper_forThread();
        if(!current){reject(1);return;}
        if((receiver && receiver!=self) || (owner && owner!=current))release(receiver);
        if(!owner) {
            std::lock_guard<std::mutex> lk2(inbox);
            wake=timerfd_create(CLOCK_MONOTONIC,TFD_CLOEXEC|TFD_NONBLOCK);
            if(wake<0)return;
            if(ALooper_addFd(current,wake,ALOOPER_POLL_CALLBACK,ALOOPER_EVENT_INPUT,ready,this)<0){
                close(wake);wake=-1;return;
            }
            owner=current;ALooper_acquire(owner);
        }
        receiver=self;
        width=w;height=h;
        if(direct){
            bottomKey=downTime(event);
            bottomUntil=nowMillis()+30100;
            bottomStarted=false;bottomTime=0;
            std::lock_guard<std::mutex> lk2(inbox);
            timer(len?0:30100);
            return;
        }
        physical=downTime(event);
        edge=x<w*.5f?0:1;
        if(!starts)status();
    }
    static int ready(int fd,int,void* user){
        auto& self=*static_cast<StockConsumer*>(user);
        std::lock_guard<std::recursive_mutex> lk(self.lifetimeLock);
        if(self.wake!=fd || self.owner!=ALooper_forThread())return 0;
        uint64_t ticks;
        if(read(fd,&ticks,sizeof(ticks))==sizeof(ticks))self.drain();
        return self.wake==fd?1:0;
    }
    // A private MotionEvent goes only to the current Home consumer on its
    // registered thread. It is never sent to Android InputManager, to an app
    // window, or to another display. Gesture position, never a surface pose.
    bool dispatchLocal(int kind,float travel) {
        if(!receiver || !entry || !owner || owner!=ALooper_forThread())return false;
        int64_t at=nowMillis();
        if(kind==DOWN)origin=std::max<int64_t>(physical+1,at-14);
        at=kind==DOWN?origin:std::max(last,at);
        float x=width*.5f;
        float y=height-4.f-std::clamp(travel,0.f,height*.46f);
        void* event=create(origin,at,kind,x,y,1.f,0.f,0,1.f,1.f,0,0,0x1002,0);
        if(!event)return false;
        if(action(event)!=kind || count(event)!=1 || display(event)!=0 ||
                source(event)!=0x1002 || downTime(event)!=origin || eventTime(event)!=at ||
                std::fabs(rawX(event,0)-x)>.51f || std::fabs(rawY(event,0)-y)>.51f){
            destroy(event);return false;
        }
        last=at;distance=travel;
        // The verified routine takes ownership of the event on every path.
        // Its optional batching handle is intentionally absent here.
        void* local[2]={nullptr,nullptr};
        memcpy(local,receiver,sizeof(void*));
        nbConsumeGesture(local,event,kind,eventId(event),entry);
        return true;
    }
    void end(bool commit) {
        if(!active)return;
        active=0;
        nbChoice.set(commit?2:3);
        if(!dispatchLocal(UP,distance)){nbChoice.set(0);reject(7);}
        else if(commit)ends++;else cancels++;
        notifyLater=true;
        status();
    }
    // Only SystemUI commands enter the Home animation consumer for a forced
    // bottom gesture. The framework's real MotionEvent has already been ACKed.
    bool deliverBottom(int kind,int64_t at,float x,float y){
        if(!receiver || receiver!=verified.load() || !entry || !owner || owner!=ALooper_forThread())return false;
        void* event=create(bottomKey,at,kind,x,y,1.f,0.f,0,1.f,1.f,0,0,0x1002,0);
        if(!event)return false;
        if(action(event)!=kind || count(event)!=1 || display(event)!=0 || source(event)!=0x1002 ||
           downTime(event)!=bottomKey || eventTime(event)!=at ||
           std::fabs(rawX(event,0)-x)>.51f || std::fabs(rawY(event,0)-y)>.51f){
            destroy(event);return false;
        }
        bottomX=x;bottomY=y;bottomTime=at;
        void* local[2]={nullptr,nullptr};
        memcpy(local,receiver,sizeof(void*));
        nbConsumeGesture(local,event,kind,eventId(event),entry);
        return true;
    }
    void stopBottom(){
        if(bottomStarted && !deliverBottom(CANCEL,std::max(bottomTime,nowMillis()),bottomX,bottomY))
            channel.bottomErrors++;
        channel.bottomStops++;
        bottomKey=bottomTime=bottomUntil=0;bottomStarted=false;
        nbOverview.clear();
    }
    void applyBottom(const Packet& p){
        if(!bottomKey || p.down!=bottomKey)return;
        auto now=nowMillis();
        if(!connected.load() || now>bottomUntil || p.action==CANCEL || !(p.flags&ACCEPT) ||
           p.time<bottomTime || p.time<p.down || p.time>now+2 || now-p.time>205 ||
           p.time-p.down>30000 || screenWidth.load()!=width || screenHeight.load()!=height){
            stopBottom();return;
        }
        if(p.action==DOWN && bottomStarted)return;
        if(!bottomStarted && p.action!=DOWN)return;
        const float x=p.x+p.dx;
        float y=p.y-p.lift;
        if((p.flags&PAUSED) && p.pause==1.f)y=std::round(y);
        if(!(p.x>=0 && p.x<width && p.y>=height-bottomPx.load()-1 && p.y<height &&
             x>=-width && x<=2*width && y>=-height && y<=2*height) ||
           !deliverBottom(p.action,p.time,x,y)){
            channel.bottomErrors++;stopBottom();return;
        }
        if(p.action==DOWN){bottomStarted=true;channel.bottomBegins++;}
        else if(p.action==UP){
            channel.bottomEnds++;
            bottomKey=bottomTime=bottomUntil=0;bottomStarted=false;
            nbOverview.clear();
        } else channel.bottomMoves++;
    }
    void apply(const Packet& p){
        if(p.action!=STOCK_FRAME){applyBottom(p);return;}
        int64_t now=nowMillis();
        if(p.flags==DOWN){
            if(!connected.load() || !receiver || !released){reject(2);return;}
            if(p.down<=0 || p.down<=seen || p.down!=physical || edge!=p.reserved){reject(3);return;}
            if(width!=p.shift || height!=p.length || screenWidth.load()!=width ||
                screenHeight.load()!=height || now<p.time || now-p.time>170 ||
                p.time<p.down || p.time-p.down>450){reject(4);return;}
            if(active)end(false);
            seen=p.down;reason=0;
            if(!(caps.load()&CAP_CHOICE)){reject(8);return;}
            nbDrag.begin(edge,width,height);
            nbDrag.configure(p.dx,p.slop,p.pause);
            nbChoice.set(1);
            if(!dispatchLocal(DOWN,0)){nbChoice.set(0);reject(5);return;}
            starts++;active=p.down;until=now+12500;status();return;
        }
        if(!active || p.down!=active || p.reserved!=edge)return;
        if(!connected.load() || now>until || width!=screenWidth.load() || height!=screenHeight.load()){
            end(false);return;
        }
        if(p.flags==CANCEL || p.flags==UP){end(p.flags==UP);return;}
        if(p.flags!=MOVE || !(p.x>=0 && p.x<=width) || !(p.y>=0 && p.y<=1))return;
        // Raw side travel comes from SystemUI. Shape only the displacement
        // used by Home's own renderer, never the physical bottom gesture.
        if(std::abs(p.x-p.y*width)>.55f)return;
        if(!std::isfinite(p.lift) || std::abs(p.lift)>height)return;
        nbDrag.follow(p.lift,height);
        float travel=nbDrag.displacement(p.y,width,height);
        if(!dispatchLocal(MOVE,travel)){reject(6);end(false);return;}
        moves++;
        if(moves%20==1)status();
    }
    void drain() {
        Packet pending[48];
        bool stop;
        unsigned n;
        {
            std::lock_guard<std::mutex> guard(inbox);
            if(!restart && len && queue[0].action==STOCK_FRAME && queue[0].flags==DOWN && !released && physical>0 &&
                    nowMillis()-queue[0].time<48){waits++;timer(3);return;}
            stop=restart;restart=false;
            n=len;len=0;
            if(n)memcpy(pending,queue,n*sizeof(Packet));
        }
        if(stop || (active && (nowMillis()>=until || !connected.load())))end(false);
        bool hadBottom=bottomKey!=0;
        if(bottomKey && (stop || nowMillis()>=bottomUntil || !connected.load()))stopBottom();
        for(unsigned i=0;i<n;i++) apply(pending[i]);
        if(!active && !n && notifyLater){notifyLater=false;status();}
        if(!active && !bottomKey && (n || hadBottom))status();
        std::lock_guard<std::mutex> guard(inbox);
        if(len || restart)timer(0);
        else if(bottomKey)timer(int(std::max<int64_t>(1,bottomUntil-nowMillis())));
        else if(notifyLater && !active)timer(210);
        else if(active)timer(int(std::max<int64_t>(1,until-nowMillis())));
    }
};
static StockConsumer stock{};
static void stockPacket(const Packet& p,bool reserved){stock.push(p,reserved);}
static void stockReset(){stock.reset();}
static void dropStock(void* instance,uint32_t mode,uint32_t free){
    stock.release(instance);
    stock.prior(instance,mode,free);
}
