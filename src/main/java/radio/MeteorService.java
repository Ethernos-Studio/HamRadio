package radio;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.*;
import net.minecraft.world.level.Level;

/** Sends near-term events rather than revealing the world seed. */
final class MeteorService {
    private record Night(long day,List<Meteors.Trail> schedule) {}
    record Feed(String dimension,long clock,double scale,List<Meteors.Trail> trails) {}
    private static final Map<ServerLevel,Night> NIGHTS=new WeakHashMap<>();
    static Feed feed(ServerLevel level){
        long clock=level.getDefaultClockTime();
        if(!level.dimension().equals(Level.OVERWORLD))return new Feed(level.dimension().identifier().toString(),clock,RadioCatalog.distanceScale,List.of());
        long day=Math.floorDiv(clock,24000);
        var night=NIGHTS.get(level);
        if(night==null||night.day!=day){night=new Night(day,Meteors.schedule(level.getSeed(),day));NIGHTS.put(level,night);}
        return new Feed(level.dimension().identifier().toString(),clock,RadioCatalog.distanceScale,night.schedule.stream()
            .filter(t->t.starts()<=clock+45&&t.starts()+t.life()>clock).toList());
    }
    static void tick(ServerPlayer player){
        if((player.level().getGameTime()+player.getId())%20!=0||!ServerPlayNetworking.canSend(player,Packets.State.TYPE))return;
        var data=feed(player.level());
        // Empty updates are required to clear prior trails after a dimension or clock change.
        ServerPlayNetworking.send(player,new Packets.State("meteor_sky",RadioServer.JSON.toJson(data)));
    }
    private MeteorService(){}
}
