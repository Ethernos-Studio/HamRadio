package radio;

import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import java.util.*;

final class TailAudio {
    private static final Map<UUID,byte[]> CLIPS=new HashMap<>();
    private static final Map<UUID,Long> LAST=new HashMap<>(), PLAYED=new HashMap<>();
    private static final byte[][] PRESETS={tone(740,0),tone(570,880),tone(1020,590)};
    private TailAudio(){}
    static boolean valid(byte[] pcm){if(pcm.length<800||pcm.length>Packets.TailImport.LIMIT)return false;int dc=0,peak=0;for(byte b:pcm){if(b==Byte.MIN_VALUE)return false;int n=Packets.decode(b);dc+=n;peak=Math.max(peak,Math.abs(n));}return Math.abs(dc/(double)pcm.length)<4096&&peak<=24000;}
    static void accept(ServerPlayer p,byte[] b){
        long now=p.level().getGameTime();UUID id=p.getUUID();if(now-LAST.getOrDefault(id,-400L)<200)return;LAST.put(id,now);
        if(p.isSpectator()||!SatelliteService.allowCustomTail||!valid(b)){AntennaPlacement.red(p,"尾音无效、过长或服务器已禁用自定义尾音。");return;}
        CLIPS.put(id,b.clone());Device.message(p,"尾音已上传，电台选择「自定义」即可使用。");
    }
    static void end(RadioServer.Endpoint e){
        var s=e.session();if(s.listeners.isEmpty())return;long now=e.level().getGameTime();int sel=e.t().tail;
        byte[] clip=sel==0?null:sel==4?SatelliteService.allowCustomTail?CLIPS.get(e.player().getUUID()):null:PRESETS[sel-1];
        if(clip!=null&&now-PLAYED.getOrDefault(e.player().getUUID(),-100L)>=30){PLAYED.put(e.player().getUUID(),now);if(ServerPlayNetworking.canSend(e.player(),Packets.TailPlay.TYPE))ServerPlayNetworking.send(e.player(),new Packets.TailPlay(clip));
            for(ServerPlayer p:e.level().players())if(s.listeners.contains(p.getUUID())&&ServerPlayNetworking.canSend(p,Packets.TailPlay.TYPE))ServerPlayNetworking.send(p,new Packets.TailPlay(clip));}
        s.listeners.clear();
    }
    static void disconnect(UUID p){CLIPS.remove(p);LAST.remove(p);PLAYED.remove(p);}
    static void clear(){CLIPS.clear();LAST.clear();PLAYED.clear();}
    static byte[] tone(int a,int b){byte[] pcm=new byte[b==0?1440:2752];for(int i=0;i<pcm.length;i++){int hz=i<pcm.length/2||b==0?a:b;double env=Math.min(1,Math.min(i,pcm.length-i)/144.0);pcm[i]=Packets.encode((int)(env*7800*Math.sin(i*(2*Math.PI*hz)/16000)));}return pcm;}
}
