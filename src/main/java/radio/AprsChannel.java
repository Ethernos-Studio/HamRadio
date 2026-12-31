package radio;

import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import radio.RadioCatalog.Mode;
import radio.RadioServer.*;
import radio.aprs.*;
import radio.audio.ChannelRules;

/** Server game-tick scheduler for AX.25 bursts. Uses the existing link, PCM packer and endpoint debit. */
final class AprsChannel {
    private static final int QUEUE_LIMIT=64, AIR_LIMIT=12, RECEIVERS=48;
    private static final Map<ServerLevel,AprsChannel> LEVELS=new WeakHashMap<>();
    private final List<Job> pending=new ArrayList<>();
    private final List<Air> active=new ArrayList<>();
    private final Map<Key,Long> received=new HashMap<>();
    private long sequence;
    private record Node(UUID id,boolean block){}
    private record Key(long packet,Node receiver){}
    private record Job(Endpoint origin,long hz,Ax25.Frame frame,int length,long packet,int hops,long deadline,long due){
        Job at(long tick){return new Job(origin,hz,frame,length,packet,hops,deadline,tick);}
    }
    private static final class Air {
        final Job job;final short[] pcm;final int symbols;final Afsk.Profile profile;
        final Map<Node,Afsk.Decoder> decoders=new HashMap<>();
        int cursor;boolean delivered;
        Air(Job job){this.job=job;profile=Afsk.profile(job.hz);var bits=Ax25.encode(job.frame);symbols=bits.length;pcm=Afsk.modulate(bits,profile);}
    }
    record Wave(Air air,Endpoint tx,Site source,double watts){}
    record Listener(Node node,Endpoint endpoint,boolean digi,long hz){}
    private record Candidate(Wave wave,Budget budget){}
    static void clear(){LEVELS.clear();}
    static void tick(ServerLevel level){var channel=LEVELS.get(level);if(channel!=null)channel.advance(level);}
    private static Node node(Endpoint e){return e.device()==null?new Node(e.session().serial,false):new Node(e.device().serial,true);}
    static boolean transmitting(Endpoint e){
        var c=LEVELS.get(e.level());return c!=null&&c.active.stream().anyMatch(a->node(a.job.origin).equals(node(e)));
    }
    static void submit(Endpoint e,String message,long now){
        var s=e.session();String reason=null;int length=message.codePointCount(0,message.length());
        var payload=(message+String.format(Locale.ROOT," [%d,%d]",e.player().getBlockX(),e.player().getBlockZ())).getBytes(StandardCharsets.UTF_8);
        if(length<1||length>45||message.chars().anyMatch(Character::isISOControl)||payload.length>256)reason="正文须为 1–45 字且不含控制字符";
        else if(Afsk.profile(e.t().txHz())==null||!e.permittedTx())reason="检查 APRS 频率、天线、天调和供电";
        Ax25.Address own=null;
        if(reason==null)try{own=Ax25.Address.parse(e.t().call);}catch(IllegalArgumentException ex){reason="请设置 1–6 位 AX.25 呼号，可附 -0 至 -15";}
        if(reason!=null){s.log("APRS 未发送："+reason);return;}
        var channel=LEVELS.computeIfAbsent(e.level(),l->new AprsChannel());
        var n=node(e);
        if(transmitting(e)||channel.pending.stream().anyMatch(j->node(j.origin).equals(n))||channel.pending.size()>=QUEUE_LIMIT){s.log("APRS 待发队列已占用");return;}
        var path=s.aprsWide?List.of(Ax25.Address.parse("WIDE1-1"),Ax25.Address.parse("WIDE2-1")):List.<Ax25.Address>of();
        var frame=new Ax25.Frame(new Ax25.Address("APRS",0,true),own,path,payload);
        long sequence=PacketAccess.mix(now^Long.rotateLeft(++channel.sequence,13)^n.id.getLeastSignificantBits());
        channel.pending.add(new Job(e,e.t().txHz(),frame,length,sequence,0,now+160,now+1));s.log("APRS 已排队");
    }
    private static boolean sameChannel(long a,long b){return Afsk.profile(a)!=null&&Afsk.profile(a)==Afsk.profile(b)&&Math.abs(a-b)<=1000;}
    private Endpoint resolve(Job j,ServerLevel level){
        var initial=j.origin;var p=initial.player();
        if(p.level()!=level||level.getServer().getPlayerList().getPlayer(p.getUUID())!=p)return null;
        Endpoint tx;
        if(j.hops==0){
            if(RadioServer.sessions.get(p.getUUID())!=initial.session())return null;
            tx=RadioServer.endpoint(p,initial.session());
        }else{
            var d=initial.device();if(d==null||Device.at(level,d.getBlockPos())!=d||d.tuning==null||!d.tuning.relay)return null;
            tx=new Endpoint(p,d,ItemStack.EMPTY,initial.model(),d.tuning,initial.session());
        }
        if(tx==null||tx.t().mode!=Mode.APRS||tx.t().txHz()!=j.hz||!tx.permittedTx())return null;
        if(j.hops==0&&(!j.frame.source().toString().equals(normalize(tx.t().call))||tx.device()!=null&&!level.mayInteract(p,tx.device().getBlockPos())))return null;
        return tx;
    }
    private static String normalize(String call){try{return Ax25.Address.parse(call).toString();}catch(IllegalArgumentException e){return "";}}
    private void advance(ServerLevel level){
        if(active.isEmpty()&&pending.isEmpty())return;
        long now=level.getGameTime();received.values().removeIf(t->t<=now);
        var entries=new ArrayList<Wave>();
        for(var it=active.iterator();it.hasNext();){
            var a=it.next();var tx=resolve(a.job,level);
            if(tx==null||!RadioServer.chargeTx(tx,now)){it.remove();a.job.origin.session().txUntil=0;continue;}
            entries.add(new Wave(a,tx,tx.site(a.job.hz,true),tx.watts()*Math.pow(10,-.3*a.job.hops)));
        }
        // Freeze prior carriers before this tick's starts. Simultaneous starts can collide, not win by iteration order.
        var busyBefore=entries.stream().map(w->w.air.job.hz).toList();
        var otherCarriers=new ArrayList<Long>();
        for(var p:level.players()){
            var e=RadioServer.endpoint(p,RadioServer.sessions.get(p.getUUID()));
            if(e!=null&&e.t().mode!=Mode.APRS&&RadioServer.onAir(e))otherCarriers.add(e.t().txHz());
        }
        pending.sort(Comparator.comparingLong(Job::due).thenComparing(j->node(j.origin).id));
        for(var it=pending.listIterator();it.hasNext();){
            Job j=it.next();if(j.due>now)continue;
            var tx=resolve(j,level);
            if(tx==null||now>j.deadline){if(j.hops==0)j.origin.session().log("APRS 取消：频道忙、设置改变或供电不足");it.remove();continue;}
            if(entries.size()>=AIR_LIMIT||entries.stream().anyMatch(w->node(w.tx).equals(node(tx)))||busyBefore.stream().anyMatch(h->sameChannel(h,j.hz))
                    ||otherCarriers.stream().anyMatch(h->Math.abs(h-j.hz)<=1000)){
                it.set(j.at(now+PacketAccess.backoff(now,node(tx).id)));continue;
            }
            if(!RadioServer.start(tx,now,false)||!RadioServer.chargeTx(tx,now)){it.remove();tx.session().txUntil=0;continue;}
            var air=new Air(j);active.add(air);entries.add(new Wave(air,tx,tx.site(j.hz,true),tx.watts()*Math.pow(10,-.3*j.hops)));it.remove();
        }
        if(entries.isEmpty())return;
        var listeners=listeners(level,entries.getFirst().tx.player());
        int count=(now&1)==0?2:3;
        for(var wave:entries){wave.tx.session().txUntil=now+2;if(wave.air.cursor==0)WaveView.emission(wave.tx,wave.source);}
        for(var receiver:listeners)RadioServer.route(receiver,entries,now,count,this);
        for(var wave:entries){
            var air=wave.air;air.cursor+=count*Packets.FRAME;
            if(air.cursor>=air.pcm.length){
                active.remove(air);wave.tx.session().txUntil=0;
                if(air.job.hops==0)wave.tx.session().log("APRS 发射结束（无送达回执）");
                WaveView.finishEmission(wave.tx,wave.source,air.delivered);
            }
        }
    }
    private List<Listener> listeners(ServerLevel level,ServerPlayer controller){
        var out=new ArrayList<Listener>();var stations=new HashSet<Node>();
        for(var p:level.players().stream().sorted(Comparator.comparing(ServerPlayer::getUUID)).toList()){
            var e=RadioServer.endpoint(p,RadioServer.sessions.get(p.getUUID()));
            if(e==null||!e.hasPower(1)||RadioServer.onAir(e)||transmitting(e))continue;
            var watch=e.t().aprsWatch();if(watch==null||!e.model().allowed(watch.hz(),Mode.APRS))continue;
            var node=node(e);if(stations.add(node))out.add(new Listener(node,e,e.device()!=null&&e.t().relay&&e.t().mode==Mode.APRS,watch.hz()));if(out.size()>=RECEIVERS)return out;
        }
        for(var d:Device.loaded(level)){
            if(d.tuning==null||!d.tuning.relay||!d.radio()||!d.available(level,1))continue;
            var watch=d.tuning.aprsWatch();if(watch==null)continue;
            var model=RadioCatalog.BY_ID.get(d.kind);if(model==null||!model.allowed(watch.hz(),Mode.APRS))continue;
            var q=new Session(Origin.BLOCK,null,d.getBlockPos(),level,d.serial);q.background=true;
            var e=new Endpoint(controller,d,ItemStack.EMPTY,model,d.tuning,q);var node=node(e);
            if(!transmitting(e)&&stations.add(node))out.add(new Listener(node,e,true,watch.hz()));if(out.size()>=RECEIVERS)break;
        }
        return out;
    }
    void receive(Listener listener,List<Wave> waves,long now,int count){
        var rx=listener.endpoint;var dest=rx.site(listener.hz);if(dest==null)return;
        Candidate best=null;double second=Double.NEGATIVE_INFINITY;
        for(var w:waves){
            if(!sameChannel(w.air.job.hz,listener.hz)||node(w.tx).equals(listener.node))continue;
            var parts=RadioServer.noiseParts(rx.level(),listener.hz,Mode.APRS,SpaceWeather.at(rx.level()),rx.player().position());
            var b=RadioServer.link(rx.level(),w.air.job.hz,Mode.APRS,w.source,dest,w.watts,-200,parts);
            if(b.kind().equals("none")||b.signal()< -160)continue;
            if(best==null||b.snr()>best.budget.snr()){if(best!=null)second=best.budget.snr();best=new Candidate(w,b);}
            else second=Math.max(second,b.snr());
        }
        for(var w:waves)if(best==null||w!=best.wave||!PacketAccess.captured(best.budget.snr(),second))w.air.decoders.remove(listener.node);
        if(best==null)return;
        var b=best.budget;var a=best.wave.air;var job=a.job;var session=rx.session();
        session.heardAt=now;session.heardHz=listener.hz;session.heardMode=Mode.APRS;session.signal=b.signal();session.snr=b.snr();session.budget=b.text();session.noiseBudget=RadioServer.noiseParts(rx.level(),listener.hz,Mode.APRS,SpaceWeather.at(rx.level()),rx.player().position());
        double snr=b.snr();
        var aprsWatch=rx.t().aprsWatch();if(!PacketAccess.captured(b.snr(),second)||!ChannelRules.open(aprsWatch==null?rx.t().rxSquelch():aprsWatch.squelch(),snr,b.signal(),8)){
            a.decoders.remove(listener.node);return;
        }
        if(a.cursor==0&&PacketAccess.survives(snr,job.length,job.packet,rx.device()==null||RadioServer.sessions.get(rx.player().getUUID())==session?rx.player().getUUID():listener.node.id))a.decoders.put(listener.node,new Afsk.Decoder(a.profile,a.symbols));
        var decoder=a.decoders.get(listener.node);if(decoder==null)return;
        boolean human=RadioServer.sessions.get(rx.player().getUUID())==session;
        long seq=now/2*5+((now&1)==0?0:2);
        for(int frame=0;frame<count;frame++){
            int start=a.cursor+frame*Packets.FRAME;if(start>=a.pcm.length)break;
            byte[] pcm=new byte[Packets.FRAME];
            for(int n=0;n<Packets.FRAME&&start+n<a.pcm.length;n++){
                byte compressed=Packets.encode(a.pcm[start+n]);pcm[n]=compressed;decoder.push(Packets.decode(compressed));
            }
            if(human&&ServerPlayNetworking.canSend(rx.player(),Packets.ChannelFrame.TYPE)){
                long source=job.packet^Long.rotateLeft(job.hops,32);
                ServerPlayNetworking.send(rx.player(),new Packets.ChannelFrame(pcm,Mode.APRS.ordinal(),source,seq+frame,ChannelRules.gain(b.signal()),0,false));
            }
        }
        if(a.cursor+count*Packets.FRAME<a.pcm.length)return;
        var decoded=decoder.finish();a.decoders.remove(listener.node);
        if(decoded==null||!decoded.destination().call().equals("APRS")||received.size()>=4096)return;
        if(received.putIfAbsent(new Key(job.packet,listener.node),now+2400)!=null)return;
        a.delivered=true;
        if(human)session.log("APRS "+decoded.source()+"："+new String(decoded.info(),StandardCharsets.UTF_8));
        WaveView.tracePath(rx.level(),best.wave.source.pos(),dest.pos(),b.kind(),b.turns(),job.hz,b.event(),b.expiry());
        if(listener.digi&&job.hops<2&&pending.size()<QUEUE_LIMIT&&rx.t().txHz()==job.hz){
            var next=decoded.repeated();
            if(next!=null){
                var d=rx.device();var p=best.wave.tx.player();
                var q=new Session(Origin.BLOCK,null,d.getBlockPos(),rx.level(),d.serial);q.background=true;
                pending.add(new Job(new Endpoint(p,d,ItemStack.EMPTY,rx.model(),d.tuning,q),job.hz,next,job.length,job.packet,job.hops+1,now+40,now+1));
            }
        }
    }
    private AprsChannel(){}
}
