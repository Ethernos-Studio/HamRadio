package radio;

import dev.groundwave.audio.AudioResampler;
import dev.groundwave.audio.ChannelRules;
import dev.groundwave.link.LinkEngine;
import dev.groundwave.link.LinkReport;
import dev.groundwave.link.LinkRequest;
import dev.groundwave.space.Vector3;
import dev.groundwave.space.VirtualWorld;
import dev.groundwave.station.Modulation;
import dev.groundwave.station.RadioBus;
import dev.groundwave.station.StationEndpoint;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Cross-mod reception bridge. It publishes HamRadio receiver endpoints into the
 * shared Groundwave RadioBus, asks a co-installed Skyfield adapter (via its
 * reflection-stable bridge) for active transmitters, and sends reception audio
 * back through HamRadio's existing legacy audio packet path.
 *
 * This is deliberately a first real integration: existing local HamRadio
 * routing remains untouched, and only Skyfield -> HamRadio is bridged.
 */
public final class RadioInterop {
    private static final Map<ServerLevel,RadioBus> BUSES=new WeakHashMap<>();
    private static final Map<ServerLevel,Double> SHARD_CREDIT=new WeakHashMap<>();
    private static final Map<UUID,ArrayDeque<Double>> PENDING=new HashMap<>();
    private static final Map<UUID,Meta> META=new HashMap<>();
    private static final Map<UUID,Long> INTEROP_SLOTS=new HashMap<>();
    private static final Map<UUID,CwRx> CW_RX=new HashMap<>();
    private static final Map<ServerLevel,Map<UUID,Capture>> CAPTURES=new WeakHashMap<>();

    /** Per-receiver CW synthesis state: clickless native CwTone driven by a 16 kHz envelope queue. */
    private static final class CwRx{
        final radio.audio.CwTone tone=new radio.audio.CwTone();
        final ArrayDeque<Double> env=new ArrayDeque<>();
        long slot=Long.MIN_VALUE;
        double lastEnv;
        long lastSeenTick=Long.MIN_VALUE;
        long sourceId;
        float gain,offset,quality;
        double signal,snr;
        String budget="";
    }
    private static final double[] ZERO_ENV=new double[800];

    /** Native HamRadio real-time audio cadence: 2 or 3 20 ms frames per 50 ms game tick. */
    private static int framesPerTick(long gameTick){return gameTick%2L==0L?2:3;}

    /** Identical slot progression to RadioServer.nextAudioSlot, advanced once per 20 ms frame. */
    private static long nextSlot(long previous,long nowSlot){
        long base=previous==Long.MIN_VALUE?nowSlot:previous+1;
        return Math.min(nowSlot+4,Math.max(nowSlot-2,base));
    }
    private static volatile boolean unavailableLogged;
    private static volatile boolean deliveryLogged;
    private static long captureFrames;

    private record Meta(int modeOrdinal,float quality,long sourceId,float gain){}

    private RadioInterop(){}

    /** Called from RadioServer.route for every transmitted FM/NFM audio frame or CW key-down tone frame. */
    static void capture(RadioServer.Endpoint tx,byte[] data){
        if(data==null||data.length!=Packets.FRAME)return;
        boolean cw=tx.t().mode==RadioCatalog.Mode.CW;
        if(!cw&&!tx.t().mode.fm())return;
        ServerLevel level=tx.player().level();
        RadioServer.Site site=tx.site(tx.t().txHz(),true);
        var at=site!=null?site.pos():tx.player().position();
        Map<UUID,Capture> map=CAPTURES.computeIfAbsent(level,k->new HashMap<>());
        String mode=cw?"CW":"FM";
        Capture capture=map.get(tx.player().getUUID());
        if(capture==null||!capture.mode.equals(mode)){
            capture=new Capture(mode,tx.player().getUUID());
            map.put(tx.player().getUUID(),capture);
        }
        if(cw){
            // Native streamCw sends the actual CwTone PCM (including key edges and key-up hang).
            capture.appendKey(data,level.getGameTime(),tx.player().getGameProfile().name(),
                at.x,at.y,at.z,tx.t().txHz(),tx.watts());
        }else{
            double[] samples=new double[data.length];
            for(int i=0;i<data.length;i++)samples[i]=capture.agc.apply(Packets.decode(data[i])/32768.0);
            capture.append(samples,level.getGameTime(),tx.player().getGameProfile().name(),
                at.x,at.y,at.z,tx.t().txHz(),tx.watts());
            if(++captureFrames%64==0){
                org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                    "RadioInterop captureFrames={} tx={} queuedSamples={}",
                    captureFrames,tx.player().getGameProfile().name(),capture.framer.queuedSamples());
            }
        }
    }

    /**
     * Snapshot of recent HamRadio FM/CW transmissions for Skyfield receivers and
     * WebSDR. Object[] layout: {UUID, callsign, x, y, z, frequencyHz, watts,
     * double[2400] audio-or-envelope at 48 kHz, String modeName}.
     * FM rows carry PCM audio; CW rows carry the 0/1 keying envelope expected by
     * CwBaseband / WebSDR synthInto (never 700 Hz audio PCM).
     */
    public static List<Object[]> externalTransmitters(ServerLevel level){
        Map<UUID,Capture> map=CAPTURES.get(level);
        if(map==null)return List.of();
        long now=level.getGameTime();
        List<Object[]> result=new ArrayList<>();
        map.values().removeIf(c->now-c.lastTick>(c.cw()?40:10));
        for(Capture c:map.values()){
            double[] audio=c.snapshot48k(now);
            if(audio==null)continue;
            result.add(new Object[]{c.id,c.callsign,c.x,c.y,c.z,c.frequencyHz,c.watts,audio,c.mode});
        }
        return result;
    }

    static void tick(MinecraftServer server){
        for(ServerLevel level:server.getAllLevels())tickLevel(level);
    }

    private static void tickLevel(ServerLevel level){
        pruneCaptures(level);
        List<Object[]> sky=skyfieldTransmitters(level);
        if(sky==null)return;
        VirtualWorld world=skyfieldWorld(level);
        if(world==null)return;
        RadioBus bus=BUSES.computeIfAbsent(level,l->new RadioBus(world,RadioBus.BUS_NOISE_SEED));
        Set<UUID> next=new HashSet<>();
        boolean anyReceiver=false;
        for(Object[] row:sky){
            try{
                UUID id=(UUID)row[0];
                Vector3 pos=new Vector3(((Number)row[2]).doubleValue(),((Number)row[3]).doubleValue(),((Number)row[4]).doubleValue());
                Modulation skyMode=Modulation.FM;
                if(row.length>8&&row[8] instanceof String name){
                    try{skyMode=Modulation.valueOf(name);}catch(IllegalArgumentException ignored){}
                }
                if(skyMode==Modulation.CW)continue; // handled by native HamRadio CW synth path below
                StationEndpoint ep=new StationEndpoint(id,"skyfield",(String)row[1],pos,
                    ((Number)row[5]).longValue(),skyMode,((Number)row[6]).doubleValue(),0.0,0.0,
                    true,(double[])row[7],0.0,0.0,false);
                bus.put(ep);next.add(id);
            }catch(RuntimeException ignored){}
        }
        for(ServerPlayer p:level.players()){
            RadioServer.Session s=RadioServer.sessions.get(p.getUUID());
            if(s==null||s.background)continue;
            RadioServer.Endpoint e=RadioServer.endpoint(p,s);
            if(e==null||RadioServer.onAir(e)||!e.hasPower(1))continue;
            var mode=e.t().rxMode();
            Modulation gwMode=switch(mode.name()){
                case "FM","NFM"->Modulation.FM;
                case "AM"->Modulation.AM;
                case "USB"->Modulation.USB;
                case "LSB"->Modulation.LSB;
                default->null; // CW uses native HamRadio CW filter/pitch/AGC delivery
            };
            if(gwMode==null)continue;
            RadioServer.Site site=e.site(e.t().rxHz());
            var at=site!=null?site.pos():p.position();
            StationEndpoint ep=new StationEndpoint(p.getUUID(),"hamradio",p.getGameProfile().name(),
                new Vector3(at.x,at.y,at.z),e.t().rxHz(),gwMode,5.0,0.0,0.0,false,new double[0],0.0,0.0);
            bus.put(ep);next.add(p.getUUID());
            anyReceiver=true;
        }
        for(UUID old:new ArrayList<>(bus.endpoints().keySet()))if(!next.contains(old))bus.remove(old);
        deliverSkyCw(level,sky,world);
        if(!sky.isEmpty()&&anyReceiver){
            // BandShard emits 50 ms (2400 samples @ 48 kHz) per tick; pace shard calls to
            // one 50 ms block per 50 ms of game time (every 2 or 3 ticks, average 2.5).
            double credit=SHARD_CREDIT.getOrDefault(level,0.0)+1.0;
            boolean runShard=credit>=2.5;
            SHARD_CREDIT.put(level,runShard?credit-2.5:credit);
            if(runShard){
                for(RadioBus.BusReception reception:bus.tick()){
                    if(!"hamradio".equals(reception.receiverSource()))continue;
                    ServerPlayer p=level.getServer().getPlayerList().getPlayer(reception.receiverId());
                    if(p==null||p.level()!=level)continue;
                    RadioServer.Session s=RadioServer.sessions.get(p.getUUID());
                    if(s==null||s.background)continue;
                    RadioServer.Endpoint e=RadioServer.endpoint(p,s);
                    if(e==null||RadioServer.onAir(e)||!e.hasPower(1))continue;
                    var link=reception.bestLink();
                    if(link==null||!link.supported())continue;
                    boolean extended=ServerPlayNetworking.canSend(p,Packets.ChannelFrame.TYPE);
                    if(!extended&&!ServerPlayNetworking.canSend(p,Packets.Audio.TYPE))continue;
                    long now=level.getGameTime();
                    s.signal=link.receivedPowerDbm();
                    s.snr=link.snrDb();
                    s.budget=link.explanation();
                    s.heardAt=now;
                    s.heardHz=e.t().rxHz();
                    s.heardMode=e.t().rxMode();
                    s.noiseBudget=RadioServer.noiseParts(level,e.t().rxHz(),e.t().rxMode(),
                        SpaceWeather.at(level),p.position());
                    double[] pcm16=AudioResampler.linear(reception.audio(),800);
                    ArrayDeque<Double> pending=PENDING.computeIfAbsent(p.getUUID(),k->new ArrayDeque<>());
                    for(double sample:pcm16)pending.addLast(Math.clamp(sample,-1.0,1.0));
                    int modeOrdinal=e.t().rxMode().ordinal();
                    float quality=(float)Math.clamp((reception.snrDb()-2.0)/25.0,0.0,1.0);
                    UUID transmitterId=reception.transmitterId();
                    long sourceId=transmitterId==null?0L:transmitterId.getMostSignificantBits()^transmitterId.getLeastSignificantBits();
                    float extendedGain=(float)ChannelRules.gain(link.receivedPowerDbm());
                    META.put(p.getUUID(),new Meta(modeOrdinal,quality,sourceId,extendedGain));
                    if(!deliveryLogged){
                        deliveryLogged=true;
                        org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                            "Cross-mod bridge delivering Skyfield reception to HamRadio receiver {}",p.getGameProfile().name());
                    }
                }
            }
        }
        // Drain 2-3 20 ms frames per game tick (50 ms audio per 50 ms tick) to match RadioAudio's
        // real-time consumption rate. Delivering only 1 frame per tick starves the client's cursor
        // and causes constant rebuffering gaps.
        for(UUID id:new ArrayList<>(PENDING.keySet())){
            ServerPlayer p=level.getServer().getPlayerList().getPlayer(id);
            Meta meta=META.get(id);
            ArrayDeque<Double> pending=PENDING.get(id);
            if(p==null||p.level()!=level||meta==null||pending==null){PENDING.remove(id);META.remove(id);continue;}
            while(pending.size()>4800)pending.removeFirst();
            boolean extended=ServerPlayNetworking.canSend(p,Packets.ChannelFrame.TYPE);
            if(!extended&&!ServerPlayNetworking.canSend(p,Packets.Audio.TYPE))continue;
            int count=framesPerTick(level.getGameTime());
            long nowSlot=Math.floorDiv(System.nanoTime(),20_000_000L);
            long prev=INTEROP_SLOTS.getOrDefault(id,Long.MIN_VALUE);
            for(int k=0;k<count&&pending.size()>=Packets.FRAME;k++){
                byte[] data=new byte[Packets.FRAME];
                for(int i=0;i<data.length;i++)data[i]=Packets.encode((int)Math.round(pending.removeFirst()*32767.0));
                if(extended){
                    long slot=nextSlot(prev,nowSlot);prev=slot;
                    ServerPlayNetworking.send(p,new Packets.ChannelFrame(data,meta.modeOrdinal,meta.sourceId,slot,meta.gain,0.0f,false));
                }else ServerPlayNetworking.send(p,new Packets.Audio(data,meta.modeOrdinal,meta.quality));
            }
            if(prev!=Long.MIN_VALUE)INTEROP_SLOTS.put(id,prev);
        }
    }

    /**
     * Skyfield CW -> HamRadio CW: uses Groundwave link budget for signal/SNR/path,
     * applies HamRadio's own CW admission and squelch rules, and synthesizes native
     * 700 Hz tone frames (keyed by Skyfield's 0/1 keying envelope) so the client's
     * cwPitch filter, ComplexMixer offset and cwAgc behave identically to local CW.
     */
    private static void deliverSkyCw(ServerLevel level,List<Object[]> sky,VirtualWorld world){
        boolean anyCw=false;
        for(Object[] row:sky)if(row.length>8&&"CW".equals(row[8])){anyCw=true;break;}
        if(!anyCw&&CW_RX.isEmpty())return;
        long now=level.getGameTime();
        for(ServerPlayer p:level.players()){
            RadioServer.Session s=RadioServer.sessions.get(p.getUUID());
            if(s==null||s.background)continue;
            RadioServer.Endpoint e=RadioServer.endpoint(p,s);
            if(e==null||RadioServer.onAir(e)||!e.hasPower(1))continue;
            if(e.t().rxMode()!=RadioCatalog.Mode.CW)continue;
            boolean extended=ServerPlayNetworking.canSend(p,Packets.ChannelFrame.TYPE);
            if(!extended&&!ServerPlayNetworking.canSend(p,Packets.Audio.TYPE))continue;
            long rxHz=e.t().rxHz();
            RadioServer.Site site=e.site(rxHz);
            var at=site!=null?site.pos():p.position();
            Vector3 rxPos=new Vector3(at.x,at.y,at.z);
            int bw=e.t().bandwidthFor(RadioCatalog.Mode.CW);

            Object[] bestRow=null;LinkReport bestLink=null;double bestDbm=Double.NEGATIVE_INFINITY;
            for(Object[] row:sky){
                try{
                    if(row.length<9||!"CW".equals(row[8]))continue;
                    long txHz=((Number)row[5]).longValue();
                    if(!radio.audio.ChannelRules.cwPass(txHz-rxHz,e.t().cwPitch,bw))continue;
                    double[] keyEnv=(double[])row[7];
                    if(keyEnv==null)continue;
                    Vector3 txPos=new Vector3(((Number)row[2]).doubleValue(),((Number)row[3]).doubleValue(),((Number)row[4]).doubleValue());
                    double watts=((Number)row[6]).doubleValue();
                    LinkReport link=LinkEngine.evaluate(world,new LinkRequest(txPos,rxPos,txHz,watts,0.0,0.0,bw,0.0,0.0));
                    if(link==null||!link.supported())continue;
                    double dbm=link.receivedPowerDbm(),snr=link.snrDb();
                    boolean gate=radio.audio.ChannelRules.receives(true,extended,e.t().currentSquelch(),snr,dbm,
                        RadioCatalog.Mode.CW.requiredSnr(),link.noiseFloorDbm());
                    if(gate&&dbm>bestDbm){bestRow=row;bestLink=link;bestDbm=dbm;}
                }catch(RuntimeException ignored){}
            }
            CwRx st=CW_RX.get(p.getUUID());
            if(bestRow==null){
                // Skyfield drops a manual CW transmitter from activeTransmitters whenever the
                // key is up (transmitting=false). Mirror HamRadio CwKeyer's 650 ms key-up hang:
                // keep streaming silent/ringing CwTone frames so the client's 20 ms cursor,
                // IfFilter and cwAgc never starve or reset between elements.
                if(st==null||now-st.lastSeenTick>13L){CW_RX.remove(p.getUUID());continue;}
                st.lastEnv=0.0;
                while(!st.env.isEmpty())st.env.pollFirst();
                pushEnvelope(st,ZERO_ENV);
                s.heardAt=now;
            }else{
                double[] keyEnv=(double[])bestRow[7];
                if(keyEnv==null||keyEnv.length==0)continue;
                if(st==null){st=new CwRx();CW_RX.put(p.getUUID(),st);}
                long txHz=((Number)bestRow[5]).longValue();
                long sourceId=((UUID)bestRow[0]).getMostSignificantBits()^((UUID)bestRow[0]).getLeastSignificantBits();
                double offsetHz=ChannelRules.offset(txHz,rxHz,Long.hashCode(sourceId),p.getUUID().hashCode(),0.0);
                if(!radio.audio.ComplexMixer.allowed(offsetHz))continue;
                st.sourceId=sourceId;
                st.offset=(float)offsetHz;
                st.gain=(float)ChannelRules.gain(bestLink.receivedPowerDbm());
                st.quality=(float)Math.clamp((bestLink.snrDb()-2.0)/25.0,0.0,1.0);
                st.signal=bestLink.receivedPowerDbm();
                st.snr=bestLink.snrDb();
                st.budget=bestLink.explanation();
                st.lastSeenTick=now;

                s.signal=st.signal;
                s.snr=st.snr;
                s.budget=st.budget;
                s.heardAt=now;
                s.heardHz=rxHz;
                s.heardMode=RadioCatalog.Mode.CW;
                s.noiseBudget=RadioServer.noiseParts(level,rxHz,RadioCatalog.Mode.CW,SpaceWeather.at(level),p.position());

                pushEnvelope(st,keyEnv);
            }

            while(st.env.size()>1600)st.env.removeFirst();
            int count=framesPerTick(now);
            long nowSlot=Math.floorDiv(System.nanoTime(),20_000_000L);
            for(int f=0;f<count;f++){
                byte[] data=new byte[Packets.FRAME];
                for(int i=0;i<Packets.FRAME;i++){
                    double env=st.env.isEmpty()?st.lastEnv:st.env.removeFirst();
                    st.lastEnv=env;
                    data[i]=Packets.encode((int)(st.tone.sample(env>0.45,0.32)*32767.0));
                }
                if(extended){
                    long slot=nextSlot(st.slot,nowSlot);st.slot=slot;
                    ServerPlayNetworking.send(p,new Packets.ChannelFrame(data,RadioCatalog.Mode.CW.ordinal(),st.sourceId,slot,st.gain,st.offset,false));
                }else{
                    ServerPlayNetworking.send(p,new Packets.Audio(data,RadioCatalog.Mode.CW.ordinal(),st.quality));
                }
            }
        }
        if(now%40L==0L){
            java.util.Set<UUID> online=new HashSet<>();
            for(ServerPlayer p:level.players())online.add(p.getUUID());
            CW_RX.keySet().retainAll(online);
        }
    }

    /** Decimate a 50 ms 48 kHz keying window into 800 envelope values at 16 kHz and append to the stream queue. */
    private static void pushEnvelope(CwRx st,double[] keyEnv){
        int bins=800;
        for(int b=0;b<bins;b++){
            int from=b*keyEnv.length/bins,to=(b+1)*keyEnv.length/bins;
            if(to<=from)to=Math.min(keyEnv.length,from+1);
            double sum=0;for(int j=from;j<to;j++)sum+=keyEnv[j];
            st.env.addLast(sum/Math.max(1,to-from));
        }
    }

    private static void pruneCaptures(ServerLevel level){
        Map<UUID,Capture> captures=CAPTURES.get(level);
        if(captures!=null){
            long now=level.getGameTime();
            captures.values().removeIf(c->now-c.lastTick>(c.cw()?40:10));
        }
    }

    private static List<Object[]> skyfieldTransmitters(ServerLevel level){
        try{
            if(!resolveSkyfieldBridge())return null;
            @SuppressWarnings("unchecked") List<Object[]> rows=(List<Object[]>)SKY_TRANSMITTERS.invoke(null,level);
            return rows;
        }catch(Throwable absentOrIncompatible){
            if(!unavailableLogged){
                unavailableLogged=true;
                org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                    "Skyfield cross-mod bridge unavailable: {}",absentOrIncompatible.toString());
            }
            return null;
        }
    }

    private static VirtualWorld skyfieldWorld(ServerLevel level){
        try{
            if(!resolveSkyfieldBridge())return null;
            return (VirtualWorld)SKY_WORLD.invoke(null,level,BlockPos.ZERO);
        }catch(Throwable absentOrIncompatible){return null;}
    }

    private static volatile Method SKY_TRANSMITTERS,SKY_WORLD;
    private static volatile boolean bridgeResolved;

    private static boolean resolveSkyfieldBridge(){
        if(SKY_TRANSMITTERS!=null&&SKY_WORLD!=null)return true;
        if(bridgeResolved)return false;
        try{
            Class<?> bridge=Class.forName("skyfield.fabric.SkyfieldBridge");
            SKY_TRANSMITTERS=bridge.getMethod("activeTransmitters",ServerLevel.class);
            SKY_WORLD=bridge.getMethod("world",ServerLevel.class,BlockPos.class);
            bridgeResolved=true;
            return true;
        }catch(Throwable absentOrIncompatible){
            bridgeResolved=true;
            if(!unavailableLogged){
                unavailableLogged=true;
                org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                    "Skyfield cross-mod bridge unavailable: {}",absentOrIncompatible.toString());
            }
            return false;
        }
    }

    private static final class Capture{
        final String mode;
        final UUID id;
        String callsign="";
        double x,y,z;
        long frequencyHz,lastTick=Long.MIN_VALUE,lastKeyTick=Long.MIN_VALUE;
        double watts;
        final dev.groundwave.audio.Agc agc=new dev.groundwave.audio.Agc(8.0,220.0,8.0,16000);
        final dev.groundwave.audio.MicFramer framer=new dev.groundwave.audio.MicFramer(800,8);
        private record KeySeg(long startNs,double[] env){}
        private final ArrayDeque<KeySeg> keySegs=new ArrayDeque<>();
        private long nextSegNs=Long.MIN_VALUE;
        Capture(String mode,UUID owner){
            this.mode=mode;
            this.id="CW".equals(mode)?new UUID(0x484D52574357L,owner.getLeastSignificantBits()):UUID.randomUUID();
        }
        boolean cw(){return "CW".equals(mode);}
        synchronized void append(double[] incoming,long tick,String call,double px,double py,double pz,long hz,double w){
            callsign=call;x=px;y=py;z=pz;frequencyHz=hz;watts=w;lastTick=tick;
            framer.accept(incoming,tick);
        }
        /** Extract per-sample keying envelope from native CwTone PCM and append it on a contiguous 20 ms wall-clock timeline. */
        synchronized void appendKey(byte[] data,long tick,String call,double px,double py,double pz,long hz,double w){
            callsign=call;x=px;y=py;z=pz;frequencyHz=hz;watts=w;lastTick=tick;
            // Extract keying envelope via 5 ms RMS blocks (80 samples @ 16 kHz) so carrier zero-crossings
            // never alias into envelope oscillation, while preserving sub-frame key edges.
            double[] env=new double[data.length];
            for(int base=0;base<data.length;base+=80){
                int end=Math.min(data.length,base+80);
                double sq=0;for(int j=base;j<end;j++){double v=Packets.decode(data[j])/32768.0;sq+=v*v;}
                double rms=Math.sqrt(sq/Math.max(1,end-base));
                double val=Math.min(1.0,rms/0.16);
                for(int j=base;j<end;j++)env[j]=val;
            }
            long nowNs=System.nanoTime();
            if(nextSegNs==Long.MIN_VALUE||nowNs-nextSegNs>80_000_000L||nextSegNs-nowNs>80_000_000L)nextSegNs=nowNs-20_000_000L;
            keySegs.addLast(new KeySeg(nextSegNs,env));
            nextSegNs+=20_000_000L;
            while(keySegs.size()>16)keySegs.removeFirst();
        }
        synchronized double[] snapshot48k(long tick){
            if(cw()){
                if(keySegs.isEmpty())return null;
                long nowNs=System.nanoTime();
                long cutoff=nowNs-400_000_000L;
                while(!keySegs.isEmpty()&&keySegs.peekFirst().startNs+20_000_000L<cutoff)keySegs.removeFirst();
                if(keySegs.isEmpty())return null;
                // 50 ms window ending 20 ms ago, sitting comfortably inside the captured timeline.
                long wStart=nowNs-70_000_000L;
                List<KeySeg> list=new ArrayList<>(keySegs);
                double[] out=new double[2400];
                int si=0;
                for(int i=0;i<out.length;i++){
                    long tNs=wStart+(long)Math.round(i*(50_000_000.0/2400));
                    while(si<list.size()-1&&tNs>=list.get(si).startNs()+20_000_000L)si++;
                    KeySeg seg=list.get(si);
                    int idx=(int)((tNs-seg.startNs())/62_500L);
                    if(idx<0)out[i]=(seg.startNs()-tNs>25_000_000L)?0.0:seg.env()[0];
                    else if(idx>=seg.env().length)out[i]=(tNs-(seg.startNs()+20_000_000L)>25_000_000L)?0.0:seg.env()[seg.env().length-1];
                    else out[i]=seg.env()[idx];
                }
                return out;
            }
            double[] recent=framer.next(tick,10);
            if(recent==null)return null;
            return dev.groundwave.audio.AudioResampler.linear(recent,2400);
        }
    }
}
