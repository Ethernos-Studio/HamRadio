package radio;

import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import team.reborn.energy.api.base.SimpleEnergyStorage;

final class EnergySelfTest {
    private static final class TestPort extends FeBridge.Port {
        private long value;private final long cap;private int commits;
        TestPort(long value,long cap){this.value=value;this.cap=cap;}
        @Override public long getAmount(){return value;}
        @Override public long getCapacity(){return cap;}
        @Override void store(long v){value=v;}
        @Override protected void onFinalCommit(){commits++;}
    }
    static void run(){
        var a=new TestPort(100,150);var b=new TestPort(10,55);
        try(var tx=Transaction.openOuter()){
            check(a.extract(45,tx)==45&&b.insert(65,tx)==45,"first direction, FE counts and destination capacity");
            try(var nested=tx.openNested()){check(a.insert(20,nested)==20,"nested transfer");}
            check(a.getAmount()==55&&b.getAmount()==55,"rollback nested transfer");tx.commit();
        }
        check(a.getAmount()+b.getAmount()==110&&a.commits==1&&b.commits==1,"final commit conserves FE");
        try(var tx=Transaction.openOuter()){check(b.extract(55,tx)==55&&a.insert(55,tx)==55,"reverse direction");}
        check(a.getAmount()==55&&b.getAmount()==55&&a.commits==1&&b.commits==1,"outer rollback conserves FE, no side effects");
        try(var tx=Transaction.openOuter()){check(b.extract(20,tx)==20&&a.insert(20,tx)==20,"reverse transfer");tx.commit();}
        check(a.getAmount()==75&&b.getAmount()==35&&RadioPhysics.draw(30,100)>30,"bidirectional commit preserves total and existing line loss");
        externalPorts();
    }
    private static void externalPorts(){
        // Real Team Reborn storage API, including direction limits as used by machine ports.
        var source=new SimpleEnergyStorage(6000,0,32);
        source.amount=5000;
        var radio=new TestPort(200,3000);
        check(FeBridge.transfer(null,radio,500,null)==0,"missing side has no transfer");
        check(FeBridge.transfer(radio,radio,500,null)==0,"cannot transfer to own port");
        try(var tx=Transaction.openOuter()){
            check(FeBridge.transfer(source,radio,80,tx)==32,"external low-tier port limits extraction");
        }
        check(source.amount==5000&&radio.getAmount()==200&&radio.commits==0,"cancelled transfer restores both ports");
        check(FeBridge.transfer(source,radio,80,null)==32&&source.amount==4968&&radio.getAmount()==232,"external low-tier transfer conserves FE");
        var battery=new TestPort(2000,2200);
        for(int rate:new int[]{32,128,512,2048,8192}){
            var machine=new SimpleEnergyStorage(100,rate,0);
            long before=battery.getAmount();
            long amount=Math.min(rate,FeBridge.REBORN_TICK_LIMIT);
            check(FeBridge.transfer(battery,machine,FeBridge.REBORN_TICK_LIMIT,null)==amount&&battery.getAmount()==before-amount,"direct machine respects configured input rate "+rate);
            check(FeBridge.transfer(battery,machine,FeBridge.REBORN_TICK_LIMIT,null)==Math.min(rate,100-amount),"destination limits FE by remaining capacity "+rate);
            check(FeBridge.transfer(machine,radio,80,null)==0,"input-only side cannot power radio");
        }
        var cable=net.minecraft.resources.Identifier.parse("techreborn:cable");
        var furnace=net.minecraft.resources.Identifier.parse("techreborn:electric_furnace");
        check(!FeBridge.allowsPush(cable,false)&&!FeBridge.allowsPush(cable,true),"native network owns both cable directions");
        check(!FeBridge.allowsPush(furnace,false)&&FeBridge.allowsPush(furnace,true),"direct Tech Reborn machine uses per-tick transfer only");
        check(FeBridge.allowsPush(null,false)&&!FeBridge.allowsPush(null,true),"legacy schedule unchanged for other ports");
    }
    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
}
