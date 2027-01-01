package radio;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

final class DeviceBlock extends BaseEntityBlock {
    static final EnumProperty<Direction> FACING=BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty PART=IntegerProperty.create("part",0,4);
    static final BooleanProperty BURNT=BooleanProperty.create("burnt");
    final String kind;
    DeviceBlock(String kind,Properties props){super(props);this.kind=kind;registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH).setValue(PART,0).setValue(BURNT,false));}
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return HamRadio.codec(kind);}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING,PART,BURNT);}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState s){return new Device(pos,s);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState s,BlockEntityType<T> type){return level.isClientSide()?null:createTickerHelper(type,HamRadio.DEVICE,Device::tick);}
    int parts(){if(AntennaGeometry.TYPES.contains(kind))return kind.equals("portable_hf")?0:2;return kind.equals("wind_turbine")?4:kind.equals("solar_panel")?2:0;}
    BlockPos part(BlockPos p,Direction f,int i){return kind.equals("solar_panel")?p.relative(f.getOpposite()).above(i-1):p.above(i);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext c){
        Direction f=c.getHorizontalDirection().getOpposite();BlockPos root=c.getClickedPos();Level l=c.getLevel();
        for(int i=1;i<=parts();i++){
            BlockPos p=part(root,f,i);
            if(!l.isInWorldBounds(p)||!l.hasChunkAt(p)||!l.getBlockState(p).isAir()||c.getPlayer()!=null&&!l.mayInteract(c.getPlayer(),p))return null;
        }
        return defaultBlockState().setValue(FACING,f);
    }
    @Override public void setPlacedBy(Level l,BlockPos p,BlockState s,LivingEntity who,ItemStack item){
        if(l instanceof ServerLevel level){
            Device e=Device.at(level,p); if(e!=null){if(who instanceof Player pl)e.owner=pl.getUUID();var m=RadioCatalog.BY_ID.get(kind);if(m!=null)e.tuning=Tuning.read(GearItems.data(item),m);if(e.antenna())e.refreshAntenna(true);e.setChanged();}
            if(!AntennaGeometry.TYPES.contains(kind))for(int i=1;i<=parts();i++){BlockPos q=part(p,s.getValue(FACING),i);level.setBlock(q,s.setValue(PART,i),Block.UPDATE_ALL);}
        }
    }
    @Override protected VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){
        int part=s.getValue(PART);
        return switch(kind){
            case "wind_turbine"->part==0?Block.box(0,0,0,16,4,16):part==3?Block.box(4,0,3,12,14,13):part==4?Block.box(7,0,2,9,16,6):Block.box(6,0,6,10,16,10);
            case "solar_panel"->part==2?Block.box(1,0,1,15,8,15):part==1?Block.box(0,0,0,16,16,16):Block.box(0,0,0,16,12,16);
            case "portable_hf"->Block.box(4,0,4,12,16,12);
            case "handheld_dock"->Block.box(1,0,2,15,5,14);
            case "coax_selector"->Block.box(1,0,2,15,10,14);
            case "battery"->Block.box(1,0,2,15,15.5,14);
            default -> RadioCatalog.BY_ID.containsKey(kind)?Block.box(0,0,0,16,8,16):Block.box(6,0,6,10,16,10);
        };
    }
    @Override protected VoxelShape getCollisionShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return kind.equals("wind_turbine")&&s.getValue(PART)==4?Shapes.empty():getShape(s,l,p,c);}
    static BlockPos root(Level l,BlockPos p){BlockState s=l.getBlockState(p);return s.getBlock() instanceof DeviceBlock b?b.root(s,p):p;}
    BlockPos root(BlockState s, BlockPos p){int i=s.getValue(PART);return i==0?p:kind.equals("solar_panel")?p.relative(s.getValue(FACING)).below(i-1):p.below(i);}
    boolean isPart(ServerLevel l,BlockPos p,Direction f,int i){BlockState s=l.getBlockState(p);return s.is(this)&&s.getValue(FACING)==f&&s.getValue(PART)==i;}
    @Override protected void affectNeighborsAfterRemoval(BlockState s,ServerLevel l,BlockPos p,boolean moved){
        super.affectNeighborsAfterRemoval(s,l,p,moved);
        int i=s.getValue(PART);Direction f=s.getValue(FACING);
        if(i==0){for(int n=1;n<=parts();n++){BlockPos q=part(p,f,n);if(l.hasChunkAt(q)&&isPart(l,q,f,n))l.removeBlock(q,false);}}
        else{BlockPos q=root(s,p);if(l.hasChunkAt(q)&&isPart(l,q,f,0))l.destroyBlock(q,true,null,512);}
    }
    @Override public BlockState playerWillDestroy(Level l,BlockPos p,BlockState s,Player player){
        if(player.hasInfiniteMaterials() && l instanceof ServerLevel sl && s.getValue(PART)>0){BlockPos r=root(s,p);if(sl.hasChunkAt(r)&&isPart(sl,r,s.getValue(FACING),0))sl.removeBlock(r,false);}
        return super.playerWillDestroy(l,p,s,player);
    }
    @Override protected InteractionResult useItemOn(ItemStack item,BlockState s,Level l,BlockPos p,Player player,InteractionHand h,BlockHitResult r){
        if(player.isShiftKeyDown()&&item.is(Items.IRON_INGOT)&&l.getBlockEntity(root(l,p)) instanceof Device dev&&dev.burnt){
            if(player instanceof ServerPlayer sp&&dev.access(sp)&&sp.level().mayInteract(sp,dev.getBlockPos())){dev.repair();if(!sp.hasInfiniteMaterials())item.shrink(1);Device.message(sp,"设备完全修复，原接线保留。");}
            return InteractionResult.SUCCESS;
        }
        if(l.getBlockEntity(root(l,p)) instanceof Device dev&&dev.burnt){if(player instanceof ServerPlayer sp)AntennaPlacement.red(sp,"设备已烧毁；潜行持铁锭右键修复。");return InteractionResult.SUCCESS;}
        if(item.getItem() instanceof GearItems.Reel || item.getItem() instanceof GearItems.Tuner || item.getItem() instanceof GearItems.Analyzer || item.getItem() instanceof GearItems.Vna || item.getItem() instanceof GearItems.DeviceItem di && AntennaGeometry.TYPES.contains(di.block.kind) || item.getItem() instanceof BlockItem&&player.isShiftKeyDown()) return InteractionResult.PASS;
        if(kind.equals("handheld_dock")&&item.getItem() instanceof GearItems.Handheld){
            if(player instanceof ServerPlayer sp){Device d=Device.at(sp.level(),root(l,p));if(d!=null&&d.access(sp)&&d.docked.isEmpty()){d.docked=item.copyWithCount(1);item.shrink(1);d.sync();}else Device.message(sp,"基座已占用或不可操作。");}
            return InteractionResult.SUCCESS;
        }
        if(kind.equals("broadcast_station")&&item.get(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE)!=null){
            if(player instanceof ServerPlayer sp){Device d=Device.at(sp.level(),root(l,p));
                if(d!=null&&d.access(sp)){
                    if(!d.disc.isEmpty())Device.message(sp,"广播站已有唱片，请先在面板取出。");
                    else{d.disc=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).toString();item.shrink(1);d.sync();Device.message(sp,"唱片已放入广播站。");}
                }else Device.message(sp,"无法操作这个端点。");}
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.TRY_WITH_EMPTY_HAND;
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult r){
        if(player instanceof ServerPlayer sp){Device d=Device.at(sp.level(),root(l,p));if(d!=null&&d.access(sp)&&sp.level().mayInteract(sp,d.getBlockPos())){
            if(d.burnt){AntennaPlacement.red(sp,"设备已烧毁；潜行持铁锭右键修复。");return InteractionResult.SUCCESS;}
            if(kind.equals("solar_panel")&&sp.getMainHandItem().isEmpty()&&!sp.isShiftKeyDown()){d.clean();Device.message(sp,"太阳能板已清洁。");return InteractionResult.SUCCESS;}
            if(kind.equals("handheld_dock")&&player.isShiftKeyDown()&&!d.docked.isEmpty()){
                sp.getInventory().placeItemBackInInventory(d.docked);d.docked=ItemStack.EMPTY;d.sync();
            }else RadioServer.openBlock(sp,d);
        }else Device.message(sp,"无法操作这个端点。");}
        return InteractionResult.SUCCESS;
    }
}
