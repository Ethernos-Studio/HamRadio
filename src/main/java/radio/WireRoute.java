package radio;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import radio.tower.rotator.TowerRotatorBlockEntity;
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
    static boolean usable(ServerPlayer p,Device d,boolean coax){return d!=null&&!d.burnt&&d.access(p)&&p.level().mayInteract(p,d.getBlockPos())&&(coax?d.radio()||d.antennaEndpoint()||d.kind.equals("coax_selector"):d.radio()||d.battery()||d.generator()||d.dock()||d.needsPower());}
    static void click(ServerPlayer p,UseOnContext c,boolean coax){
        var l=p.level();BlockPos hit=c.getClickedPos();
        Device dst=Device.at(l,DeviceBlock.root(l,hit));
        TowerRotatorBlockEntity dstRot=dst==null?TowerB2Bridge.rotator(l,hit):null;
        if(dstRot!=null)dstRot.refreshTower(l,true);
        Draft q=DRAFT.get(p.getUUID());
        TowerRotatorBlockEntity srcRot=null;
        if(q!=null){
            srcRot=TowerB2Bridge.rotator(l,q.pos);
            if(srcRot!=null&&!srcRot.serial().toString().equals(q.origin.toString()))srcRot=null;
        }
        if(srcRot!=null||dstRot!=null){rotatorClick(p,l,srcRot,dst,dstRot,q,coax,c.getItemInHand());return;}
        clickLegacy(p,c,coax);
    }
    private static boolean usableRotator(ServerPlayer p,TowerRotatorBlockEntity be,boolean coax){
        return be!=null&&be.access(p)&&p.level().mayInteract(p,be.getBlockPos())&&be.enabled()&&(!coax||be.structureOk()&&be.antennaType()!=null);
    }
    private static void consumeReel(ItemStack reel,ServerPlayer p,BigInteger remain){
        if(p.hasInfiniteMaterials())return;
        if(remain.signum()==0)reel.shrink(1);else GearItems.Reel.length(reel,remain);
    }
    private static void rotatorClick(ServerPlayer p,ServerLevel l,TowerRotatorBlockEntity srcRot,Device dstDevice,TowerRotatorBlockEntity dstRot,Draft q,boolean coax,ItemStack reel){
        Device srcDevice=srcRot==null&&q!=null?Device.at(l,q.pos):null;
        if(q==null){
            // 以旋转器作起点
            if(!usableRotator(p,dstRot,coax)){AntennaPlacement.red(p,"旋转器不可用：需要完整塔体"+(coax?"、已安装天线":"")+"、权限与电源线资格。");return;}
            DRAFT.put(p.getUUID(),new Draft(dstRot.serial(),l.dimension().identifier().toString(),dstRot.getBlockPos().immutable(),coax,reel,l.getGameTime()+2400));
            Device.message(p,"已选旋转器端点；右键另一端连接，潜行右键断开。");
            return;
        }
        boolean srcOk=srcRot!=null?usableRotator(p,srcRot,coax):srcDevice!=null&&usable(p,srcDevice,coax)&&srcDevice.serial.toString().equals(q.origin.toString());
        if(!srcOk){cancel(p);AntennaPlacement.red(p,"旋转器/线缆起点已失效；未消耗线材。");return;}
        if(srcRot!=null&&dstRot!=null){cancel(p);AntennaPlacement.red(p,"不能把两个旋转器直接相连。");return;}
        if(coax){
            Device radio=srcRot!=null?dstDevice:srcDevice;
            TowerRotatorBlockEntity rot=srcRot!=null?srcRot:dstRot;
            if(radio==null||rot==null||!radio.radio()||!rot.enabled()||!rot.structureOk()||rot.antennaType()==null){
                cancel(p);AntennaPlacement.red(p,"同轴必须连接「电台」与「装好完整塔体+天线」的旋转器。");return;
            }
            boolean previous=rot.radioSerial()!=null&&rot.radioSerial().equals(radio.serial)&&rot.radioPos()!=null&&rot.radioPos().equals(radio.getBlockPos());
            if(previous){
                if(p.isShiftKeyDown()){
                    TowerB2Bridge.detachRadio(l,rot);rot.syncAll(l);cancel(p);Device.message(p,"已断开同轴（不退线材）。");
                }else AntennaPlacement.red(p,"两端已连接。");
                return;
            }
            if(TowerB2Bridge.bandsFor(rot).isEmpty()){AntennaPlacement.red(p,"该天线没有兼容波段。");return;}
            int port=TowerB2Bridge.freePort(radio,rot);
            if(port<0){AntennaPlacement.red(p,"该电台没有空闲的兼容射频口。");return;}
            long len=length(radio.getBlockPos(),rot.getBlockPos());
            var remain=GearItems.Reel.length(reel).subtract(BigInteger.valueOf(len));
            if(!p.hasInfiniteMaterials()&&remain.signum()<0){AntennaPlacement.red(p,"线材不足，需要 "+len+" 米。");return;}
            TowerB2Bridge.attachCoax(radio,rot,len,port);rot.syncAll(l);cancel(p);consumeReel(reel,p,remain);
            Device.message(p,"已连接同轴到旋转器（"+len+" 米）。");
        }else{
            Device battery=srcRot!=null?dstDevice:srcDevice;
            TowerRotatorBlockEntity rotx=srcRot!=null?srcRot:dstRot;
            if(battery==null||!battery.battery()||rotx==null){cancel(p);AntennaPlacement.red(p,"电源线必须连接「电池」与「旋转器」。");return;}
            if(rotx.hasPowerLink(battery.serial)){
                if(p.isShiftKeyDown()){
                    rotx.removePowerLink(battery.serial);
                    battery.power.removeIf(y->y.pos().equals(rotx.getBlockPos())&&y.serial().equals(rotx.serial().toString()));
                    battery.setChanged();rotx.syncAll(l);cancel(p);Device.message(p,"已断开旋转器供电（不退线材）。");
                }else AntennaPlacement.red(p,"两端已连接。");
                return;
            }
            if(rotx.powerLinks().size()>=8){AntennaPlacement.red(p,"旋转器供电线已达上限。");return;}
            long len=length(battery.getBlockPos(),rotx.getBlockPos());
            var remain=GearItems.Reel.length(reel).subtract(BigInteger.valueOf(len));
            if(!p.hasInfiniteMaterials()&&remain.signum()<0){AntennaPlacement.red(p,"线材不足，需要 "+len+" 米。");return;}
            rotx.addPowerLink(battery.getBlockPos(),battery.serial,len);
            battery.power.add(new Device.Link(rotx.getBlockPos(),rotx.serial().toString(),len,0,List.of()));
            battery.setChanged();rotx.syncAll(l);cancel(p);consumeReel(reel,p,remain);
            Device.message(p,"已连接旋转器供电（"+len+" 米）。");
        }
    }
    private static void clickLegacy(ServerPlayer p,UseOnContext c,boolean coax){
        var l=p.level();var id=p.getUUID();BlockPos hit=c.getClickedPos();Device dst=Device.at(l,DeviceBlock.root(l,hit));ItemStack reel=c.getItemInHand();
        Draft q=DRAFT.get(id);long now=l.getGameTime();String dim=l.dimension().identifier().toString();
        if(q!=null&&(q.expiry<now||q.reel!=reel||!q.dim.equals(dim)||q.coax!=coax)){cancel(p);q=null;}
        if(!usable(p,dst,coax)){AntennaPlacement.red(p,"请右键可用的设备，无需对准端口。");return;}
        if(q==null){DRAFT.put(id,new Draft(dst.serial,dim,dst.getBlockPos().immutable(),coax,reel,now+2400));Device.message(p,"已选起点；右键目标设备连接，潜行右键目标断开。");return;}
        Device src=Device.at(l,q.pos);if(!usable(p,src,coax)||!src.serial.equals(q.origin)){cancel(p);AntennaPlacement.red(p,"起点不可用；未消耗线材。");return;}
        boolean srcSw=src.kind.equals("coax_selector"),dstSw=dst.kind.equals("coax_selector");
        boolean matched=coax?(src.radio()&&dst.antennaEndpoint()||src.antennaEndpoint()&&dst.radio()
            ||src.radio()&&dstSw||dst.radio()&&srcSw||srcSw&&dst.antennaEndpoint()||dstSw&&src.antennaEndpoint()||srcSw&&dstSw):Device.powerMatch(src,dst);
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
        int ps=0,pd=0; // port stored on src's Link / on dst's Link
        if(coax){
            if(srcSw&&dstSw){
                // Cascade: an upstream switch's free OUT channel feeds a downstream switch's free common IN port.
                Device outSw=src,inSw=dst;int ch=-1;
                Set<Integer> usedOut=new HashSet<>();for(var lnk:outSw.radioLinks())if(lnk.port()>=0)usedOut.add(lnk.port());
                ch=firstFreeChannel(usedOut);
                boolean okForward=ch>=0&&inSw.radioLinks().stream().noneMatch(lnk->lnk.port()<0);
                if(!okForward){
                    outSw=dst;inSw=src;usedOut=new HashSet<>();for(var lnk:outSw.radioLinks())if(lnk.port()>=0)usedOut.add(lnk.port());
                    ch=firstFreeChannel(usedOut);
                    boolean okReverse=ch>=0&&inSw.radioLinks().stream().noneMatch(lnk->lnk.port()<0);
                    if(!okReverse){AntennaPlacement.red(p,"级联请接「上级切换器空闲 OUT ↔ 下级切换器空闲 IN」（每端 IN 限 1 线、OUT 限 1 线）；未扣料。");return;}
                }
                if(outSw==src){ps=ch;pd=-1;}else{ps=-1;pd=ch;}
            }else if(srcSw||dstSw){
                Device sw=srcSw?src:dst,other=srcSw?dst:src;
                if(other.radio()){
                    if(sw.radioLinks().stream().anyMatch(lnk->lnk.port()<0)){AntennaPlacement.red(p,"切换器公共端 IN 已连接电台（最多 1 台）；请先潜行断开。");return;}
                    var bands=RadioCatalog.bands;
                    int port=RadioPorts.free(other.kind,bands,other.radioLinks().stream().map(Device.Link::port).collect(java.util.stream.Collectors.toSet()),other.radioLinks().size());
                    if(port<0){AntennaPlacement.red(p,"该电台没有适用的空闲同轴端口；未扣料。");return;}
                    if(srcSw)pd=port;else ps=port;
                    if(srcSw)ps=-1;else pd=-1; // switch-side Link stores -1 for the common IN cable
                }else{
                    if(!other.radioLinks().isEmpty()){AntennaPlacement.red(p,"该天线已连接馈线；请先断开。");return;}
                    Set<Integer> used=new HashSet<>();for(var lnk:sw.radioLinks())if(lnk.port()>=0)used.add(lnk.port());
                    int ch=firstFreeChannel(used);
                    if(ch<0){AntennaPlacement.red(p,"4 个输出通道 A–D 已全部占用。");return;}
                    if(srcSw)ps=ch;else pd=ch;
                }
            }else{
                var radio=src.radio()?src:dst;var ant=src.radio()?dst:src;
                if(!ant.radioLinks().isEmpty()){AntennaPlacement.red(p,"天线已连接；未扣料。");return;}
                var bands=RadioCatalog.bands.stream().filter(ant::acceptsBand).sorted(Comparator.comparing(b->!b.name().equals(ant.band))).toList();
                int port=RadioPorts.free(radio.kind,bands,radio.radioLinks().stream().map(Device.Link::port).collect(java.util.stream.Collectors.toSet()),radio.radioLinks().size());
                if(port<0){AntennaPlacement.red(p,"没有适用的空闲同轴端口；未扣料。");return;}
                if(src.radio())ps=port;else pd=port;
            }
        }else if(src.power.size()>=Device.MAX_LINKS||dst.power.size()>=Device.MAX_LINKS){AntennaPlacement.red(p,"设备连接数量达到上限。");return;}
        long len=length(src.getBlockPos(),dst.getBlockPos());var remain=GearItems.Reel.length(reel).subtract(BigInteger.valueOf(len));
        if(!p.hasInfiniteMaterials()&&remain.signum()<0){AntennaPlacement.red(p,"线材不足，需要 "+len+" 米。");return;}
        attach(src,dst,len,ps,coax);attach(dst,src,len,pd,coax);cancel(p);
        if(!p.hasInfiniteMaterials()){if(remain.signum()==0)reel.shrink(1);else GearItems.Reel.length(reel,remain);}
        String portName="";
        if(coax){if(srcSw&&dstSw)portName="  级联 OUT→IN";else if(srcSw)portName="  IN→OUT "+("ABCD".charAt(pd>=0&&pd<4?pd:0));else if(dstSw)portName="  IN→OUT "+("ABCD".charAt(ps>=0&&ps<4?ps:0));else{Device rr=src.radio()?src:dst;int pp=src.radio()?ps:pd;if(pp>=0&&pp<RadioPorts.ports(rr.kind).size())portName="  "+RadioPorts.ports(rr.kind).get(pp).label();}}
        Device.message(p,"已连接 "+len+" 米"+portName+"。");
    }
    static int firstFreeChannel(Collection<Integer> used){for(int i=0;i<4;i++)if(!used.contains(i))return i;return -1;}
    private static void attach(Device a,Device b,long n,int port,boolean coax){var x=new Device.Link(b.getBlockPos(),b.serial.toString(),n,port,List.of());if(!coax)a.power.add(x);else if(a.rf==null)a.rf=x;else a.moreRf.add(x);a.clearMatch();a.setChanged();}
}
