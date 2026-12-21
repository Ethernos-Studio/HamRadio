package radio;

import dev.groundwave.audio.AudioResampler;
import dev.groundwave.audio.ChannelRules;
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
    private static final Map<UUID,ArrayDeque<Double>> PENDING=new HashMap<>();
    private static final Map<UUID,Long> INTEROP_SLOTS=new HashMap<>();
    private static final Map<ServerLevel,Map<UUID,Capture>> CAPTURES=new WeakHashMap<>();
    private static final int CAPTURE_SAMPLES=4800;
    private static volatile boolean unavailableLogged;
    private static volatile boolean deliveryLogged;
    private static long captureFrames;

    private RadioInterop(){}

    /** Called from RadioServer.route for every transmitted FM/NFM audio frame. */
    static void capture(RadioServer.Endpoint tx,byte[] data){
        if(data==null||data.length!=Packets.FRAME||!tx.t().mode.fm())return;
        ServerLevel level=tx.player().level();
        RadioServer.Site site=tx.site(tx.t().txHz(),true);
        var at=site!=null?site.pos():tx.player().position();
        Map<UUID,Capture> map=CAPTURES.computeIfAbsent(level,k->new HashMap<>());
        Capture capture=map.computeIfAbsent(tx.player().getUUID(),k->new Capture());
        double[] samples=new double[data.length];
        for(int i=0;i<data.length;i++)samples[i]=capture.agc.apply(Packets.decode(data[i])/32768.0);
        capture.append(samples,level.getGameTime(),tx.player().getGameProfile().name(),
            at.x,at.y,at.z,tx.t().txHz(),tx.watts());
        if(++captureFrames%64==0){
            org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                "RadioInterop captureFrames={} tx={} queuedSamples={}",
                captureFrames,tx.player().getGameProfile().name(),capture.size);
        }
    }

    /**
     * Snapshot of recent HamRadio FM transmissions for the Skyfield receiver
     * adapter. Object[] layout: {UUID, callsign, x, y, z, frequencyHz, watts,
     * double[2400] audio at 48 kHz}.
     */
    public static List<Object[]> externalTransmitters(ServerLevel level){
        Map<UUID,Capture> map=CAPTURES.get(level);
        if(map==null)return List.of();
        long now=level.getGameTime();
        List<Object[]> result=new ArrayList<>();
        map.values().removeIf(c->now-c.lastTick>10);
        for(Capture c:map.values()){
            double[] audio=c.snapshot48k();
            result.add(new Object[]{c.id,c.callsign,c.x,c.y,c.z,c.frequencyHz,c.watts,audio});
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
                StationEndpoint ep=new StationEndpoint(id,"skyfield",(String)row[1],pos,
                    ((Number)row[5]).longValue(),Modulation.FM,((Number)row[6]).doubleValue(),0.0,0.0,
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
                case "CW"->Modulation.CW;
                default->null;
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
        if(sky.isEmpty()||!anyReceiver)return;
        if(level.getGameTime()%20L==0L){
            org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                "RadioInterop tick={} skyfieldTx={} busEndpoints={} pendingReceivers={}",
                level.getGameTime(),sky.size(),bus.endpoints().size(),PENDING.size());
        }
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
            while(pending.size()>=Packets.FRAME){
                byte[] data=new byte[Packets.FRAME];
                for(int i=0;i<data.length;i++)data[i]=Packets.encode((int)Math.round(pending.removeFirst()*32767.0));
                if(extended){
                    long nowSlot=Math.floorDiv(System.nanoTime(),20_000_000L);
                    long previous=INTEROP_SLOTS.getOrDefault(p.getUUID(),Long.MIN_VALUE);
                    long slot=Math.min(nowSlot+4,Math.max(nowSlot-2,previous+1));
                    INTEROP_SLOTS.put(p.getUUID(),slot);
                    ServerPlayNetworking.send(p,new Packets.ChannelFrame(data,modeOrdinal,sourceId,slot,extendedGain,0.0f,false));
                }else ServerPlayNetworking.send(p,new Packets.Audio(data,modeOrdinal,quality));
                if(!deliveryLogged){
                    deliveryLogged=true;
                    org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                        "Cross-mod bridge delivering Skyfield reception to HamRadio receiver {}",p.getGameProfile().name());
                }
            }
        }
    }

    private static void pruneCaptures(ServerLevel level){
        Map<UUID,Capture> captures=CAPTURES.get(level);
        if(captures!=null){
            long now=level.getGameTime();
            captures.values().removeIf(c->now-c.lastTick>10);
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
        final UUID id=UUID.randomUUID();
        String callsign="";
        double x,y,z;
        long frequencyHz,lastTick=Long.MIN_VALUE;
        double watts;
        double[] samples=new double[CAPTURE_SAMPLES];
        final dev.groundwave.audio.Agc agc=new dev.groundwave.audio.Agc(8.0,220.0,8.0,16000);
        int size;
        void append(double[] incoming,long tick,String call,double px,double py,double pz,long hz,double w){
            callsign=call;x=px;y=py;z=pz;frequencyHz=hz;watts=w;lastTick=tick;
            int count=Math.min(incoming.length,CAPTURE_SAMPLES);
            if(size+count>CAPTURE_SAMPLES){
                int drop=size+count-CAPTURE_SAMPLES;
                System.arraycopy(samples,drop,samples,0,size-drop);
                size-=drop;
            }
            System.arraycopy(incoming,0,samples,size,count);size+=count;
        }
        double[] snapshot48k(){
            double[] recent=new double[800];
            int take=Math.min(800,size);
            System.arraycopy(samples,size-take,recent,800-take,take);
            return dev.groundwave.audio.AudioResampler.linear(recent,2400);
        }
    }
}
