package radio.tower.rotator;

import java.util.Set;
import net.minecraft.world.item.ItemStack;
import radio.RadioCatalog;
import radio.tower.TowerProfile;

public enum TowerAntennaType {
   HF_20M("hf_yagi_20m", Set.of("20 m"), 1, "hf20", 1.55F),
   HF_15M("hf_yagi_15m", Set.of("15 m"), 1, "hf15", 1.5F),
   HF_10M("hf_yagi_10m", Set.of("10 m"), 1, "hf10", 1.45F),
   HF_TRIBAND("hf_yagi_triband", Set.of("20 m", "15 m", "10 m"), 2, "hftri", 2.0F),
   VHF_2M("vhf_yagi_2m", Set.of("2 m"), 0, "vhf", 1.7F),
   UHF_70CM("uhf_yagi_70cm", Set.of("70 cm"), 0, "uhf", 1.7F);

   private final String id;
   private final Set<String> bands;
   private final int minProfile;
   private final String visualKey;
   private final float renderScale;

   private TowerAntennaType(String id, Set<String> bands, int minProfile, String visualKey, float renderScale) {
      this.id = id;
      this.bands = bands;
      this.minProfile = minProfile;
      this.visualKey = visualKey;
      this.renderScale = renderScale;
   }

   public String id() {
      return this.id;
   }

   public Set<String> bands() {
      return this.bands;
   }

   public int minProfile() {
      return this.minProfile;
   }

   public String visualKey() {
      return this.visualKey;
   }

   public String mountedItemModel() {
      return "rotator_v3_" + this.visualKey;
   }

   public float renderScale() {
      return this.renderScale;
   }

   public boolean acceptsBand(RadioCatalog.Band band) {
      return band != null && this.bands.contains(band.name());
   }

   public boolean acceptsBand(String band) {
      return band != null && this.bands.contains(band);
   }

   public boolean allowedOn(TowerProfile profile) {
      return profile != null && profile.ordinal() >= this.minProfile;
   }

   public static TowerAntennaType byId(String id) {
      if (id == null) {
         return null;
      } else {
         for (TowerAntennaType t : values()) {
            if (t.id.equals(id)) {
               return t;
            }
         }

         return null;
      }
   }

   public static TowerAntennaType byStack(ItemStack stack) {
      return stack != null && stack.getItem() instanceof TowerAntennaItem item ? item.spec() : null;
   }
}
