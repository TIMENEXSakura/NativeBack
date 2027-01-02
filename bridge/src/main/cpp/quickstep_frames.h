#pragma once
// Included inside namespace home. Production access holds the socket lock.
constexpr int DOWN=0, UP=1, MOVE=2, CANCEL=3, SIDE=4, REPORT=5, READY=6, STATE=7, HOLD=8, STUB=9;
constexpr int ACCEPT=1, TRACKING=2, PAUSED=4, TERMINAL=8;
struct Packet {
    int32_t id=0,action=0,flags=0,reserved=0;
    int64_t down=0,time=0;
    float x=0,y=0,dx=0,lift=0,shift=0,length=0,slop=0,pause=0;
};
static_assert(sizeof(Packet)==64);
// Renderer inbox, protected by StockConsumer::inbox. When Home is busy,
// coalesce only adjacent motion for this same edge/gesture. Preserve the
// first movement, latest position and space for the release even if the
// looper misses hundreds of frames. Never combine a pause with a drag.
template<unsigned N>
inline bool enqueueGesture(Packet (&queue)[N],unsigned& len,const Packet& p,int sideAction){
    static_assert(N>=4);
    const bool side=p.action==sideAction;
    if(len>=2 && (side ? p.flags==MOVE : p.action==MOVE)){
        auto same=[&](const Packet& q){
            return p.action==q.action && p.down==q.down && p.flags==q.flags &&
                    (!side || p.reserved==q.reserved);
        };
        if((side || len>=N-1) && same(queue[len-1]) && same(queue[len-2])){
            queue[len-1]=p;
            return true;
        }
    }
    if(len==N)return false;
    queue[len++]=p;
    return true;
}
struct StreamFrames {
    static constexpr int N=32;
    Packet queue[N]{};
    int next=0, count=0;
    int64_t owner=0;
    void clear() {
        for(auto& it:queue) it={};
        owner=next=count=0;
    }
    void add(const Packet& sample){
        if(sample.action==DOWN) {clear();owner=sample.down;}
        if(!owner || sample.down!=owner) return;
        queue[next]=sample;
        next=(next+1)%N;
        if(count<N) count++;
    }
    bool find(Packet& query) const {
        if(!owner || query.down!=owner) return false;
        for(int i=0;i<count;i++) {
            const Packet& p=queue[(next+N-1-i)%N];
            if(p.action==query.action && p.time==query.time) {
                query=p;
                return true;
            }
        }
        return false;
    }
    bool superseded(const Packet& q) const {
        return owner>q.down || (owner==q.down && count>0 &&
            (queue[(next+N-1)%N].time>q.time || (count==1 && !queue[0].flags)));
    }
};
