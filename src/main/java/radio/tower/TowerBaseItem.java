package radio.tower;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class TowerBaseItem extends BlockItem {
   private final TowerProfile profile;

   public TowerBaseItem(Block block, Properties properties, TowerProfile profile) {
      super(block, properties);
      this.profile = profile;
   }

   protected BlockState getPlacementState(BlockPlaceContext context) {
      BlockState state = super.getPlacementState(context);
      return state == null ? null : (BlockState)state.setValue(TowerBaseBlock.PROFILE, this.profile);
   }
}
