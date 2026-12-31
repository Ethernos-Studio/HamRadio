package radio.tower.rotator;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;

public final class TowerAntennaItem extends Item {
   private final TowerAntennaType spec;

   public TowerAntennaItem(TowerAntennaType spec, Properties properties) {
      super(properties);
      this.spec = spec;
   }

   public TowerAntennaType spec() {
      return this.spec;
   }
}
