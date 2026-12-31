package radio.tower;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class TowerShapes {
   private TowerShapes() {
   }

   static VoxelShape section() {
      VoxelShape s = Shapes.empty();
      s = Shapes.or(s, Block.box(0.0, 0.0, 0.0, 2.0, 16.0, 2.0));
      s = Shapes.or(s, Block.box(14.0, 0.0, 0.0, 16.0, 16.0, 2.0));
      s = Shapes.or(s, Block.box(0.0, 0.0, 14.0, 2.0, 16.0, 16.0));
      s = Shapes.or(s, Block.box(14.0, 0.0, 14.0, 16.0, 16.0, 16.0));
      s = Shapes.or(s, Block.box(5.0, 0.0, 5.0, 11.0, 16.0, 11.0));
      s = Shapes.or(s, collar(0.0));
      return Shapes.or(s, collar(14.0));
   }

   static VoxelShape top() {
      VoxelShape s = section();
      return Shapes.or(s, Block.box(2.0, 13.0, 2.0, 14.0, 16.0, 14.0));
   }

   static VoxelShape base() {
      VoxelShape s = Shapes.empty();
      s = Shapes.or(s, Block.box(0.0, 0.0, 0.0, 16.0, 6.0, 16.0));
      s = Shapes.or(s, Block.box(0.0, 6.0, 0.0, 16.0, 8.0, 16.0));
      s = Shapes.or(s, Block.box(0.0, 8.0, 0.0, 2.0, 16.0, 2.0));
      s = Shapes.or(s, Block.box(14.0, 8.0, 0.0, 16.0, 16.0, 2.0));
      s = Shapes.or(s, Block.box(0.0, 8.0, 14.0, 2.0, 16.0, 16.0));
      s = Shapes.or(s, Block.box(14.0, 8.0, 14.0, 16.0, 16.0, 16.0));
      return Shapes.or(s, Block.box(5.0, 8.0, 5.0, 11.0, 16.0, 11.0));
   }

   static VoxelShape support() {
      VoxelShape s = Shapes.empty();
      s = Shapes.or(s, Block.box(1.0, 0.0, 1.0, 15.0, 3.0, 15.0));
      s = Shapes.or(s, Block.box(1.0, 3.0, 1.0, 4.0, 7.0, 4.0));
      s = Shapes.or(s, Block.box(12.0, 3.0, 1.0, 15.0, 7.0, 4.0));
      s = Shapes.or(s, Block.box(1.0, 3.0, 12.0, 4.0, 7.0, 15.0));
      s = Shapes.or(s, Block.box(12.0, 3.0, 12.0, 15.0, 7.0, 15.0));
      return Shapes.or(s, Block.box(5.0, 4.0, 5.0, 11.0, 16.0, 11.0));
   }

   private static VoxelShape collar(double y) {
      VoxelShape s = Shapes.empty();
      s = Shapes.or(s, Block.box(0.0, y, 0.0, 16.0, y + 2.0, 2.0));
      s = Shapes.or(s, Block.box(0.0, y, 14.0, 16.0, y + 2.0, 16.0));
      s = Shapes.or(s, Block.box(0.0, y, 2.0, 2.0, y + 2.0, 14.0));
      return Shapes.or(s, Block.box(14.0, y, 2.0, 16.0, y + 2.0, 14.0));
   }
}
