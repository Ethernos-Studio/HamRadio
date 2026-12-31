package radio.tower;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;

public final class TowerLadderBlock extends LadderBlock {
   public TowerLadderBlock(Properties properties) {
      super(properties);
   }

   public MapCodec<LadderBlock> codec() {
      return LadderBlock.CODEC;
   }

   protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
      Direction outward = (Direction)state.getValue(FACING);
      BlockPos behind = pos.relative(outward.getOpposite());
      return TowerBlocks.isShaft(level.getBlockState(behind).getBlock()) || super.canSurvive(state, level, pos);
   }
}
