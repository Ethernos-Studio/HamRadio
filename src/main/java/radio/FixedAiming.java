package radio;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Position of a manually adjusted head on a fixed mast. Azimuth is clockwise from north. */
public final class FixedAiming {
    private FixedAiming() {}

    public static boolean supports(String type) {
        return AntennaGeometry.TYPES.contains(type)
            && !RotatorGeometry.isRotatorFamily(type) && !type.equals("portable_hf");
    }

    static RotatorGeometry.Aim legacy(Direction facing) {
        return new RotatorGeometry.Aim(switch (facing) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        },0);
    }

    public static double pivot(String type,long hz) { return AntennaGeometry.height(type,hz); }

    public static double height(String kind,long hz,RotatorGeometry.Aim aim){
        double base=pivot(kind,hz), below=0;
        if(kind.equals("portable_hf"))return base+portableExtension(hz);
        for(var rod:AntennaGeometry.elements(kind,hz)){
            below=Math.max(below,base-Math.min(transform(rod.a(),base,aim).y(),transform(rod.b(),base,aim).y())+rod.width()/2);
        }
        if(kind.equals("microwave_dish"))below=dishExtent(hz,aim);
        if(kind.equals("uv_antenna")){
            for(var rod:uvEnvelope()){
                below=Math.max(below,base-Math.min(transform(rod.a(),base,aim).y(),transform(rod.b(),base,aim).y())+rod.width()/2);
            }
        }
        return Math.max(base,Math.ceil(below+1));
    }

    public static double portableExtension(long hz){
        return Math.clamp(AntennaGeometry.quarterWave(hz)*.05,0,2);
    }

    static java.util.List<AntennaGeometry.Rod> uvEnvelope(){
        var feed=new AntennaGeometry.Point(0,3,0);
        var rods=new java.util.ArrayList<AntennaGeometry.Rod>();
        rods.add(new AntennaGeometry.Rod(feed,new AntennaGeometry.Point(0,AntennaGeometry.UV_HEIGHT,0),.30,"alloy"));
        for(int side=0;side<4;side++)rods.add(new AntennaGeometry.Rod(feed,new AntennaGeometry.Point(.245,3.0-.141,0).turn(side),.037,"alloy"));
        return rods;
    }

    static double dishExtent(long hz,RotatorGeometry.Aim aim){
        double radians=Math.toRadians(aim.el());
        return AntennaGeometry.dishDiameter(hz)*(.51*Math.abs(Math.cos(radians))+.55*Math.abs(Math.sin(radians)));
    }

    public static AntennaGeometry.Point localFeed(String kind,long hz){
        if(YagiDesign.isKind(kind))return YagiDesign.localFeed(kind,hz);
        if(kind.equals("microwave_dish"))return new AntennaGeometry.Point(0,3,-AntennaGeometry.dishDiameter(hz)*.49);
        if(kind.equals("portable_hf"))return new AntennaGeometry.Point(0,.21,0);
        return new AntennaGeometry.Point(0,pivot(kind,hz),0);
    }

    static Vec3 feed(Device device,long hz){
        var aim=device.fixedAim();
        double lift=height(device.kind,hz,aim)-pivot(device.kind,hz);
        var point=transform(localFeed(device.kind,hz),pivot(device.kind,hz),aim);
        return Vec3.atBottomCenterOf(device.getBlockPos()).add(point.x(),point.y()+(device.kind.equals("portable_hf")?0:lift),point.z());
    }

    static RotatorGeometry.Aim angles(double az,double el) {
        if (!Double.isFinite(az) || !Double.isFinite(el) || el < -90 || el > 90) return null;
        return new RotatorGeometry.Aim(RotatorGeometry.wrap(az),el);
    }

    static RotatorGeometry.Aim target(Vec3 origin,Vec3 destination,double fallback) {
        Vec3 delta=destination.subtract(origin);
        if (delta.lengthSqr()<1e-8) return null;
        return RotatorGeometry.toward(delta.x,delta.y,delta.z,fallback);
    }

    static boolean control(ServerPlayer player,Device device,Packets.Control command) {
        String op=command.op();
        if (!op.equals("fixed_angles") && !op.equals("fixed_target") && !op.equals("fixed_moon") && !op.equals("fixed_nudge")) return false;
        if (device==null || !supports(device.kind) || !device.access(player) || device.burnt) return true;
        var antennaBand=AntennaPlacement.band(device.band);
        if (antennaBand==null || !device.canRetune(antennaBand)) return true;
        long hz=RadioCatalog.geometryHz(device.kind,antennaBand,false);
        RotatorGeometry.Aim next=null;
        String[] fields=command.arg().strip().split("\\s+");
        try {
            if (op.equals("fixed_moon")) {
                var ms=EmeLink.moonState(player.level(),device.getBlockPos());
                if(ms==null){AntennaPlacement.red(player,"月面指向仅支持主世界。");return true;}
                if(ms.el()<0){AntennaPlacement.red(player,String.format(java.util.Locale.ROOT,"月亮在地平线下（仰角 %.1f°），等月升后再对月。",ms.el()));return true;}
                next=angles(ms.az(),Math.clamp(ms.el(),-90,90));
            } else if (op.equals("fixed_nudge") && fields.length==2) {
                var cur=device.fixedAim();
                next=angles(cur.az()+Double.parseDouble(fields[0]),Math.clamp(cur.el()+Double.parseDouble(fields[1]),-89.0,90.0));
            } else if (op.equals("fixed_angles") && fields.length==2) {
                next=angles(Double.parseDouble(fields[0]),Double.parseDouble(fields[1]));
            } else if (op.equals("fixed_target") && fields.length==3) {
                double x=Double.parseDouble(fields[0]), y=Double.parseDouble(fields[1]), z=Double.parseDouble(fields[2]);
                if (Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z)
                    &&Math.abs(x)<=30_000_000&&Math.abs(z)<=30_000_000&&Math.abs(y)<=4096) {
                    var root=Vec3.atBottomCenterOf(device.getBlockPos());
                    var destination=new Vec3(x,y,z);
                    var pose=device.fixedAim();
                    for(int iteration=0;iteration<8;iteration++){
                        var center=root.add(0,height(device.kind,hz,pose),0);
                        next=target(center,destination,pose.az());
                        if(next==null||height(device.kind,hz,next)==height(device.kind,hz,pose))break;
                        pose=next;
                    }
                }
            }
        } catch (NumberFormatException ignored) { }
        if (next==null) {
            AntennaPlacement.red(player,"请输入 方位 仰角（−90° 至 90°）或 X Y Z，目标不能与馈点重合。");
            return true;
        }
        var cells=clearance(device.kind,hz,next);
        BlockPos stop=obstruction(device,player.level(),cells,player);
        if (stop!=null) AntennaPlacement.red(player,"需要净空且区块已加载："+stop.toShortString());
        else {
            device.setFixedAim(next,hz,cells);
            device.refreshAntenna(true);
            if(op.equals("fixed_moon"))Device.message(player,String.format(java.util.Locale.ROOT,"已对准月球：方位 %.1f°  仰角 %.1f°",next.az(),next.el()));
            else if(op.equals("fixed_nudge"))Device.message(player,String.format(java.util.Locale.ROOT,"已微调：方位 %.1f°  仰角 %.1f°",next.az(),next.el()));
        }
        return true;
    }

    static BlockPos obstruction(Device device,ServerLevel level,Set<AntennaGeometry.Cell> cells,ServerPlayer actor) {
        var block=(DeviceBlock)device.getBlockState().getBlock();
        var root=device.getBlockPos();
        var first=AntennaGeometry.blocked(cells,cell->{
            var pos=AntennaPlacement.pos(root,cell);
            return AntennaPlacement.solid(level,pos,root,block)||AntennaPlacement.disallowed(level,actor,pos);
        });
        return first==null?null:AntennaPlacement.pos(root,first);
    }

    private static AntennaGeometry.Point transform(AntennaGeometry.Point point,double pivot,RotatorGeometry.Aim aim) {
        var p=aim.transform(new AntennaGeometry.Point(point.x(),point.y()-pivot,point.z()));
        return new AntennaGeometry.Point(p.x(),p.y()+pivot,p.z());
    }

    static Set<AntennaGeometry.Cell> clearance(String kind,long hz,RotatorGeometry.Aim aim) {
        var cells=new LinkedHashSet<AntennaGeometry.Cell>();
        double pivot=pivot(kind,hz), h=height(kind,hz,aim);
        double lift=h-pivot;
        for(int y=0;y<=Math.floor(h+(kind.equals("portable_hf")?0:.08));y++)cells.add(new AntennaGeometry.Cell(0,y,0));
        for(var rod:AntennaGeometry.elements(kind,hz)) {
            RotatorGeometry.thinCells(cells,raised(rod.a(),pivot,aim,lift),raised(rod.b(),pivot,aim,lift),rod.width()/2);
        }
        if(kind.equals("microwave_dish")){
            double diameter=AntennaGeometry.dishDiameter(hz),r=diameter/2;
            for(int i=-10;i<=10;i++)for(int j=-10;j<=10;j++)if(i*i+j*j<=100){
                var a=raised(new AntennaGeometry.Point(i*r/10,pivot+j*r/10,-diameter*.55),pivot,aim,lift);
                var b=raised(new AntennaGeometry.Point(i*r/10,pivot+j*r/10,diameter*.24),pivot,aim,lift);
                RotatorGeometry.thinCells(cells,a,b,diameter*.043);
            }
        }else if(kind.equals("uv_antenna")){
            for(var rod:uvEnvelope())RotatorGeometry.thinCells(cells,raised(rod.a(),pivot,aim,lift),raised(rod.b(),pivot,aim,lift),rod.width()/2);
        }
        return Collections.unmodifiableSet(cells);
    }

    static AntennaGeometry.Point raised(AntennaGeometry.Point original,double pivot,RotatorGeometry.Aim aim,double lift){
        var v=transform(original,pivot,aim);
        return new AntennaGeometry.Point(v.x(),v.y()+lift,v.z());
    }

    static double highest(String kind,long hz,RotatorGeometry.Aim aim) {
        double pivot=pivot(kind,hz), height=pivot;
        for(var rod:AntennaGeometry.elements(kind,hz)) {
            height=Math.max(height,Math.max(transform(rod.a(),pivot,aim).y(),transform(rod.b(),pivot,aim).y())+rod.width()/2);
        }
        if(kind.equals("microwave_dish"))return height(kind,hz,aim)+dishExtent(hz,aim);
        if(kind.equals("uv_antenna"))for(var rod:uvEnvelope())height=Math.max(height,transform(rod.b(),pivot,aim).y()+rod.width()/2);
        return height+height(kind,hz,aim)-pivot;
    }
}
