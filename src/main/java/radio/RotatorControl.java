package radio;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import radio.RotatorGeometry.Aim;
import java.util.*;

final class RotatorControl {
    Aim actual=new Aim(0,0), target=actual;
    enum Mode { MANUAL, SKY, GROUND, SATELLITE, MOON }
    Mode mode=Mode.MANUAL;
    BlockPos destination;
    int satellite;
    String status="待机";
    private long checkAt=-1;
    private UUID operator;
    boolean pathAvailable=true;
    boolean moonPreaim=true;
    double moonOffAz=0,moonOffEl=0;
    private boolean preaiming;
    private boolean hadPower;
    void park(double az){actual=new Aim(az,0);target=actual;}
    static boolean above(double elevation){return Double.isFinite(elevation)&&elevation>0;}
    void stop(String reason){mode=Mode.MANUAL;pathAvailable=true;target=actual;destination=null;satellite=0;status=reason;}
    CompoundTag tag(){
        var t=new CompoundTag();
        t.putDouble("az",actual.az());t.putDouble("el",actual.el());
        t.putBoolean("moon_preaim",moonPreaim);t.putDouble("moon_off_az",moonOffAz);t.putDouble("moon_off_el",moonOffEl);
        // Persist the tracking state itself: chunk unload/reload (or a server restart) used to silently
        // revert the rotator to MANUAL with target=actual, so tracking never resumed after the player
        // returned. The panel's highlighted tracking button is client-side UI only, which made the
        // antenna look "stuck" while the UI claimed it was still tracking.
        t.putString("mode",mode.name());
        t.putDouble("target_az",target.az());t.putDouble("target_el",target.el());
        t.putInt("satellite",satellite);
        if(destination!=null)t.putLong("destination",destination.asLong());
        return t;
    }
    void load(CompoundTag t){
        actual=new Aim(RotatorGeometry.wrap(t.getDoubleOr("az",0)),Math.clamp(t.getDoubleOr("el",0),RotatorGeometry.MIN,RotatorGeometry.MAX));
        moonPreaim=t.getBooleanOr("moon_preaim",true);
        moonOffAz=Math.clamp(t.getDoubleOr("moon_off_az",0),-45,45);
        moonOffEl=Math.clamp(t.getDoubleOr("moon_off_el",0),-30,30);
        Mode m=Mode.MANUAL;
        try{m=Mode.valueOf(t.getStringOr("mode","MANUAL"));}catch(IllegalArgumentException ignored){}
        mode=m;
        target=new Aim(RotatorGeometry.wrap(t.getDoubleOr("target_az",actual.az())),Math.clamp(t.getDoubleOr("target_el",actual.el()),RotatorGeometry.MIN,RotatorGeometry.MAX));
        satellite=Math.max(0,t.getIntOr("satellite",0));
        long dpos=t.getLongOr("destination",0);
        destination=dpos!=0?BlockPos.of(dpos):null;
        pathAvailable=m==Mode.SKY||m==Mode.GROUND?false:true;
        status=switch(m){
            case MOON->target.el()>0?"正在对月跟踪":"月球跟踪已恢复，等待月升";
            case SATELLITE->"正在跟踪";
            case SKY,GROUND->"正在重新计算指向";
            case MANUAL->actual.equals(target)?"已到位":"转动中";
        };
    }
    static Vec3 at(Device d){return Vec3.atBottomCenterOf(d.getBlockPos()).add(0,RotatorGeometry.pivot(d.kind,d.antennaHz,d.rotator!=null?d.rotator.actual:null),0);}
    static Vec3 axis(Aim a){var q=a.axis();return new Vec3(q.x(),q.y(),q.z());}
    static Device station(ServerLevel l,Device d){for(Device x:d.controlNeighborsThroughSwitch(l)){if(x!=null&&x.radio()&&!x.kind.equals("repeater"))return x;}return null;}
    static BlockPos obstruction(Device d,ServerLevel l,long hz,Aim a,ServerPlayer p){
        DeviceBlock b=(DeviceBlock)d.getBlockState().getBlock();var root=d.getBlockPos();
        for(var c:RotatorGeometry.cells(d.kind,hz,a)){BlockPos q=AntennaPlacement.pos(root,c);if(AntennaPlacement.solid(l,q,root,b)||AntennaPlacement.disallowed(l,p,q))return q;}
        return null;
    }
    /** Enables continuous game-Moon tracking on this rotator antenna. */
    boolean startMoon(ServerPlayer p,ServerLevel l,BlockPos antennaPos,long hz){
        if(hz<=0||RotatorGeometry.hf(hz)){status="请切换到 U/V 或 1.25 m 架设后使用月球跟踪";return false;}
        var ms=EmeLink.moonState(l,antennaPos);
        if(ms==null){status="月面跟踪仅支持主世界";return false;}
        stop("月球跟踪");mode=Mode.MOON;
        target=new Aim(ms.az(),Math.clamp(ms.el(),RotatorGeometry.MIN,RotatorGeometry.MAX));
        operator=p.getUUID();pathAvailable=true;
        status=ms.el()>0?"正在对月跟踪":"月球跟踪已开启，等待月升";
        return true;
    }
    void step(ServerLevel l,Device d){
        long hz=d.antennaHz;if(hz<=0)return;
        Device radio=station(l,d);boolean powered=radio!=null&&radio.available(l,1)&&d.enabled&&!d.burnt;
        boolean moonPowered=d.enabled&&!d.burnt&&(radio==null||radio.available(l,1));
        long tick=l.getGameTime();
        if(tick%10==0||checkAt<0){
            var block=obstruction(d,l,hz,actual,null);boolean clear=block==null;
            if(d.antennaClear!=clear){d.antennaClear=clear;d.sync();}d.obstruction=block;checkAt=tick;
        }
        if(mode==Mode.MOON){
            if(!moonPowered){if(hadPower||!d.enabled){stop("无供电或已关闭，停止月球跟踪");d.sync();}hadPower=false;return;}
            boolean powerChanged=!hadPower;hadPower=true;
            preaiming=false;
            if(tick%5==0||powerChanged){
                var ms=EmeLink.moonState(l,d.getBlockPos());
                if(ms==null){stop("非主世界，停止月球跟踪");d.sync();return;}
                double preaimEl=Math.max(3.0,Math.min(15.0,RadioServer.emeMinMoonEl));
                if(moonPreaim&&ms.el()<preaimEl){
                    // Vanilla game moon rises in +x (azimuth 90 deg) and sets in -x; hold at moonrise azimuth and pre-aim elevation.
                    target=new Aim(RotatorGeometry.wrap(90.0+moonOffAz),Math.clamp(preaimEl+moonOffEl,RotatorGeometry.MIN,RotatorGeometry.MAX));
                    preaiming=true;
                }else{
                    double az=ms.el()>89.25?actual.az():ms.az();
                    target=new Aim(RotatorGeometry.wrap(az+moonOffAz),Math.clamp(ms.el()+moonOffEl,RotatorGeometry.MIN,RotatorGeometry.MAX));
                }
            }
            if(!d.antennaClear){status="受阻："+(d.obstruction==null?"请检查净空":d.obstruction.toShortString());return;}
            if(target.el()<=0){status=moonPreaim?"月亮在地平线下，预指月出待机":"月亮在地平线下，待月升自动跟踪";return;}
            moveTowardsTarget(l,d,hz);return;
        }
        if(!powered){if(mode==Mode.SATELLITE){stop("无供电或已断开，停止跟踪");d.sync();}else if(hadPower)status="无供电，停止运动";hadPower=false;return;}
        boolean powerChanged=!hadPower;hadPower=true;
        if(mode==Mode.SATELLITE&&tick%5==0){
            var look=SatelliteService.look(satellite,SatelliteService.utc());
            if(look==null||!above(look.el())){stop(look==null?"轨道资料缺失或过期，已停跟":"卫星已落至地平线，已停跟");d.sync();return;}
            target=new Aim(look.el()>89.25?actual.az():look.az(),look.el());
        }
        if(mode==Mode.SKY||mode==Mode.GROUND){if(tick%10==0||powerChanged){pathAvailable=findTarget(l,d,radio);if(!pathAvailable)target=actual;}if(!pathAvailable)return;}
        if(!d.antennaClear){status="受阻："+(d.obstruction==null?"请检查净空":d.obstruction.toShortString());return;}
        moveTowardsTarget(l,d,hz);
    }
    private void moveTowardsTarget(ServerLevel l,Device d,long hz){
        if(actual.equals(target)){if(mode==Mode.MOON)status=preaiming?"预指月出：已对准月出方位（等待月升）":"正在对月跟踪";else if(mode==Mode.SATELLITE)status="正在跟踪";else if(status.startsWith("受阻")||status.startsWith("转动受阻"))status="已到位";return;}
        Aim next=actual.toward(target);
        double da=Math.IEEEremainder(next.az()-actual.az(),360);
        var mid=new Aim(RotatorGeometry.wrap(actual.az()+da*.5),(actual.el()+next.el())*.5);
        ServerPlayer actor=operator==null?null:l.getServer().getPlayerList().getPlayer(operator);
        var block=obstruction(d,l,hz,mid,actor);if(block==null)block=obstruction(d,l,hz,next,actor);
        if(block!=null){status="转动受阻："+block.toShortString();return;}
        actual=next;status=mode==Mode.SATELLITE?"正在跟踪":mode==Mode.MOON?(preaiming?"预指月出：转向月出方位中":"正在对月跟踪"):actual.equals(target)?"已到位":"转动中";d.sync();
    }
    private boolean findTarget(ServerLevel l,Device d,Device radio){
        Vec3 diff=Vec3.atCenterOf(destination).subtract(at(d));var direct=RotatorGeometry.toward(diff.x,diff.y,diff.z,actual.az());
        if(diff.lengthSqr()<1){status="目标离云台太近";return false;}
        long frequency=radio.tuning.txHz();var band=RadioCatalog.band(frequency);
        if(!d.acceptsBand(band)||!RadioCatalog.BY_ID.get(radio.kind).allowed(frequency,radio.tuning.mode)){
            status="当前电台频率或模式与云台不匹配";return false;
        }
        if(mode==Mode.SKY){
            if(!RadioCatalog.hf(frequency)){status="天波需要 HF 架设及短波频率";return false;}
            var sky=RadioSky.hops(RadioServer.ionosphere(l),frequency/1e6,at(d),Vec3.atCenterOf(destination),RadioServer.radioSurface(l))
                .stream().min(java.util.Comparator.comparingDouble(RadioSky.Hop::loss)).orElse(null);
            if(sky==null){status="当前频率与电离层条件无可用天波路径";return false;}
            target=new Aim(direct.az(),Math.toDegrees(sky.txEl()));
        }else{
            if(!RadioCatalog.hf(frequency)){
                if(!l.hasChunkAt(destination)){status="地波目标区块未加载";return false;}
                if(RadioServer.occlusion(l,at(d),Vec3.atCenterOf(destination))>=12){status="地面目标的近地直达路径被遮挡";return false;}
            }
            double el=RadioCatalog.hf(frequency)?0:direct.el();if(el<RotatorGeometry.MIN||el>RotatorGeometry.MAX){status="目标超出机械俯仰行程";return false;}
            target=new Aim(direct.az(),el);
        }
        if(actual.equals(target))status="已对准目标";
        return true;
    }
    static List<Device> connected(ServerLevel l,Device station,ServerPlayer p){
        if(station==null||station.kind.equals("repeater"))return List.of();
        return station.controlNeighborsThroughSwitch(l).stream().filter(x->x!=null&&x.rotator!=null&&x.access(p)).distinct().toList();
    }
    static boolean command(ServerPlayer p,RadioServer.Endpoint endpoint,Packets.Control c){
        if(!c.op().startsWith("rot_"))return false;
        if(endpoint==null||endpoint.device()==null||endpoint.session().origin!=RadioServer.Origin.BLOCK||!p.level().mayInteract(p,endpoint.device().getBlockPos()))return true;
        var radio=endpoint.device();var l=p.level();var s=endpoint.session();
        // When the panel is opened on a rotator device itself, its coax neighbours are radios/switches —
        // the neighbour lookup found no rotators and silently dropped every rot_* command issued from
        // the antenna's own panel (while fixed-aim commands act on the viewed device and always worked).
        var list=new ArrayList<>(connected(l,radio,p));
        if(radio!=null&&radio.rotator!=null&&!list.contains(radio))list.add(radio);
        if(c.op().equals("rot_choose")){
            if(list.stream().anyMatch(d->d.serial.toString().equals(c.arg())))s.rotator=c.arg();return true;
        }
        if(c.op().equals("rot_browse")){
            try{int id=Integer.parseInt(c.arg());if(SatelliteService.CATALOG.stream().anyMatch(v->v.id()==id))s.rotBrowse=id;}catch(NumberFormatException ignored){}return true;
        }
        Device d=list.stream().filter(x->x.serial.toString().equals(s.rotator)).findFirst().orElse(list.isEmpty()?null:list.getFirst());
        if(d==null||!l.mayInteract(p,d.getBlockPos()))return true;var r=d.rotator;
        if(c.op().equals("rot_stop")){r.stop("已停止");d.setChanged();return true;}
        if(c.op().equals("rot_polar")){
            if(YagiDesign.isKind(d.kind)){d.polarMode=(d.polarMode+1)%4;d.setChanged();d.sync();r.status="极化："+YagiDesign.polarLabel(d.polarMode);}
            else r.status="该云台八木不支持极化切换（新款长梁/阵列八木支持）";
            return true;
        }
        if(c.op().equals("rot_moon")){r.startMoon(p,l,d.getBlockPos(),d.antennaHz);d.setChanged();return true;}
        if(c.op().equals("rot_moon_preaim")){r.moonPreaim=!r.moonPreaim;r.status=r.moonPreaim?"预指月出已开启":"预指月出已关闭";d.setChanged();d.sync();return true;}
        if(c.op().equals("rot_moon_offset")){
            if(c.arg().trim().equalsIgnoreCase("reset")){r.moonOffAz=0;r.moonOffEl=0;}
            else{String[] o=c.arg().trim().split("[ ,，]+");if(o.length==2){try{r.moonOffAz=Math.clamp(r.moonOffAz+Double.parseDouble(o[0]),-45,45);r.moonOffEl=Math.clamp(r.moonOffEl+Double.parseDouble(o[1]),-30,30);}catch(NumberFormatException ignored){}}}
            r.status=String.format(Locale.ROOT,"对月微调偏置：方位 %+.1f° 仰角 %+.1f°",r.moonOffAz,r.moonOffEl);d.setChanged();d.sync();return true;
        }
        if(!radio.available(l,1)||!d.enabled||d.burnt){r.status="电台无供电或云台不可用";return true;}
        try{
            var a=c.arg().trim().split("[ ,，]+",4);
            switch(c.op()){
                case "rot_manual"->{if(a.length!=2)throw new IllegalArgumentException();double az=Double.parseDouble(a[0]),el=Double.parseDouble(a[1]);
                    if(!Double.isFinite(az)||!Double.isFinite(el)||az<0||az>360||el<RotatorGeometry.MIN||el>RotatorGeometry.MAX)throw new IllegalArgumentException();r.stop("手动指向");r.target=new Aim(RotatorGeometry.wrap(az),el);}
                case "rot_ground","rot_sky"->{if(a.length!=3)throw new IllegalArgumentException();var pos=new BlockPos(Integer.parseInt(a[0]),Integer.parseInt(a[1]),Integer.parseInt(a[2]));
                    if(!l.isInWorldBounds(pos)||!l.getWorldBorder().isWithinBounds(pos)||pos.getY()<l.getMinY()||pos.getY()>=l.getMaxY())throw new IllegalArgumentException();
                    r.stop("计算指向");r.mode=c.op().equals("rot_sky")?Mode.SKY:Mode.GROUND;r.destination=pos;r.pathAvailable=r.findTarget(l,d,radio);}
                case "rot_track"->{int id=s.rotBrowse==0?SatelliteService.CATALOG.getFirst().id():s.rotBrowse;var v=SatelliteService.look(id,SatelliteService.utc());
                    if(d.antennaHz<=0||RotatorGeometry.hf(d.antennaHz)){r.status="请使用 U/V 架设的云台";return true;}
                    if(v==null||!above(v.el())){r.status=v==null?"轨道资料缺失或过期":"卫星尚未升出地平线";return true;}
                    r.stop("开始跟踪");r.mode=Mode.SATELLITE;r.satellite=id;r.target=new Aim(v.az(),v.el());}
                default->{return true;}
            }
            r.operator=p.getUUID();d.setChanged();
        }catch(IllegalArgumentException ex){r.status="输入无效：请检查坐标或角度范围";}
        return true;
    }
    static void panel(ServerPlayer p,Device radio,RadioServer.Session s,Map<String,Object> out){
        if(radio==null||s.origin!=RadioServer.Origin.BLOCK||radio.kind.equals("repeater"))return;
        out.put("rotTab",true);
        var list=connected(p.level(),radio,p);out.put("rotList",list.stream().map(d->d.serial.toString()).toList());
        if(list.isEmpty())return;
        Device d=list.stream().filter(x->x.serial.toString().equals(s.rotator)).findFirst().orElse(list.getFirst());s.rotator=d.serial.toString();var r=d.rotator;
        boolean rfConducted=radio.rfNeighborsThroughSwitch(p.level()).contains(d);
        String baseStatus=d.burnt?"已烧毁":!d.enabled?"已关闭":!radio.available(p.level(),1)?"电台无供电":r.status;
        String statusText=baseStatus+((r.mode==Mode.SATELLITE||r.mode==Mode.MOON||r.mode==Mode.SKY||r.mode==Mode.GROUND)&&!rfConducted&&d.enabled&&!d.burnt?"（开关未导通射频）":"");
        out.put("rotRfConducted",rfConducted);out.put("rotId",s.rotator);out.put("rotPos",d.getBlockPos().toShortString());out.put("rotMode",r.mode.name());out.put("rotStatus",statusText);out.put("rotBand",RotatorGeometry.hf(d.antennaHz)?"HF  "+d.band:AntennaPlacement.groupLabel(AntennaPlacement.band(d.band)));out.put("rotAz",r.actual.az());out.put("rotEl",r.actual.el());out.put("rotWantAz",r.target.az());out.put("rotWantEl",r.target.el());out.put("rotActive",r.satellite);
        out.put("moonPreaim",r.moonPreaim);out.put("moonOffAz",r.moonOffAz);out.put("moonOffEl",r.moonOffEl);
        out.put("rotPolarSwitchable",YagiDesign.isKind(d.kind));out.put("rotPolarLabel",YagiDesign.polarLabel(d.polarMode));out.put("rotPolarMode",d.polarMode);
        if(r.destination!=null)out.put("rotDestination",r.destination.toShortString());
        if(RotatorGeometry.hf(d.antennaHz)&&(r.mode==Mode.MANUAL||r.mode==Mode.SKY)){
            var landing=RadioSky.landing(RadioServer.ionosphere(p.level()),radio.tuning.txHz()/1e6,at(d),axis(r.actual));
            double range=landing==null?-1:landing.distance();
            if(range>=0){var dir=axis(new Aim(r.actual.az(),0));var at=at(d);out.put("rotLanding",String.format(Locale.ROOT,"估算落区 X %.0f / Z %.0f  跳距 %.0f 格",at.x+dir.x*range/RadioCatalog.distanceScale,at.z+dir.z*range/RadioCatalog.distanceScale,range/RadioCatalog.distanceScale));}
            else out.put("rotLanding","当前频率与实际仰角无可用天波落区");
        }
        var sat=SatelliteService.CATALOG.stream().filter(v->v.id()==s.rotBrowse).findFirst().orElse(SatelliteService.CATALOG.getFirst());
        out.put("rotSat",sat.id());out.put("rotSatName",sat.name());out.put("rotSats",SatelliteService.CATALOG.stream().map(v->Integer.toString(v.id())).toList());
        out.put("rotSatFreq",String.format(Locale.ROOT,"上行 %.3f / 下行 %.3f MHz  %s→%s",sat.up()/1e6,sat.down()/1e6,sat.txMode(),sat.rxMode()));
        long now=SatelliteService.utc();var look=SatelliteService.look(sat.id(),now);
        out.put("rotSatLook",look==null?"无新鲜轨道资料":String.format(Locale.ROOT,"卫星方位 %.1f°  仰角 %.1f°",look.az(),look.el()));
        out.put("rotPass",look==null?List.of():SatelliteService.passes.getOrDefault(sat.id(),List.of()).stream().filter(x->x.set()>now).limit(30).map(x->String.format(Locale.ROOT,"%s  峰值 %.1f°  %s",java.time.Instant.ofEpochSecond(x.rise()).toString().replace('T',' ').replace("Z"," UTC"),x.max(),x.rise()<=now?"正在过境":String.format(Locale.ROOT,"%d 分钟后升起",(x.rise()-now+59)/60))).toList());
    }
}
