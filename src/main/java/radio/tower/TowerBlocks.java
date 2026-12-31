package radio.tower;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.PushReaction;
import radio.HamRadio;

public final class TowerBlocks {
   public static final TowerBaseBlock BASE = register("antenna_tower_base", new TowerBaseBlock(blockProps("antenna_tower_base", 3.5F, 9.0F)));
   public static final TowerShapeBlock SECTION = register(
      "antenna_tower_section", new TowerShapeBlock(blockProps("antenna_tower_section", 3.0F, 6.0F), TowerShapes.section())
   );
   public static final TowerShapeBlock TOP = register("antenna_tower_top", new TowerShapeBlock(blockProps("antenna_tower_top", 3.2F, 7.0F), TowerShapes.top()));
   public static final Block PLATFORM = register(
      "antenna_tower_platform",
      new Block(
         Properties.of()
            .strength(3.5F, 9.0F)
            .sound(SoundType.METAL)
            .pushReaction(PushReaction.BLOCK)
            .setId(ResourceKey.create(Registries.BLOCK, HamRadio.id("antenna_tower_platform")))
      )
   );
   public static final TowerLadderBlock LADDER = register(
      "antenna_tower_ladder", new TowerLadderBlock(blockProps("antenna_tower_ladder", 2.0F, 4.0F).noOcclusion())
   );
   public static final TowerShapeBlock SUPPORT = register(
      "antenna_tower_support", new TowerShapeBlock(blockProps("antenna_tower_support", 3.5F, 8.0F), TowerShapes.support())
   );
   private static final Map<TowerProfile, Item> BASE_KITS = new EnumMap<>(TowerProfile.class);
   private static final Map<Block, Item> BLOCK_ITEMS = new IdentityHashMap<>();
   private static boolean itemsRegistered;

   private TowerBlocks() {
   }

   private static Properties blockProps(String name, float hardness, float resistance) {
      return Properties.of()
         .strength(hardness, resistance)
         .sound(SoundType.METAL)
         .noOcclusion()
         .pushReaction(PushReaction.BLOCK)
         .setId(ResourceKey.create(Registries.BLOCK, HamRadio.id(name)));
   }

   private static <T extends Block> T register(String name, T block) {
      Registry.register(BuiltInRegistries.BLOCK, HamRadio.id(name), block);
      return block;
   }

   private static net.minecraft.world.item.Item.Properties itemProps(String name) {
      return new net.minecraft.world.item.Item.Properties().setId(ResourceKey.create(Registries.ITEM, HamRadio.id(name))).stacksTo(64);
   }

   public static void register() {
      if (!itemsRegistered) {
         itemsRegistered = true;
         registerBaseKit("antenna_tower_base", TowerProfile.SMALL);
         registerBaseKit("antenna_tower_base_medium", TowerProfile.MEDIUM);
         registerBaseKit("antenna_tower_base_large", TowerProfile.LARGE);
         registerBlockItem("antenna_tower_section", SECTION);
         registerBlockItem("antenna_tower_top", TOP);
         registerBlockItem("antenna_tower_platform", PLATFORM);
         registerBlockItem("antenna_tower_ladder", LADDER);
         registerBlockItem("antenna_tower_support", SUPPORT);
         CommandRegistrationCallback.EVENT
            .register((CommandRegistrationCallback)(dispatcher, registryAccess, environment) -> TowerCommands.register(dispatcher));
      }
   }

   private static void registerBaseKit(String name, TowerProfile profile) {
      Item item = (Item)Registry.register(
         BuiltInRegistries.ITEM, HamRadio.id(name), new TowerBaseItem(BASE, itemProps(name).useItemDescriptionPrefix(), profile)
      );
      BASE_KITS.put(profile, item);
      HamRadio.ITEMS.put(name, item);
   }

   private static void registerBlockItem(String name, Block block) {
      Item item = (Item)Registry.register(BuiltInRegistries.ITEM, HamRadio.id(name), new BlockItem(block, itemProps(name).useBlockDescriptionPrefix()));
      HamRadio.ITEMS.put(name, item);
      BLOCK_ITEMS.put(block, item);
   }

   public static Item baseKit(TowerProfile profile) {
      return BASE_KITS.get(profile);
   }

   public static Item itemFor(Block block) {
      return BLOCK_ITEMS.get(block);
   }

   public static boolean isTowerPart(Block block) {
      return block == BASE || block == SECTION || block == TOP || block == PLATFORM || block == LADDER || block == SUPPORT;
   }

   public static boolean isShaft(Block block) {
      return block == BASE || block == SECTION || block == TOP || block == PLATFORM;
   }
}
