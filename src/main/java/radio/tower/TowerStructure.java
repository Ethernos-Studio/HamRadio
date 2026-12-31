package radio.tower;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class TowerStructure {
   private static final int SCAN_LIMIT = 128;

   private TowerStructure() {
   }

   public static TowerReport check(BlockGetter level, BlockPos basePos) {
      BlockState baseState = level.getBlockState(basePos);
      if (!(baseState.getBlock() instanceof TowerBaseBlock)) {
         return TowerReport.notBase(basePos);
      } else {
         TowerProfile profile = (TowerProfile)baseState.getValue(TowerBaseBlock.PROFILE);
         List<TowerReport.Issue> issues = new ArrayList<>();
         BlockPos below = basePos.below();
         if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
            issues.add(new TowerReport.Issue(TowerProblem.NO_GROUND, basePos));
         }

         int sections = 0;

         BlockPos cursor;
         for (cursor = basePos.above(); sections < 128 && level.getBlockState(cursor).is(TowerBlocks.SECTION); cursor = cursor.above()) {
            sections++;
         }

         int maxSections = profile.maxSections();
         if (sections == 0) {
            issues.add(new TowerReport.Issue(TowerProblem.NO_SECTIONS, cursor));
         } else if (sections > maxSections) {
            issues.add(new TowerReport.Issue(TowerProblem.TOO_TALL, basePos, sections, maxSections));
         }

         BlockState next = level.getBlockState(cursor);
         BlockPos topPos = null;
         BlockPos platformPos = null;
         if (next.is(TowerBlocks.TOP)) {
            topPos = cursor.immutable();
            BlockPos expectedPlatform = cursor.above();
            BlockState platformState = level.getBlockState(expectedPlatform);
            if (platformState.is(TowerBlocks.PLATFORM)) {
               platformPos = expectedPlatform.immutable();
               if (TowerBlocks.isTowerPart(level.getBlockState(expectedPlatform.above()).getBlock())) {
                  issues.add(new TowerReport.Issue(TowerProblem.EXTRA_TOWER_PART, expectedPlatform.above()));
               }
            } else {
               issues.add(new TowerReport.Issue(TowerProblem.MISSING_PLATFORM, expectedPlatform));
            }
         } else {
            issues.add(new TowerReport.Issue(TowerProblem.MISSING_TOP, cursor));
         }

         int supports = 0;

         for (int dx = -1; dx <= 1; dx += 2) {
            for (int dz = -1; dz <= 1; dz += 2) {
               if (level.getBlockState(basePos.offset(dx, 0, dz)).is(TowerBlocks.SUPPORT)) {
                  supports++;
               }
            }
         }

         int requiredSupports = profile.requiredSupports();
         if (supports < requiredSupports) {
            issues.add(new TowerReport.Issue(TowerProblem.MISSING_SUPPORTS, basePos, supports, requiredSupports));
         }

         int ladderRequired = sections + 3;
         int bestLadder = 0;
         Direction bestSide = null;

         for (Direction side : Plane.HORIZONTAL) {
            int dx = side.getStepX();
            int dzx = side.getStepZ();
            int count = 0;

            for (int i = 0; i < ladderRequired; i++) {
               BlockState ladder = level.getBlockState(basePos.offset(dx, i, dzx));
               if (!ladder.is(TowerBlocks.LADDER) || ladder.getValue(LadderBlock.FACING) != side) {
                  break;
               }

               count++;
            }

            if (count > bestLadder) {
               bestLadder = count;
               bestSide = side;
            }
         }

         boolean ladderComplete = bestLadder == ladderRequired && ladderRequired > 0;
         if (!ladderComplete) {
            issues.add(new TowerReport.Issue(TowerProblem.MISSING_LADDER, basePos, bestLadder, ladderRequired));
         }

         TowerReport.Outcome outcome = issues.isEmpty() ? TowerReport.Outcome.COMPLETE : TowerReport.Outcome.INCOMPLETE;
         return new TowerReport(
            basePos.immutable(),
            profile,
            outcome,
            sections,
            maxSections,
            supports,
            requiredSupports,
            ladderComplete,
            bestSide,
            bestLadder,
            ladderRequired,
            topPos,
            platformPos,
            List.copyOf(issues)
         );
      }
   }
}
