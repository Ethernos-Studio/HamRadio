package radio.tower.rotator;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class TowerRotatorBlock extends BaseEntityBlock {
   private static final VoxelShape SHAPE = Shapes.or(Block.box(2.0, 0.0, 2.0, 14.0, 8.0, 14.0), Block.box(5.0, 8.0, 5.0, 11.0, 16.0, 11.0));

   public TowerRotatorBlock(Properties properties) {
      super(properties);
   }

   protected MapCodec<? extends BaseEntityBlock> codec() {
      return BlockBehaviour.simpleCodec(TowerRotatorBlock::new);
   }

   public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
      return new TowerRotatorBlockEntity(pos, state);
   }

   public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
      return level.isClientSide() ? null : createTickerHelper(type, TowerRotatorBlocks.ROTATOR_TYPE, TowerRotatorBlockEntity::serverTick);
   }

   protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return SHAPE;
   }

   protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return SHAPE;
   }

   public BlockState getStateForPlacement(BlockPlaceContext context) {
      return this.defaultBlockState();
   }

   public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity entity, ItemStack stack) {
      if (level instanceof ServerLevel && entity instanceof Player player && level.getBlockEntity(pos) instanceof TowerRotatorBlockEntity be) {
         be.setOwnerIfAbsent(player);
         be.refreshTower((ServerLevel)level, true);
         be.setChanged();
      }

      super.setPlacedBy(level, pos, state, entity, stack);
   }

   protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
      if (stack.getItem() instanceof TowerAntennaItem antenna && player instanceof ServerPlayer sp) {
         TowerRotatorBlockEntity be = level.getBlockEntity(pos) instanceof TowerRotatorBlockEntity found ? found : null;
         if (be == null) {
            return InteractionResult.PASS;
         } else if (!level.mayInteract(sp, pos)) {
            return InteractionResult.SUCCESS_SERVER;
         } else {
            String error = be.installAntenna(sp, stack, antenna.spec());
            if (!error.isEmpty()) {
               sp.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.error." + error));
            } else {
               sp.sendOverlayMessage(
                  Component.translatable(
                     "message.hamradio.tower_rotator.installed", new Object[]{Component.translatable("item.hamradio." + antenna.spec().id())}
                  )
               );
            }

            ServerLevel server = sp.level();
            be.syncAll(server);
            return InteractionResult.SUCCESS_SERVER;
         }
      } else {
         return (InteractionResult)(stack.getItem() instanceof TowerAntennaItem ? InteractionResult.SUCCESS : InteractionResult.TRY_WITH_EMPTY_HAND);
      }
   }

   protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
      if (player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()) {
         if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
            TowerRotatorBlockEntity be = server.getBlockEntity(pos) instanceof TowerRotatorBlockEntity found ? found : null;
            if (be == null) {
               return InteractionResult.PASS;
            } else if (be.access(sp) && server.mayInteract(sp, pos)) {
               if (player.isSecondaryUseActive()) {
                  String error = be.removeAntenna(sp);
                  if (!error.isEmpty()) {
                     sp.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.error." + error));
                  } else {
                     sp.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.unmounted"));
                  }

                  be.syncAll(server);
               } else {
                  be.refreshTower(server, true);
                  be.sendView(sp, true);
               }

               return InteractionResult.SUCCESS;
            } else {
               sp.sendOverlayMessage(Component.translatable("message.hamradio.tower_rotator.no_access"));
               return InteractionResult.SUCCESS;
            }
         } else {
            return InteractionResult.SUCCESS;
         }
      } else {
         return InteractionResult.PASS;
      }
   }
}
