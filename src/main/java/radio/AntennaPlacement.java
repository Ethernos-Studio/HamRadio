package radio;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.*;
import java.util.*;
import radio.RadioCatalog.Band;

final class AntennaPlacement {
    static final Map<UUID,Draft> DRAFTS=new HashMap<>();
    record Draft(String dimension,String kind,BlockPos pos,Direction face,InteractionHand hand,Band band,long until){}
    record Shape(String kind,int turn,Band band,boolean maximum){}
    private static final Map<Shape,Set<AntennaGeometry.Cell>> CACHE=new HashMap<>();
    static int turns(Direction f){return switch(f){case EAST->1;case SOUTH->2;case WEST->3;default->0;};}
    static Band band(String name){return RadioCatalog.resonant(name);}
    static Band fallback(String kind){return RadioCatalog.bands.stream().filter(b->RadioCatalog.compatibleAntenna(kind,b)).min(Comparator.comparingLong(b->Math.abs(b.home()-preferred(kind)))).orElse(null);}
    private static long preferred(String k){if(YagiDesign.isKind(k))return 145500000L;return k.equals("microwave_dish")?1763500000L:(k.equals("uv_antenna")||k.equals(RotatorGeometry.KIND))?145500000L:k.equals("inverted_v_160")?1900000L:14200000L;}
    static List<Band> setups(String kind){
        var groups=new LinkedHashMap<String,Band>();var first=fallback(kind);if(first!=null)groups.put(RadioCatalog.antennaGroup(first),first);
        for(Band b:RadioCatalog.bands)if(RadioCatalog.compatibleAntenna(kind,b))groups.putIfAbsent(RadioCatalog.antennaGroup(b),b);
        return List.copyOf(groups.values());
    }
    static String groupLabel(Band b){return switch(RadioCatalog.antennaGroup(b)){case "UV"->"U/V（2 m / 70 cm）";case "microwave"->"微波";default->RadioCatalog.antennaGroup(b);};}
    static Set<AntennaGeometry.Cell> footprint(String kind,Direction facing,Band tuned,boolean maximum){
        int turn=turns(facing);return CACHE.computeIfAbsent(new Shape(kind,turn,tuned,maximum),AntennaPlacement::buildFootprint);
    }
    private static Set<AntennaGeometry.Cell> buildFootprint(Shape key){
        String kind=key.kind;int turn=key.turn;boolean maximum=key.maximum;Band tuned=key.band;
        var cells=new LinkedHashSet<AntennaGeometry.Cell>();
        if(maximum){
            for(Band b:RadioCatalog.bands)if(RadioCatalog.sameDeployment(kind,tuned,b)){cells.addAll(AntennaGeometry.footprint(kind,RadioCatalog.geometryHz(kind,b,true),turn));cells.addAll(AntennaGeometry.footprint(kind,RadioCatalog.geometryHz(kind,b,false),turn));}
        }else if(tuned!=null)cells.addAll(AntennaGeometry.footprint(kind,RadioCatalog.geometryHz(kind,tuned,false),turn));
        return Collections.unmodifiableSet(cells);
    }
    static BlockPos pos(BlockPos root,AntennaGeometry.Cell a){return root.offset(a.x(),a.y(),a.z());}
    static boolean disallowed(ServerLevel l,ServerPlayer p,BlockPos q){return p!=null&&!l.mayInteract(p,q);}
    static boolean solid(ServerLevel l,BlockPos p,BlockPos own,DeviceBlock block){
        if(!l.isInWorldBounds(p)||!l.hasChunkAt(p)||!l.getWorldBorder().isWithinBounds(p))return true;
        BlockState state=l.getBlockState(p);
        return !(state.isAir()||own!=null&&state.is(block)&&block.root(state,p).equals(own));
    }
    static BlockPos first(ServerLevel l,DeviceBlock block,BlockPos root,Direction facing,Band tuned,boolean maximum,ServerPlayer player,boolean existing){
        var hit=AntennaGeometry.blocked(footprint(block.kind,facing,tuned,maximum),c->{BlockPos at=pos(root,c);return solid(l,at,existing?root:null,block)||disallowed(l,player,at);});
        return hit==null?null:pos(root,hit);
    }
    static void cancel(ServerPlayer player){if(DRAFTS.remove(player.getUUID())!=null&&ServerPlayNetworking.canSend(player,Packets.Placement.TYPE))ServerPlayNetworking.send(player,new Packets.Placement(false,new long[0],new long[0]));}
    static boolean pending(ServerPlayer p,DeviceBlock block,InteractionHand hand){Draft d=DRAFTS.get(p.getUUID());return d!=null&&d.kind.equals(block.kind)&&d.hand==hand&&d.dimension.equals(p.level().dimension().identifier().toString())&&d.until>=p.level().getGameTime();}
    static void begin(ServerPlayer p,DeviceBlock block,BlockPos where,Direction f,InteractionHand hand){
        var b=fallback(block.kind);if(b==null){red(p,"服务器未启用此天线可用的波段。");return;}
        var draft=new Draft(p.level().dimension().identifier().toString(),block.kind,where.immutable(),f,hand,b,p.level().getGameTime()+20*60);
        DRAFTS.put(p.getUUID(),draft);show(p,draft,block);p.sendOverlayMessage(Component.literal(groupLabel(b)+"  右键确认  潜行右键选架设组  左键取消"));
    }
    static void show(ServerPlayer p,Draft d,DeviceBlock b){
        if(!ServerPlayNetworking.canSend(p,Packets.Placement.TYPE))return;
        var free=new ArrayList<Long>();var bad=new ArrayList<Long>();
        for(var c:footprint(b.kind,d.face,d.band,true)){
            BlockPos q=pos(d.pos,c);(solid(p.level(),q,null,b)||disallowed(p.level(),p,q)?bad:free).add(q.asLong());
        }
        ServerPlayNetworking.send(p,new Packets.Placement(true,free.stream().mapToLong(Long::longValue).toArray(),bad.stream().mapToLong(Long::longValue).toArray()));
    }
    static void confirm(ServerPlayer p,DeviceBlock b,InteractionHand hand){
        if(!pending(p,b,hand)||p.isSpectator())return;
        Draft d=DRAFTS.get(p.getUUID());ServerLevel l=p.level();ItemStack stack=p.getItemInHand(hand);
        double reach=p.blockInteractionRange()+1.0;
        if(p.getEyePosition().distanceToSqr(Vec3.atCenterOf(d.pos))>reach*reach){cancel(p);red(p,"离预览位置太远，请重新选择。");return;}
        if(fallback(b.kind)==null){cancel(p);red(p,"服务器未启用此天线可用的波段。");return;}
        BlockPos blocked=first(l,b,d.pos,d.face,d.band,true,p,false);
        var state=b.defaultBlockState().setValue(DeviceBlock.FACING,d.face);
        BlockPos occupied=null;
        for(int n=0;n<=b.parts();n++){BlockPos section=d.pos.above(n);if(!l.isUnobstructed(state,section,net.minecraft.world.phys.shapes.CollisionContext.empty())) {occupied=section;break;}}
        if(blocked!=null||occupied!=null){show(p,d,b);red(p,"天线无法放置，检查 "+(blocked==null?occupied:blocked).toShortString());return;}
        if(!l.setBlock(d.pos,state,Block.UPDATE_ALL)){red(p,"天线无法放置。");return;}
        var device=Device.at(l,d.pos);if(device!=null){device.band=d.band.name();if(device.rotator!=null)device.rotator.park(turns(d.face)*90); }
        b.setPlacedBy(l,d.pos,state,p,stack);
        if(!p.hasInfiniteMaterials())stack.shrink(1);
        cancel(p);
    }
    static void finishOrCycle(ServerPlayer p,DeviceBlock block,InteractionHand hand){
        if(!pending(p,block,hand))return;
        var d=DRAFTS.get(p.getUUID());var modes=setups(d.kind);
        if(!p.isShiftKeyDown()||modes.size()<2){confirm(p,block,hand);return;}
        int i=modes.indexOf(d.band);var band=modes.get((i+1)%modes.size());
        var next=new Draft(d.dimension,d.kind,d.pos,d.face,d.hand,band,d.until);DRAFTS.put(p.getUUID(),next);show(p,next,block);
        Device.message(p,groupLabel(band)+"  松开潜行后右键确认  左键取消");
    }
    static void tick(ServerPlayer p){
        Draft d=DRAFTS.get(p.getUUID());if(d==null)return;
        if(!d.dimension.equals(p.level().dimension().identifier().toString())||d.until<p.level().getGameTime()||p.isSpectator()||!(p.getItemInHand(d.hand).getItem() instanceof GearItems.DeviceItem i)||!i.block.kind.equals(d.kind)){cancel(p);return;}
        if(p.level().getGameTime()%10==0)show(p,d,i.block);
    }
    static void red(ServerPlayer p,String s){p.sendOverlayMessage(Component.literal(s).withStyle(ChatFormatting.RED));}
    static BlockPos roof(Level l,BlockPos p,Direction f,String kind){
        var columns=new LinkedHashMap<BlockPos,Integer>();
        if(kind.equals("solar_panel")){columns.put(p,1);columns.put(p.relative(f.getOpposite()),2);}
        else if(kind.equals("wind_turbine")){
            columns.put(p,5);Direction side=f.getClockWise();columns.put(p.relative(side),2);columns.put(p.relative(side.getOpposite()),2);
        }else return null;
        for(var e:columns.entrySet()){
            BlockPos q=e.getKey();int y=q.getY()+e.getValue();
            if(!l.dimensionType().hasSkyLight()||!l.hasChunkAt(q)||y>=l.getMaxY())return q.atY(y);
            int h=l.getHeight(Heightmap.Types.WORLD_SURFACE,q.getX(),q.getZ());if(h>y)return q.atY(h-1);
        }
        return null;
    }
}
