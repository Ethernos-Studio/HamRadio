package radio;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

final class GearItems {
    static CompoundTag data(ItemStack s){return s.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();}
    static void data(ItemStack s, CompoundTag t){s.set(DataComponents.CUSTOM_DATA,CustomData.of(t));}
    static void tooltip(RadioCatalog.Model m,ItemStack s,Consumer<Component> out){
        CompoundTag t=data(s);Tuning cfg=Tuning.read(t,m);
        out.accept(Component.literal(m.maker()+"  "+m.label()));
        out.accept(Component.translatable("radio.hamradio.watts",m.max(cfg.hz,cfg.mode),m.watts(cfg.hz,cfg.mode,cfg.power)));
        if(m.handheld())out.accept(Component.translatable("radio.hamradio.charge",charge(s),capacity(s)));
    }
    static long capacity(ItemStack s){return Math.clamp(data(s).getLongOr("capacity",RadioPhysics.HAND_CAPACITY),500,RadioPhysics.HAND_CAPACITY);}
    static long charge(ItemStack s){return Math.clamp(data(s).getLongOr("energy",capacity(s)),0,capacity(s));}
    static void drain(ItemStack s,long n,int loss){
        long old=charge(s),left=Math.max(old-n,0),cap=WeatherPhysics.wear(old,left,capacity(s),loss);
        update(s,t->{t.putLong("energy",left);t.putLong("capacity",cap);});
        if(left==0)refreshScreen(s);
    }
    static void refreshScreen(ItemStack stack){
        if(stack.getItem() instanceof Handheld hand && FrontPanels.of(hand.model.id())!=null){
            var tuning=Tuning.read(data(stack),hand.model);
            RadioDisplay.handheld(stack,hand.model.id(),tuning).apply(stack,ant(stack));
        }
    }
    static String ant(ItemStack s){return data(s).getStringOr("antenna","");}
    static void update(ItemStack s, Consumer<CompoundTag> editor){CustomData.update(DataComponents.CUSTOM_DATA,s,editor);}
    static void setAnt(ItemStack s,String id){
        update(s,t->t.putString("antenna",id));
        if(s.getItem() instanceof Handheld hand && FrontPanels.of(hand.model.id())!=null)refreshScreen(s);
        else if(id.isEmpty())s.remove(DataComponents.CUSTOM_MODEL_DATA);
        else s.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(List.of(),List.of(),List.of(id),List.of()));
    }
    static String identify(ItemStack s){return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();}
    static class DeviceItem extends BlockItem {
        final DeviceBlock block;
        DeviceItem(DeviceBlock block, Properties p){super(block,p);this.block=block;}
        @Override public InteractionResult place(BlockPlaceContext c){
            var l=c.getLevel();var p=c.getPlayer();var at=c.getClickedPos();var f=c.getHorizontalDirection().getOpposite();
            if(AntennaGeometry.TYPES.contains(block.kind)&&p!=null){
                if(p instanceof ServerPlayer sp){if(sp.isSpectator())return InteractionResult.FAIL;
                    if(AntennaPlacement.pending(sp,block,c.getHand()))AntennaPlacement.finishOrCycle(sp,block,c.getHand());
                    else AntennaPlacement.begin(sp,block,at,f,c.getHand());}
                return InteractionResult.SUCCESS;
            }
            if(block.kind.equals("wind_turbine")||block.kind.equals("solar_panel")){
                var roof=AntennaPlacement.roof(l,at,f,block.kind);
                if(roof==null)for(int i=1;i<=block.parts();i++){
                    var q=block.part(at,f,i);if(!l.isInWorldBounds(q)||!l.hasChunkAt(q)||!l.getBlockState(q).isAir()){roof=q;break;}
                }
                if(roof!=null){if(p instanceof ServerPlayer sp)AntennaPlacement.red(sp,"上方有遮挡，无法放置发电设备："+roof.toShortString());return l.isClientSide()?InteractionResult.SUCCESS:InteractionResult.FAIL;}
            }
            return super.place(c);
        }
        @Override public InteractionResult use(Level l,Player p,InteractionHand hand){
            if(AntennaGeometry.TYPES.contains(block.kind)&&p instanceof ServerPlayer sp&&AntennaPlacement.pending(sp,block,hand)){AntennaPlacement.finishOrCycle(sp,block,hand);return InteractionResult.SUCCESS;}
            return InteractionResult.PASS;
        }
        @Override public void appendHoverText(ItemStack s,TooltipContext t,TooltipDisplay d,Consumer<Component> o,TooltipFlag f){var m=RadioCatalog.BY_ID.get(block.kind);if(m!=null)tooltip(m,s,o);}
    }
    static final class WaveGlasses extends Item {
        WaveGlasses(Properties properties){super(properties);}
        @Override public InteractionResult use(Level level,Player player,InteractionHand hand){
            if(player instanceof ServerPlayer serverPlayer)WaveView.toggle(serverPlayer);
            return InteractionResult.SUCCESS;
        }
        @Override public InteractionResult useOn(UseOnContext context){
            var p=context.getPlayer();
            return p!=null&&p.isShiftKeyDown()?InteractionResult.PASS:use(context.getLevel(),p,context.getHand());
        }
    }
    static class PersonalPanel extends Item {
        PersonalPanel(Properties p){super(p);}
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){if(p instanceof ServerPlayer sp)SatelliteService.open(sp);return InteractionResult.SUCCESS;}
    }
    static boolean batteryOnlyUpdate(ItemStack oldStack,ItemStack newStack){
        if(!ItemStack.isSameItem(oldStack,newStack)||oldStack.getCount()!=newStack.getCount())return false;
        var before=data(oldStack);var after=data(newStack);
        var serial=before.getStringOr("serial", "");
        if(serial.isEmpty()||!serial.equals(after.getStringOr("serial", "")))return false;
        if(!batteryFieldsOnly(before,after))return false;
        ItemStack a=oldStack.copy(),b=newStack.copy();a.remove(DataComponents.CUSTOM_DATA);b.remove(DataComponents.CUSTOM_DATA);
        // A discharged screen can change its render selectors with the same held item.
        if(a.getItem() instanceof Handheld hand && FrontPanels.of(hand.model.id())!=null){
            a.remove(DataComponents.CUSTOM_MODEL_DATA);b.remove(DataComponents.CUSTOM_MODEL_DATA);
        }
        return ItemStack.isSameItemSameComponents(a,b);
    }
    static boolean batteryFieldsOnly(CompoundTag before,CompoundTag after){
        if(before.getLongOr("energy",-1)==after.getLongOr("energy",-1)&&before.getLongOr("capacity",-1)==after.getLongOr("capacity",-1))return false;
        var a=before.copy();var b=after.copy();
        a.remove("energy");a.remove("capacity");b.remove("energy");b.remove("capacity");
        return a.equals(b);
    }
    static class Handheld extends Item {
        private static final java.util.Map<Player,Integer> LAST_SLOT=new java.util.WeakHashMap<>();
        final RadioCatalog.Model model;
        Handheld(Properties p,RadioCatalog.Model model){super(p.stacksTo(1));this.model=model;}
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){if(p instanceof ServerPlayer sp){if(sp.isShiftKeyDown()&&sp.getOffhandItem().is(HamRadio.ITEMS.get("personal_panel")))SatelliteService.open(sp);else RadioServer.openHeld(sp,h);}return InteractionResult.SUCCESS;}
        @Override public void inventoryTick(ItemStack stack,ServerLevel level,net.minecraft.world.entity.Entity entity,net.minecraft.world.entity.EquipmentSlot slot){
            if(data(stack).getStringOr("serial", "").isEmpty())update(stack,t->t.putString("serial",UUID.randomUUID().toString()));
            var display=stack.get(DataComponents.CUSTOM_MODEL_DATA);
            if(display==null||display.strings().size()<23)refreshScreen(stack);
        }
        @Override public boolean allowComponentsUpdateAnimation(Player p,InteractionHand hand,ItemStack before,ItemStack after){
            if(hand==InteractionHand.MAIN_HAND){
                int slot=p.getInventory().getSelectedSlot();Integer old=LAST_SLOT.put(p,slot);
                if(old!=null&&old!=slot)return true;
            }
            return !batteryOnlyUpdate(before,after);
        }
        @Override public boolean isBarVisible(ItemStack s){return charge(s)<capacity(s);}
        @Override public int getBarWidth(ItemStack s){return (int)Math.round(13.0*charge(s)/capacity(s));}
        @Override public int getBarColor(ItemStack s){return switch(WeatherPhysics.bars(charge(s),capacity(s))){case 0,1->0xff4242;case 2->0xff9229;case 3->0xffda4f;default->0x71d146;};}
        @Override public void appendHoverText(ItemStack s,TooltipContext t,TooltipDisplay d,Consumer<Component> o,TooltipFlag f){tooltip(model,s,o);}
    }
    /** 场强仪：列出当前可收听的发射源（电台/信标/广播/探空）。 */
    static class FieldMeter extends Item {
        FieldMeter(Properties p){super(p);}
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){
            if(p instanceof ServerPlayer sp)RadioServer.fieldScan(sp);
            return InteractionResult.SUCCESS;
        }
        @Override public InteractionResult useOn(UseOnContext c){
            if(c.getLevel() instanceof ServerLevel sl&&c.getPlayer() instanceof ServerPlayer sp)RadioServer.fieldScan(sp);
            return InteractionResult.SUCCESS;
        }
    }
    /** 矢量网络分析仪：对准带天线的电台设备扫全段驻波曲线。 */
    /** VNA：现实操作逻辑同分析仪（点天线或点已接天线的电台），走 vna 界面（更宽扫频+阻抗读数）。 */
    static class Vna extends Item {
        Vna(Properties p){super(p);}
        @Override public InteractionResult useOn(UseOnContext c){
            var l=c.getLevel();var pos=c.getClickedPos();
            if(!(l.getBlockState(pos).getBlock() instanceof DeviceBlock b)||!RadioCatalog.BY_ID.containsKey(b.kind))return InteractionResult.PASS;
            if(l instanceof ServerLevel sl&&c.getPlayer() instanceof ServerPlayer sp)scanTarget(sl,sp,c,"vna");
            return InteractionResult.SUCCESS;
        }
    }
    /** 探空气球：放飞后自动发遥测，落地可回收。 */
    static class RadiosondeLauncher extends Item {
        RadiosondeLauncher(Properties p){super(p);}
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){
            if(p instanceof ServerPlayer sp&&h==InteractionHand.MAIN_HAND){
                // 水里/水下不能放气球（此前只挡了雷雨，玩家在水下也能放飞）
                if(sp.isUnderWater()||sp.isInWater()){AntennaPlacement.red(sp,"水中无法放探空气球，请到干燥的陆地上再放飞。");return InteractionResult.FAIL;}
                if(l instanceof ServerLevel sl&&sl.isRaining()&&sl.getRainLevel(1)>0.9){AntennaPlacement.red(sp,"雷雨天气放探空气球会被打落。");return InteractionResult.FAIL;}
                String msg=Radiosonde.launch(sp);
                AntennaPlacement.red(sp,msg);
                if(msg.startsWith("探空气球已放飞"))sp.getMainHandItem().shrink(1);
            }
            return InteractionResult.SUCCESS;
        }
    }
    /** 现实操作逻辑：分析仪/VNA 点天线方块=直接测该天线；点电台=沿同轴馈线（含无源开关
     *  拓扑）找到实际连接的天线；真正没接天线才提示。返回 null 表示未接天线。 */
    static Device connectedAntenna(ServerLevel l,Device d){
        if(d.antenna())return d;
        if(d.burnt||!d.enabled)return null;
        for(var x:d.radioLinks()){
            Device n=Device.peer(l,x);
            if(n==null||n.kind.equals("coax_selector"))continue; // 开关拓扑由 coaxSwitchPaths 解析
            if(n.antennaEndpoint()&&!n.burnt&&n.enabled&&(!n.antenna()||n.antennaClear))return n;
        }
        for(var sp:d.coaxSwitchPaths(l)){
            Device t=sp.antenna();
            if(t!=null&&t.antennaEndpoint()&&!t.burnt&&t.enabled&&(!t.antenna()||t.antennaClear))return t;
        }
        return null;
    }
    private static boolean scanTarget(ServerLevel sl,ServerPlayer p,UseOnContext c,String op){
        var pos=c.getClickedPos();
        Device d=Device.at(sl,pos);
        if(d==null||!sl.mayInteract(p,pos))return false;
        if(!d.access(p)){AntennaPlacement.red(p,"没有权限操作这台设备。");return false;}
        Device ant=connectedAntenna(sl,d);
        if(ant==null){AntennaPlacement.red(p,"这台设备没有接天线，测不到驻波。");return false;}
        long hz=ant.antennaHz>0?ant.antennaHz:RadioCatalog.bands.get(0).home();
        AntennaAnalyzer.send(p,ant.kind,hz,op);
        return true;
    }
    static class Analyzer extends Item {
        Analyzer(Properties p){super(p);}
        @Override public InteractionResult useOn(UseOnContext c){
            var l=c.getLevel();var pos=c.getClickedPos();
            if(!(l.getBlockState(pos).getBlock() instanceof DeviceBlock b)||!RadioCatalog.BY_ID.containsKey(b.kind))return InteractionResult.PASS;
            if(l instanceof ServerLevel sl&&c.getPlayer() instanceof ServerPlayer p)scanTarget(sl,p,c,"sweep");
            return InteractionResult.SUCCESS;
        }
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){
            if(!(p instanceof ServerPlayer sp))return InteractionResult.SUCCESS;
            for(InteractionHand hand:InteractionHand.values()){
                ItemStack stack=sp.getItemInHand(hand);
                if(!(stack.getItem() instanceof Handheld radio))continue;
                String ant=ant(stack);
                if(ant.isEmpty()){AntennaPlacement.red(sp,"这台手台没有装天线。");return InteractionResult.FAIL;}
                var t=Tuning.read(data(stack),radio.model);
                AntennaAnalyzer.send(sp,ant,t.hz);
                return InteractionResult.SUCCESS;
            }
            AntennaPlacement.red(sp,"拿着分析仪右键设备测天线，或另一只手拿手台再右键空气。");
            return InteractionResult.FAIL;
        }
    }
    static class Tuner extends Item {
        Tuner(Properties p){super(p);}
        @Override public InteractionResult useOn(UseOnContext c){
            var l=c.getLevel();var pos=c.getClickedPos();
            if(!(l.getBlockState(pos).getBlock() instanceof DeviceBlock b)||!RadioCatalog.BY_ID.containsKey(b.kind))return InteractionResult.PASS;
            if(l instanceof ServerLevel sl&&c.getPlayer() instanceof ServerPlayer p){
                Device d=Device.at(sl,pos);if(d==null||!d.access(p)||!sl.mayInteract(p,pos))return InteractionResult.FAIL;
                if(!RadioTuners.external(RadioCatalog.BY_ID.get(d.kind))){AntennaPlacement.red(p,RadioTuners.builtIn(d.kind)?"本机已内置自动天调，无需加装。":"本机不支持此外置天调。");return InteractionResult.FAIL;}
                if(d.tuner){AntennaPlacement.red(p,"基地台已经安装天调。");return InteractionResult.FAIL;}
                d.tuner=true;d.clearMatch();d.setChanged();if(!p.hasInfiniteMaterials())c.getItemInHand().shrink(1);Device.message(p,"天调已安装。切到 HF 后，在电台页执行匹配。");
            }
            return InteractionResult.SUCCESS;
        }
    }
    static class Mic extends Item {
        Mic(Properties p){super(p);}
        @Override public InteractionResult use(Level l,Player p,InteractionHand h){if(p instanceof ServerPlayer sp)RadioServer.openMic(sp,h);return InteractionResult.SUCCESS;}
    }
    static class Reel extends Item {
        final boolean coax;
        Reel(Properties p,boolean coax){super(p.stacksTo(1));this.coax=coax;}
        static BigInteger length(ItemStack stack){
            try {return new BigInteger(data(stack).getStringOr("meters","16")).max(BigInteger.ZERO);}catch(NumberFormatException e){return BigInteger.ZERO;}
        }
        static void length(ItemStack s,BigInteger n){update(s,t->t.putString("meters",n.toString()));}
        @Override public void appendHoverText(ItemStack s,TooltipContext t,TooltipDisplay d,Consumer<Component> o,TooltipFlag f){o.accept(Component.translatable("radio.hamradio.reel",length(s).toString()));}
        @Override public boolean overrideStackedOnOther(ItemStack s,Slot slot,ClickAction click,Player p){
            if(click!=ClickAction.SECONDARY||!slot.getItem().is(this)||!slot.mayPickup(p)||!slot.mayPlace(s))return false;
            var existing=slot.getItem();length(existing,length(existing).add(length(s)));slot.setChanged();s.setCount(0);return true;
        }
        @Override public InteractionResult use(Level level,Player p,InteractionHand h){
            if(p.isShiftKeyDown()){if(!level.isClientSide()){update(p.getItemInHand(h),GearItems::clearReel);if(p instanceof ServerPlayer sp)WireRoute.cancel(sp);}return InteractionResult.SUCCESS;}return InteractionResult.PASS;
        }
        @Override public InteractionResult useOn(UseOnContext ctx){
            if(ctx.getLevel() instanceof ServerLevel l&&ctx.getPlayer() instanceof ServerPlayer p){
                if(p.isSpectator()||!l.mayInteract(p,ctx.getClickedPos()))return InteractionResult.FAIL;
                WireRoute.click(p,ctx,coax);
            }return InteractionResult.SUCCESS;
        }
    }
    static void clearReel(CompoundTag t){for(String k:List.of("first","dimension","serial"))t.remove(k);}
    static UUID serial(ItemStack s){try{return UUID.fromString(data(s).getStringOr("serial",""));}catch(IllegalArgumentException e){UUID id=UUID.randomUUID();update(s,t->t.putString("serial",id.toString()));return id;}}
}
