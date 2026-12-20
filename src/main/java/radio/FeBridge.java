package radio;

import net.fabricmc.fabric.api.transfer.v1.transaction.*;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import team.reborn.energy.api.*;

/** Standard Fabric FE exchange. Transfer amounts use the same integral units as existing saves. */
final class FeBridge {
    static final long LEGACY_TRANSFER_LIMIT=1600;
    static final long REBORN_TICK_LIMIT=LEGACY_TRANSFER_LIMIT/20;
    private static boolean rebornPresent;
    static void register(){
        EnergyStorage.SIDED.registerForBlockEntity((d,side)->d.isRoot()&&(d.battery()||d.generator()||d.radio()||d.dock())?port(d):null,HamRadio.DEVICE);
        for(var item:HamRadio.ITEMS.values())if(item instanceof GearItems.Handheld)EnergyStorage.ITEM.registerForItems(ItemPort::new,item);
        var loader=FabricLoader.getInstance();
        rebornPresent=loader.isModLoaded("techreborn")||loader.isModLoaded("reborncore");
    }
    private static DevicePort port(Device d){if(d.fePort==null)d.fePort=new DevicePort(d);return d.fePort;}
    static long capacity(Device d){return d.battery()?d.capacity:d.generator()?1200:8000;}
    static void push(ServerLevel level,Device d){
        push(level,d,false);
    }
    static void pushReborn(ServerLevel level,Device d){
        if(rebornPresent)push(level,d,true);
    }
    static boolean allowsPush(Identifier id,boolean rebornTick){
        boolean reborn=id!=null&&(id.getNamespace().equals("techreborn")||id.getNamespace().equals("reborncore"));
        // Tech Reborn cables already perform their own tier-limited extraction and insertion.
        return reborn==rebornTick&&!(reborn&&id.getNamespace().equals("techreborn")&&id.getPath().equals("cable"));
    }
    private static void push(ServerLevel level,Device d,boolean rebornTick){
        if(d.energy<=0||!d.enabled||d.burnt)return;
        long remaining=Math.min(rebornTick?REBORN_TICK_LIMIT:LEGACY_TRANSFER_LIMIT,d.energy);var from=port(d);
        for(var side:Direction.values()){
            var pos=d.getBlockPos().relative(side);if(!level.hasChunkAt(pos))continue;
            if(rebornPresent){
                var entity=level.getBlockEntity(pos);
                var id=entity==null?null:BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
                if(!allowsPush(id,rebornTick))continue;
            }
            var to=EnergyStorage.SIDED.find(level,pos,side.getOpposite());
            if(d.battery()&&to instanceof DevicePort p&&p.d.battery())continue;
            remaining-=transfer(from,to,remaining,null);
            if(remaining==0)break;
        }
    }
    static long transfer(EnergyStorage from,EnergyStorage to,long remaining,TransactionContext tx){
        if(from==null||to==null||from==to||remaining<=0||!from.supportsExtraction()||!to.supportsInsertion())return 0;
        return EnergyStorageUtil.move(from,to,remaining,tx);
    }
    static final class DevicePort extends Port {
        final Device d;
        DevicePort(Device d){this.d=d;}
        @Override public boolean supportsInsertion(){return d.enabled&&!d.burnt&&!d.generator();}
        @Override public boolean supportsExtraction(){return d.enabled&&!d.burnt&&(d.generator()||d.battery());}
        @Override public long getAmount(){return d.energy;}
        @Override public long getCapacity(){return capacity(d);}
        @Override void store(long value){d.energy=value;}
        @Override protected void onFinalCommit(){d.energyTransferCommitted();}
    }
    abstract static class Port extends SnapshotParticipant<Long> implements EnergyStorage {
        abstract void store(long value);
        @Override protected Long createSnapshot(){return getAmount();}
        @Override protected void readSnapshot(Long value){store(value);}
        @Override public long insert(long limit,TransactionContext tx){
            long n=supportsInsertion()?Math.max(0,Math.min(limit,getCapacity()-getAmount())):0;
            if(n>0){updateSnapshots(tx);store(getAmount()+n);}return n;
        }
        @Override public long extract(long limit,TransactionContext tx){
            long n=supportsExtraction()?Math.max(0,Math.min(limit,getAmount())):0;
            if(n>0){updateSnapshots(tx);store(getAmount()-n);}return n;
        }
    }
    private static final class ItemPort implements EnergyStorage {
        private final ContainerItemContext ctx;
        ItemPort(ItemStack ignored,ContainerItemContext ctx){this.ctx=ctx;}
        @Override public boolean supportsExtraction(){return false;}
        @Override public long extract(long max,TransactionContext tx){return 0;}
        @Override public long insert(long limit,TransactionContext tx){
            ItemStack stack=ctx.getItemVariant().toStack();if(!(stack.getItem() instanceof GearItems.Handheld)||ctx.getAmount()!=1)return 0;
            long old=GearItems.charge(stack),n=Math.max(0,Math.min(limit,GearItems.capacity(stack)-old));if(n==0)return 0;
            GearItems.update(stack,t->t.putLong("energy",old+n));GearItems.refreshScreen(stack);
            try(var nested=tx.openNested()){
                if(ctx.extract(ctx.getItemVariant(),1,nested)!=1||ctx.insert(ItemVariant.of(stack),1,nested)!=1)return 0;
                nested.commit();return n;
            }
        }
        @Override public long getAmount(){return ctx.getAmount()==1?GearItems.charge(ctx.getItemVariant().toStack()):0;}
        @Override public long getCapacity(){return ctx.getAmount()==1?GearItems.capacity(ctx.getItemVariant().toStack()):0;}
    }
    private FeBridge(){}
}
