package radio.tower;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.properties.EnumProperty;

public enum TowerProfile implements StringRepresentable {
   SMALL("small", 4, 0, "antenna_tower_base"),
   MEDIUM("medium", 8, 2, "antenna_tower_base_medium"),
   LARGE("large", 12, 4, "antenna_tower_base_large");

   public static final EnumProperty<TowerProfile> PROPERTY = EnumProperty.create("profile", TowerProfile.class);
   private final String serialized;
   private final int maxSections;
   private final int requiredSupports;
   private final String kitId;

   private TowerProfile(String serialized, int maxSections, int requiredSupports, String kitId) {
      this.serialized = serialized;
      this.maxSections = maxSections;
      this.requiredSupports = requiredSupports;
      this.kitId = kitId;
   }

   public String getSerializedName() {
      return this.serialized;
   }

   public int maxSections() {
      return this.maxSections;
   }

   public int requiredSupports() {
      return this.requiredSupports;
   }

   public String kitId() {
      return this.kitId;
   }
}
