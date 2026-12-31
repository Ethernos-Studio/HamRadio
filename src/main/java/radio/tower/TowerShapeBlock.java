package radio.tower;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class TowerShapeBlock extends Block {
   private final VoxelShape shape;

   public TowerShapeBlock(Properties properties, VoxelShape shape) {
      super(properties);
      this.shape = shape;
   }

   protected MapCodec<? extends Block> codec() {
      return BlockBehaviour.simpleCodec(properties -> new TowerShapeBlock(properties, this.shape));
   }

   protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return this.shape;
   }

   protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
      return this.shape;
   }
}
