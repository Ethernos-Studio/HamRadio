package radio.tower;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import radio.tower.rotator.TowerRotatorBlock;

public final class TowerBaseBlock extends Block {
   public static final EnumProperty<TowerProfile> PROFILE = TowerProfile.PROPERTY;
   private static final VoxelShape SHAPE = TowerShapes.base();

   public TowerBaseBlock(Properties properties) {
      super(properties);
      this.registerDefaultState((BlockState)this.defaultBlockState().setValue(PROFILE, TowerProfile.SMALL));
   }

   protected MapCodec<? extends Block> codec() {
      return BlockBehaviour.simpleCodec(TowerBaseBlock::new);
   }

   protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
      builder.add(new Property[]{PROFILE});
   }

   protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return SHAPE;
   }

   protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return SHAPE;
   }

   protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
      BlockPos below = pos.below();
      return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
   }

   protected List<ItemStack> getDrops(BlockState state, net.minecraft.world.level.storage.loot.LootParams.Builder params) {
      return List.of(new ItemStack(TowerBlocks.baseKit((TowerProfile)state.getValue(PROFILE))));
   }

   protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
      boolean emptyHands = player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
      boolean pickaxeDismantle = player.getMainHandItem().is(holder -> holder.is(ItemTags.PICKAXES)) && !player.isSecondaryUseActive();
      if (!emptyHands && !pickaxeDismantle) {
         return InteractionResult.PASS;
      } else if (!(level instanceof ServerLevel)) {
         return InteractionResult.SUCCESS;
      } else if (!player.isSecondaryUseActive() && !pickaxeDismantle) {
         TowerReport report = TowerStructure.check(level, pos);
         player.sendSystemMessage(Component.literal("[HamRadio Tower] " + report.summary()));
         return InteractionResult.SUCCESS;
      } else {
         this.dismantleTop(level, pos, player);
         return InteractionResult.SUCCESS;
      }
   }

   private void dismantleTop(Level level, BlockPos basePos, Player player) {
      BlockPos cursor = basePos.above();

      int sections;
      for (sections = 0; sections < 128 && level.getBlockState(cursor).is(TowerBlocks.SECTION); cursor = cursor.above()) {
         sections++;
      }

      BlockState afterSections = level.getBlockState(cursor);
      BlockState aboveSections = level.getBlockState(cursor.above());
      BlockPos target = null;
      if (afterSections.is(TowerBlocks.TOP) && aboveSections.is(TowerBlocks.PLATFORM)) {
         target = cursor.above();
      } else if (afterSections.is(TowerBlocks.TOP)) {
         target = cursor;
      } else if (afterSections.is(TowerBlocks.PLATFORM)) {
         target = cursor;
      } else if (sections > 0) {
         target = cursor.below();
      }

      if (target == null) {
         player.sendSystemMessage(Component.literal("[HamRadio Tower] Nothing removable above the base; mine the base/support directly."));
      } else {
         BlockState old = level.getBlockState(target);
         if (old.is(TowerBlocks.PLATFORM) && level.getBlockState(target.above()).getBlock() instanceof TowerRotatorBlock) {
            player.sendSystemMessage(Component.literal("[HamRadio Tower] Remove the rotator/antenna equipment above the platform first."));
         } else {
            Item item = TowerBlocks.itemFor(old.getBlock());
            if (item == null) {
               player.sendSystemMessage(Component.literal("[HamRadio Tower] Cannot dismantle this block safely."));
            } else {
               level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
               Block.popResource(level, target, new ItemStack(item));
               player.sendSystemMessage(Component.literal("[HamRadio Tower] Dismantled " + target.toShortString() + "."));
            }
         }
      }
   }
}
