package radio;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import java.math.BigInteger;
import java.util.*;

final class WireRoute {
    // Decode existing 1.2.0 nodes without using them for display or metering.
    record Node(int x,int y,int z,boolean inside) {
        static final Codec<Node> CODEC=RecordCodecBuilder.create(i->i.group(Codec.INT.fieldOf("x").forGetter(Node::x),Codec.INT.fieldOf("y").forGetter(Node::y),Codec.INT.fieldOf("z").forGetter(Node::z),Codec.BOOL.fieldOf("inside").forGetter(Node::inside)).apply(i,Node::new));
    }
    record Draft(UUID origin,String dim,BlockPos pos,boolean coax,ItemStack reel,long expiry){}
    static final Map<UUID,Draft> DRAFT=new HashMap<>();
    static void cancel(ServerPlayer p){DRAFT.remove(p.getUUID());}
    static void clear(){DRAFT.clear();}
    static long metres(long x,long y,long z){return Math.abs(x)<=Integer.MAX_VALUE&&Math.abs(y)<=Integer.MAX_VALUE&&Math.abs(z)<=Integer.MAX_VALUE?Math.max(1,RadioPhysics.wireMeters((int)x,(int)y,(int)z)):Math.max(1,(long)Math.ceil(Math.hypot(Math.hypot(x,y),z)));}
    static long length(BlockPos a,BlockPos b){return metres((long)b.getX()-a.getX(),(long)b.getY()-a.getY(),(long)b.getZ()-a.getZ());}
    static boolean usable(ServerPlayer p,Device d,boolean coax){return d!=null&&!d.burnt&&d.access(p)&&p.level().mayInteract(p,d.getBlockPos())&&(coax?d.radio()||d.antennaEndpoint():d.radio()||d.battery()||d.generator()||d.dock());}
    static void click(ServerPlayer p,UseOnContext c,boolean coax){
        var l=p.level();var id=p.getUUID();BlockPos hit=c.getClickedPos();Device dst=Device.at(l,DeviceBlock.root(l,hit));ItemStack reel=c.getItemInHand();
        Draft q=DRAFT.get(id);long now=l.getGameTime();String dim=l.dimension().identifier().toString();
        if(q!=null&&(q.expiry<now||q.reel!=reel||!q.dim.equals(dim)||q.coax!=coax)){cancel(p);q=null;}
        if(!usable(p,dst,coax)){AntennaPlacement.red(p,"请右键可用的设备，无需对准端口。");return;}
        if(q==null){DRAFT.put(id,new Draft(dst.serial,dim,dst.getBlockPos().immutable(),coax,reel,now+2400));Device.message(p,"已选起点；右键目标设备连接，潜行右键目标断开。");return;}
        Device src=Device.at(l,q.pos);if(!usable(p,src,coax)||!src.serial.equals(q.origin)){cancel(p);AntennaPlacement.red(p,"起点不可用；未消耗线材。");return;}
        boolean matched=coax?src.radio()&&dst.antennaEndpoint()||src.antennaEndpoint()&&dst.radio():Device.powerMatch(src,dst);
        if(src==dst||!matched){AntennaPlacement.red(p,"设备类型不匹配；未扣料。");return;}
        boolean previous=(coax?src.radioLinks():src.power).stream().anyMatch(x->x.serial().equals(dst.serial.toString()))
            ||(coax?dst.radioLinks():dst.power).stream().anyMatch(x->x.serial().equals(src.serial.toString()));
        if(previous){
            if(p.isShiftKeyDown()){
                if(coax){src.removeRf(dst.serial.toString());dst.removeRf(src.serial.toString());}
                else{src.power.removeIf(x->x.serial().equals(dst.serial.toString()));dst.power.removeIf(x->x.serial().equals(src.serial.toString()));src.setChanged();dst.setChanged();}
                cancel(p);Device.message(p,"已断开；不退线材。");
            }else AntennaPlacement.red(p,"两端已连接；未扣料。");
            return;
        }
        int ps=0,pd=0;
        if(coax){
            var radio=src.radio()?src:dst;var ant=src.radio()?dst:src;
            if(!ant.radioLinks().isEmpty()){AntennaPlacement.red(p,"天线已连接；未扣料。");return;}
            var bands=RadioCatalog.bands.stream().filter(ant::acceptsBand).sorted(Comparator.comparing(b->!b.name().equals(ant.band))).toList();
            int port=RadioPorts.free(radio.kind,bands,radio.radioLinks().stream().map(Device.Link::port).collect(java.util.stream.Collectors.toSet()),radio.radioLinks().size());
            if(port<0){AntennaPlacement.red(p,"没有适用的空闲同轴端口；未扣料。");return;}
            if(src.radio())ps=port;else pd=port;
        }else if(src.power.size()>=Device.MAX_LINKS||dst.power.size()>=Device.MAX_LINKS){AntennaPlacement.red(p,"设备连接数量达到上限。");return;}
        long len=length(src.getBlockPos(),dst.getBlockPos());var remain=GearItems.Reel.length(reel).subtract(BigInteger.valueOf(len));
        if(!p.hasInfiniteMaterials()&&remain.signum()<0){AntennaPlacement.red(p,"线材不足，需要 "+len+" 米。");return;}
        attach(src,dst,len,ps,coax);attach(dst,src,len,pd,coax);cancel(p);
        if(!p.hasInfiniteMaterials()){if(remain.signum()==0)reel.shrink(1);else GearItems.Reel.length(reel,remain);}
        String portName=coax?"  "+RadioPorts.ports((src.radio()?src:dst).kind).get(src.radio()?ps:pd).label():"";
        Device.message(p,"已连接 "+len+" 米"+portName+"。");
    }
    private static void attach(Device a,Device b,long n,int port,boolean coax){var x=new Device.Link(b.getBlockPos(),b.serial.toString(),n,port,List.of());if(!coax)a.power.add(x);else if(a.rf==null)a.rf=x;else a.moreRf.add(x);a.clearMatch();a.setChanged();}
}
