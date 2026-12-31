package radio.tower.rotator;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.PushReaction;
import radio.HamRadio;

public final class TowerRotatorBlocks {
   public static final TowerRotatorBlock ROTATOR = (TowerRotatorBlock)Registry.register(
      BuiltInRegistries.BLOCK,
      HamRadio.id("antenna_rotator"),
      new TowerRotatorBlock(
         Properties.of()
            .strength(3.5F, 8.0F)
            .sound(SoundType.METAL)
            .noOcclusion()
            .pushReaction(PushReaction.BLOCK)
            .setId(ResourceKey.create(Registries.BLOCK, HamRadio.id("antenna_rotator")))
      )
   );
   public static final BlockEntityType<TowerRotatorBlockEntity> ROTATOR_TYPE = (BlockEntityType<TowerRotatorBlockEntity>)Registry.register(
      BuiltInRegistries.BLOCK_ENTITY_TYPE, HamRadio.id("antenna_rotator"), new BlockEntityType(TowerRotatorBlockEntity::new, Set.of(ROTATOR))
   );
   public static final Map<TowerAntennaType, Item> ANTENNA_ITEMS = new EnumMap<>(TowerAntennaType.class);
   private static boolean registered;

   private TowerRotatorBlocks() {
   }

   public static void register() {
      if (!registered) {
         registered = true;
         registerItem("antenna_rotator", new BlockItem(ROTATOR, itemProps("antenna_rotator").useBlockDescriptionPrefix()));

         for (TowerAntennaType type : TowerAntennaType.values()) {
            Item item = new TowerAntennaItem(type, itemProps(type.id()).stacksTo(16).useItemDescriptionPrefix());
            ANTENNA_ITEMS.put(type, registerItem(type.id(), item));
         }

         TowerRotatorNetwork.init();
         CommandRegistrationCallback.EVENT
            .register((CommandRegistrationCallback)(dispatcher, registryAccess, environment) -> TowerRotatorCommands.register(dispatcher));
      }
   }

   private static net.minecraft.world.item.Item.Properties itemProps(String name) {
      return new net.minecraft.world.item.Item.Properties().setId(ResourceKey.create(Registries.ITEM, HamRadio.id(name)));
   }

   private static Item registerItem(String name, Item item) {
      Item registered = (Item)Registry.register(BuiltInRegistries.ITEM, HamRadio.id(name), item);
      HamRadio.ITEMS.put(name, registered);
      return registered;
   }

   public static Item antennaItem(TowerAntennaType type) {
      return type == null ? null : ANTENNA_ITEMS.get(type);
   }
}
