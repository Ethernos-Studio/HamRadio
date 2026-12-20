package radio;

import dev.groundwave.audio.AudioResampler;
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
final class RadioInterop {
    private static final Map<ServerLevel,RadioBus> BUSES=new WeakHashMap<>();
    private static final Map<UUID,ArrayDeque<Double>> PENDING=new HashMap<>();
    private static volatile boolean unavailableLogged;
    private static volatile boolean deliveryLogged;

    private RadioInterop(){}

    static void tick(MinecraftServer server){
        for(ServerLevel level:server.getAllLevels())tickLevel(level);
    }

    private static void tickLevel(ServerLevel level){
        List<Object[]> sky=skyfieldTransmitters(level);
        if(sky==null)return;
        VirtualWorld world=skyfieldWorld(level);
        if(world==null)return;
        RadioBus bus=BUSES.computeIfAbsent(level,l->new RadioBus(world,0x47574C494E4BL));
        Set<UUID> next=new HashSet<>();
        for(Object[] row:sky){
            try{
                UUID id=(UUID)row[0];
                Vector3 pos=new Vector3(((Number)row[2]).doubleValue(),((Number)row[3]).doubleValue(),((Number)row[4]).doubleValue());
                StationEndpoint ep=new StationEndpoint(id,"skyfield",(String)row[1],pos,
                    ((Number)row[5]).longValue(),Modulation.FM,((Number)row[6]).doubleValue(),0.0,0.0,
                    true,(double[])row[7],0.0,0.0);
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
        }
        for(UUID old:new ArrayList<>(bus.endpoints().keySet()))if(!next.contains(old))bus.remove(old);
        for(RadioBus.BusReception reception:bus.tick()){
            if(!"hamradio".equals(reception.receiverSource()))continue;
            ServerPlayer p=level.getServer().getPlayerList().getPlayer(reception.receiverId());
            if(p==null||p.level()!=level)continue;
            RadioServer.Session s=RadioServer.sessions.get(p.getUUID());
            if(s==null||s.background)continue;
            RadioServer.Endpoint e=RadioServer.endpoint(p,s);
            if(e==null||RadioServer.onAir(e)||!e.hasPower(1))continue;
            if(!ServerPlayNetworking.canSend(p,Packets.Audio.TYPE))continue;
            double[] pcm16=AudioResampler.linear(reception.audio(),800);
            ArrayDeque<Double> pending=PENDING.computeIfAbsent(p.getUUID(),k->new ArrayDeque<>());
            for(double sample:pcm16)pending.addLast(Math.clamp(sample,-1.0,1.0));
            int modeOrdinal=e.t().rxMode().ordinal();
            float quality=(float)Math.clamp((reception.snrDb()-2.0)/25.0,0.0,1.0);
            while(pending.size()>=Packets.FRAME){
                byte[] data=new byte[Packets.FRAME];
                for(int i=0;i<data.length;i++)data[i]=Packets.encode((int)Math.round(pending.removeFirst()*32767.0));
                ServerPlayNetworking.send(p,new Packets.Audio(data,modeOrdinal,quality));
                if(!deliveryLogged){
                    deliveryLogged=true;
                    org.slf4j.LoggerFactory.getLogger("HamRadio").info(
                        "Cross-mod bridge delivering Skyfield reception to HamRadio receiver {}",p.getGameProfile().name());
                }
            }
        }
    }

    private static List<Object[]> skyfieldTransmitters(ServerLevel level){
        try{
            Class<?> c=Class.forName("skyfield.fabric.SkyfieldBridge");
            Method m=c.getMethod("activeTransmitters",ServerLevel.class);
            @SuppressWarnings("unchecked") List<Object[]> rows=(List<Object[]>)m.invoke(null,level);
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
            Class<?> c=Class.forName("skyfield.fabric.SkyfieldBridge");
            Method m=c.getMethod("world",ServerLevel.class,BlockPos.class);
            return (VirtualWorld)m.invoke(null,level,BlockPos.ZERO);
        }catch(Throwable absentOrIncompatible){return null;}
    }
}
