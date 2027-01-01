package radio;

import com.mojang.serialization.MapCodec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import java.util.*;

public final class HamRadio implements ModInitializer {
    public static final Map<String,Item> ITEMS = new LinkedHashMap<>();
    public static final Map<String,DeviceBlock> BLOCKS = new LinkedHashMap<>();
    public static final Map<Block,String> BLOCK_IDS = new IdentityHashMap<>();
    public static BlockEntityType<Device> DEVICE;
    static MapCodec<DeviceBlock> codec(String kind) { return BlockBehaviour.simpleCodec(p->new DeviceBlock(kind,p)); }
    public static Identifier id(String p){return p.contains(":")?Identifier.parse(p):Identifier.fromNamespaceAndPath("hamradio",p);}
    public static boolean isHandheld(ItemStack s){return s.getItem() instanceof GearItems.Handheld;}
    public static boolean isPortable(ItemStack s){return s.getItem() instanceof GearItems.Handheld||s.getItem() instanceof GearItems.Mic;}
    static Item.Properties itemProps(String s){return new Item.Properties().setId(ResourceKey.create(Registries.ITEM,id(s)));}
    private static void add(String name,Item item){ITEMS.put(name,Registry.register(BuiltInRegistries.ITEM,id(name),item));}
    private static void block(String name){
        var p=BlockBehaviour.Properties.of().strength(1.6f,4f).noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK).setId(ResourceKey.create(Registries.BLOCK,id(name)));
        DeviceBlock b=Registry.register(BuiltInRegistries.BLOCK,id(name),new DeviceBlock(name,p));
        BLOCKS.put(name,b); BLOCK_IDS.put(b,name);add(name,new GearItems.DeviceItem(b,itemProps(name).useBlockDescriptionPrefix().stacksTo(RadioCatalog.BY_ID.containsKey(name)?1:64)));
    }
    @Override public void onInitialize(){
        RadioServer.config();
        var entries=net.fabricmc.loader.api.FabricLoader.getInstance().getEntrypointContainers("hamradio:models_v1",radio.api.ModelExtension.class);
        entries.stream().sorted(java.util.Comparator.comparing(x->x.getProvider().getMetadata().getId())).forEach(e->{
            var addon=e.getEntrypoint();String namespace=e.getProvider().getMetadata().getId();
            if(addon.apiVersion()!=radio.api.ModelExtension.API_VERSION)throw new IllegalStateException("Incompatible HamRadio extension: "+namespace);
            addon.register(spec->RadioCatalog.registerExtension(spec,namespace));
        });
        for(var m:RadioCatalog.BY_ID.values())if(m.handheld())add(m.id(),new GearItems.Handheld(itemProps(m.id()),m));else block(m.id());
        var blockNames=new ArrayList<>(List.of("handheld_dock","battery","solar_panel","wind_turbine","yagi","upright_v","gp","inverted_v","inverted_v_160",RotatorGeometry.KIND,"horizontal_dipole","microwave_dish","uv_antenna","portable_hf","coax_selector","beacon_tx","broadcast_station","radio_telescope","space_screen"));
        blockNames.addAll(YagiDesign.ALL);for(String b:blockNames)block(b);
        add("3k_glasses",new GearItems.WaveGlasses(itemProps("3k_glasses").stacksTo(1)));
        add("personal_panel",new GearItems.PersonalPanel(itemProps("personal_panel").stacksTo(1)));
        for(String a:List.of("rubber_duck","portable_yagi"))add(a,new Item(itemProps(a)));
        add("hand_mic",new GearItems.Mic(itemProps("hand_mic").stacksTo(1)));
        add("coax_reel",new GearItems.Reel(itemProps("coax_reel"),true));add("power_wire_reel",new GearItems.Reel(itemProps("power_wire_reel"),false));
        add("antenna_tuner",new GearItems.Tuner(itemProps("antenna_tuner").stacksTo(1)));
        add("antenna_analyzer",new GearItems.Analyzer(itemProps("antenna_analyzer").stacksTo(1)));
        add("field_meter",new GearItems.FieldMeter(itemProps("field_meter").stacksTo(1)));
        add("vna",new GearItems.Vna(itemProps("vna").stacksTo(1)));
        add("radiosonde",new GearItems.RadiosondeLauncher(itemProps("radiosonde").stacksTo(16)));
        radio.tower.TowerBlocks.register();
        radio.tower.rotator.TowerRotatorBlocks.register();
        radio.tower.tracking.TowerTracking.register();
        DEVICE=Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,id("device"),new BlockEntityType<>(Device::new,Set.copyOf(BLOCKS.values())));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB,id("gear"),FabricCreativeModeTab.builder().title(Component.translatable("itemGroup.hamradio.gear"))
            .icon(()->ITEMS.get("uv_k5").getDefaultInstance()).displayItems((p,o)->ITEMS.values().forEach(o::accept)).build());
        FeBridge.register();
        RadioServer.init();
    }
}
