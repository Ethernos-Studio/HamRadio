package radio.tower;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

public record TowerReport(
   BlockPos base,
   TowerProfile profile,
   TowerReport.Outcome outcome,
   int sections,
   int maxSections,
   int supports,
   int supportsRequired,
   boolean ladderComplete,
   Direction ladderSide,
   int ladderLayers,
   int ladderRequired,
   BlockPos topPos,
   BlockPos platformPos,
   List<TowerReport.Issue> issues
) {
   public TowerReport(
      BlockPos base,
      TowerProfile profile,
      TowerReport.Outcome outcome,
      int sections,
      int maxSections,
      int supports,
      int supportsRequired,
      boolean ladderComplete,
      Direction ladderSide,
      int ladderLayers,
      int ladderRequired,
      BlockPos topPos,
      BlockPos platformPos,
      List<TowerReport.Issue> issues
   ) {
      issues = List.copyOf(issues);
      this.base = base;
      this.profile = profile;
      this.outcome = outcome;
      this.sections = sections;
      this.maxSections = maxSections;
      this.supports = supports;
      this.supportsRequired = supportsRequired;
      this.ladderComplete = ladderComplete;
      this.ladderSide = ladderSide;
      this.ladderLayers = ladderLayers;
      this.ladderRequired = ladderRequired;
      this.topPos = topPos;
      this.platformPos = platformPos;
      this.issues = issues;
   }

   static TowerReport notBase(BlockPos pos) {
      return new TowerReport(pos, null, TowerReport.Outcome.NOT_A_BASE, 0, 0, 0, 0, false, null, 0, 0, null, null, List.of());
   }

   public boolean complete() {
      return this.outcome == TowerReport.Outcome.COMPLETE;
   }

   public String summary() {
      if (this.outcome == TowerReport.Outcome.NOT_A_BASE) {
         return "NOT_A_BASE@" + this.base.toShortString();
      } else {
         StringBuilder out = new StringBuilder();
         out.append(this.outcome)
            .append(" profile=")
            .append(this.profile.getSerializedName())
            .append(" sections=")
            .append(this.sections)
            .append('/')
            .append(this.maxSections)
            .append(" supports=")
            .append(this.supports)
            .append('/')
            .append(this.supportsRequired)
            .append(" ladder=")
            .append(this.ladderComplete ? "OK" : "INCOMPLETE")
            .append(' ')
            .append(this.ladderLayers)
            .append('/')
            .append(this.ladderRequired);
         if (this.ladderSide != null) {
            out.append(" side=").append(this.ladderSide.getName());
         }

         if (this.topPos != null) {
            out.append(" top=").append(this.topPos.toShortString());
         }

         if (this.platformPos != null) {
            out.append(" platform=").append(this.platformPos.toShortString());
         }

         if (!this.issues.isEmpty()) {
            out.append(" issues=[");

            for (int i = 0; i < this.issues.size(); i++) {
               if (i > 0) {
                  out.append(',');
               }

               out.append(this.issues.get(i));
            }

            out.append(']');
         }

         return out.toString();
      }
   }

   public record Issue(TowerProblem problem, BlockPos pos, int have, int need) {
      Issue(TowerProblem problem, BlockPos pos) {
         this(problem, pos, 0, 0);
      }

      @Override
      public String toString() {
         String base = this.problem.name() + "@" + this.pos.toShortString();
         return this.need > 0 ? base + "(have=" + this.have + ",need=" + this.need + ")" : base;
      }
   }

   public static enum Outcome {
      COMPLETE,
      INCOMPLETE,
      NOT_A_BASE;
   }
}
