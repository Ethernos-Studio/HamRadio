package radio;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import java.math.BigInteger;
import java.util.*;

public final class Device extends BlockEntity {
    static final Map<ServerLevel,Map<BlockPos,Device>> LOADED=new WeakHashMap<>();
    static final int MAX_LINKS=128;
    record Link(BlockPos pos,String serial,long length,int port,List<WireRoute.Node> path) {
        static final Codec<Link> CODEC=RecordCodecBuilder.create(i->i.group(BlockPos.CODEC.fieldOf("pos").forGetter(Link::pos),Codec.STRING.fieldOf("serial").forGetter(Link::serial),Codec.LONG.fieldOf("length").forGetter(Link::length),Codec.INT.optionalFieldOf("port",0).forGetter(Link::port),WireRoute.Node.CODEC.listOf(0,100).optionalFieldOf("path",List.of()).forGetter(Link::path)).apply(i,Link::new));
        Link(BlockPos p,String s,long n){this(p,s,n,0,List.of());}
    }
    private boolean resaveLinks;
    private Link migrateLink(Link x,boolean coax){
        long length=WireRoute.length(worldPosition,x.pos);
        if(x.length!=length||!x.path.isEmpty())resaveLinks=true;
        if(coax&&radio()&&x.length!=length)clearMatch();
        return new Link(x.pos,x.serial,length,x.port,List.of());
    }
    private Link assignLegacyPort(ServerLevel l,Link x){
        if(x.port>=0)return x;
        Device ant=peer(l,x);if(ant==null)return x;
        var bands=RadioCatalog.bands.stream().filter(ant::acceptsBand).toList();
        var assigned=radioLinks().stream().filter(y->y.port>=0).map(Link::port).collect(java.util.stream.Collectors.toSet());
        int next=RadioPorts.free(kind,bands,assigned,assigned.size());
        if(next<0)return x;
        setChanged();return new Link(x.pos,x.serial,x.length,next,List.of());
    }
    public final String kind;
    final RotatorControl rotator;
    public RotatorGeometry.Aim rotatorAim(){return rotator==null?new RotatorGeometry.Aim(0,0):rotator.actual;}
    private RotatorGeometry.Aim fixedAim;
    private long clearanceHz;
    private Set<AntennaGeometry.Cell> fixedClearance=Set.of();
    public RotatorGeometry.Aim fixedAim(){return fixedAim==null?FixedAiming.legacy(facing()):fixedAim;}
    public boolean hasFixedAim(){return fixedAim!=null;}
    void setFixedAim(RotatorGeometry.Aim aim,long hz,Set<AntennaGeometry.Cell> cells){
        fixedAim=aim;clearanceHz=hz;fixedClearance=cells;
        if(level instanceof ServerLevel l)for(Link x:radioLinks()){
            Device radio=peer(l,x);if(radio!=null&&radio.radio()){radio.clearMatch();radio.setChanged();}
        }
    }
    private Set<AntennaGeometry.Cell> fixedClearance(long hz){
        if(clearanceHz!=hz||fixedClearance.isEmpty()){
            fixedClearance=FixedAiming.clearance(kind,hz,fixedAim);clearanceHz=hz;
        }
        return fixedClearance;
    }
    UUID owner, serial=UUID.randomUUID();
    long beaconHz=0;String beaconMsg="EXPHAM";
    long bcastHz=0;String disc="";
    int observeTick;static final int OBS_TOTAL=200;
    final java.util.LinkedHashSet<String> discovered=new java.util.LinkedHashSet<>();
    String lastSpec="";
    static final java.util.Set<String> POWERED_KINDS=java.util.Set.of("beacon_tx","broadcast_station","radio_telescope","space_screen");
    boolean needsPower(){return POWERED_KINDS.contains(kind);}
    boolean shared=true, enabled=true;
    long energy, gen, relayPaidUntil;
    FeBridge.DevicePort fePort;
    public boolean burnt;
    public int dustVisual,bars;
    public boolean switchedOn(){return enabled;}
    long capacity=RadioPhysics.BATTERY_CAPACITY,dustAge,dustTick,scheduledBurn;
    double wetness, matchGamma=-1, matchRe, matchIm, radialDroop=22.5;
    /** 0=V, 1=H, 2=RHCP, 3=LHCP (switchable on new precision Yagis; default RHCP on those). */
    public int polarMode;
    /** Selected output channel (0..3 = A..D) for the passive coax_selector switch block. */
    public int switchCh;
    boolean vectorMatch;
    // Repeater TOT runtime state (not persisted).
    long relayTOTStart, relayTOTBlockUntil, relayInActiveTick;
    final ArrayList<Link> moreRf=new ArrayList<>();
    boolean antennaEndpoint(){return antenna();}
    boolean acceptsBand(RadioCatalog.Band requested){return RadioCatalog.antennaTuned(kind,AntennaPlacement.band(band),requested);}
    boolean canRetune(RadioCatalog.Band requested){
        if(YagiDesign.isKind(kind))return RadioCatalog.compatibleAntenna(kind,requested);
        var current=AntennaPlacement.band(band);
        // A legacy out-of-group tune stays inactive until manually moved to a legal band.
        return RadioCatalog.compatibleAntenna(kind,requested)&&(!RadioCatalog.compatibleAntenna(kind,current)||RadioCatalog.sameDeployment(kind,current,requested));
    }
    record CoaxSwitchPath(Device antenna,long metres,int switches,Link headLink){}
    private Map<String,Device> coaxDeviceMap(ServerLevel l,int maxNodes){
        Map<String,Device> map=new LinkedHashMap<>();
        ArrayDeque<Device> queue=new ArrayDeque<>();
        map.put(serial.toString(),this);queue.add(this);
        while(!queue.isEmpty()&&map.size()<maxNodes){
            Device cur=queue.pollFirst();
            for(Link x:cur.radioLinks()){
                Device p=peer(l,x);if(p==null||p.isRemoved())continue;
                String id=p.serial.toString();
                if(map.containsKey(id))continue;
                map.put(id,p);queue.addLast(p);
                if(map.size()>=maxNodes)break;
            }
        }
        return map;
    }
    private static Map<String,SwitchTopology.Node> topologyNodes(Map<String,Device> map){
        Map<String,SwitchTopology.Node> nodes=new HashMap<>();
        for(var en:map.entrySet()){
            Device d=en.getValue();var links=new ArrayList<SwitchTopology.Link>();
            for(Link l:d.radioLinks())links.add(new SwitchTopology.Link(l.serial(),l.port(),l.length()));
            nodes.put(en.getKey(),new SwitchTopology.Node(en.getKey(),d.kind.equals("coax_selector"),d.enabled&&!d.burnt,d.switchCh,links));
        }
        return nodes;
    }
    /**
     * RF coax endpoints reachable through direct coax and conducted coax_selector paths (selected OUT channels only,
     * multi-hop cascade supported, cycle-safe). RF still follows the switch's selected channel only.
     */
    List<Device> rfNeighborsThroughSwitch(ServerLevel l){
        List<Device> out=new ArrayList<>();if(l==null)return out;
        Map<String,Device> map=coaxDeviceMap(l,512);
        for(String id:SwitchTopology.reachable(topologyNodes(map),serial.toString()).keySet()){
            Device d=map.get(id);if(d!=null&&d!=this)out.add(d);
        }
        return out;
    }
    /** Multi-hop switch paths from this radio to antenna endpoints with physical cable metres and switch hop count. */
    List<CoaxSwitchPath> coaxSwitchPaths(ServerLevel l){
        List<CoaxSwitchPath> out=new ArrayList<>();if(l==null)return out;
        Map<String,Device> map=coaxDeviceMap(l,512);
        for(var r:SwitchTopology.reachable(topologyNodes(map),serial.toString()).values()){
            if(r.switches()<=0)continue;
            Device target=map.get(r.serial());if(target==null||target==this)continue;
            Link head=null;for(Link x:radioLinks())if(x.serial().equals(r.firstPeer())){head=x;break;}
            if(head!=null)out.add(new CoaxSwitchPath(target,r.metres(),r.switches(),head));
        }
        return out;
    }
    /** Control-plane coax neighbours ignoring switch selection so rotators on all OUT channels stay controllable. */
    List<Device> controlNeighborsThroughSwitch(ServerLevel l){
        List<Device> out=new ArrayList<>();if(l==null)return out;
        Map<String,Device> map=coaxDeviceMap(l,256);
        for(String id:SwitchTopology.controlReachable(topologyNodes(map),serial.toString(),256)){
            Device d=map.get(id);if(d!=null&&d!=this)out.add(d);
        }
        return out;
    }
    List<Link> radioLinks(){var x=new ArrayList<Link>();if(rf!=null)x.add(rf);x.addAll(moreRf);return x;}
    void removeRf(String serial){if(rf!=null&&rf.serial.equals(serial))rf=null;moreRf.removeIf(x->x.serial.equals(serial));clearMatch();setChanged();}
    void chargeTo(long value){int old=bars;capacity=WeatherPhysics.wear(energy,value,capacity,energy>0&&value==0?level.getRandom().nextInt(500)+1:1);energy=value;bars=WeatherPhysics.bars(energy,capacity);if(old!=bars)sync();else setChanged();}
    void energyTransferCommitted(){
        if(!battery()){setChanged();return;}
        int next=WeatherPhysics.bars(energy,capacity);
        if(bars>0&&next==0)capacity=WeatherPhysics.wear(1,0,capacity,level.getRandom().nextInt(500)+1);
        if(next!=bars){bars=next;sync();}else setChanged();
    }
    void clean(){dustAge=0;dustTick=level==null?0:level.getGameTime();dustVisual=0;sync();}
    void burn(ServerLevel l){if(burnt)return;burnt=true;l.setBlock(worldPosition,getBlockState().setValue(DeviceBlock.BURNT,true),Block.UPDATE_ALL);clearMatch();display=RadioDisplay.OFF;sync();for(ServerPlayer p:l.players())if((p.getUUID().equals(owner)||distance2(p)<48*48))AntennaPlacement.red(p,getBlockState().getBlock().getName().getString()+" 烧毁  "+worldPosition.toShortString());}
    void repair(){burnt=false;scheduledBurn=0;if(level instanceof ServerLevel l)l.setBlock(worldPosition,getBlockState().setValue(DeviceBlock.BURNT,false),Block.UPDATE_ALL);sync();}
    Tuning tuning;
    private RadioDisplay display=RadioDisplay.OFF;
    public RadioDisplay display(){return display;}
    void refreshDisplay(ServerLevel level){
        var current=RadioDisplay.of(kind,tuning,tuning!=null&&available(level,1));
        if(!display.equals(current)){display=current;sync();}
    }
    String band="";
    public long antennaHz;
    public boolean antennaClear, rotorActive;
    private long rotorEpoch;
    private double rotorAngle;
    public float rotorPhase(long tick,float partial){
        double t=rotorActive?Math.floorMod(tick-rotorEpoch,40)+partial:0;
        return (float)((rotorAngle+9*t)%360);
    }
    BlockPos obstruction;
    boolean tuner;
    long tuneFrequency;
    String tuneAntenna="",tuneBand="";
    void clearMatch(){tuneFrequency=0;matchGamma=-1;vectorMatch=false;tuneBand="";tuneAntenna="";}
    public boolean isRoot(){return primary();}
    /** Public read-only view of the device serial (used by the client renderer as a stable cache key). */
    public java.util.UUID serial(){return serial;}
    void refreshAntenna(boolean update){
        if(!(level instanceof ServerLevel l)||!antenna()||!primary())return;
        DeviceBlock block=(DeviceBlock)getBlockState().getBlock();var b=AntennaPlacement.band(band);boolean tuned=b!=null&&RadioCatalog.compatibleAntenna(kind,b);
        var current=tuned?b:AntennaPlacement.fallback(kind);
        if(band.isEmpty()&&current!=null){band=current.name();tuned=true;setChanged();}
        long hz=current==null?0:RadioCatalog.geometryHz(kind,current,false);
        BlockPos blocked=current==null?worldPosition:rotator!=null?RotatorControl.obstruction(this,l,hz,rotator.actual,null):fixedAim!=null?FixedAiming.obstruction(this,l,fixedClearance(hz),null):AntennaPlacement.first(l,block,worldPosition,facing(),current,false,null,true);
        boolean valid=blocked==null&&current!=null;
        if(valid&&tuned){for(int n=1;n<=block.parts();n++){
            BlockPos q=worldPosition.above(n);if(l.getBlockState(q).isAir())l.setBlock(q,getBlockState().setValue(DeviceBlock.PART,n),Block.UPDATE_ALL);
        }}
        boolean changed=antennaHz!=hz||antennaClear!=(valid&&tuned)||!Objects.equals(obstruction,blocked);antennaHz=hz;antennaClear=valid&&tuned;obstruction=blocked;
        if(update||changed)sync();
    }
    boolean applyAntenna(ServerPlayer p,String newBand,Direction f){
        var b=AntennaPlacement.band(newBand);if(b==null)b=AntennaPlacement.fallback(kind);if(b==null||!canRetune(b))return false;
        var l=p.level();DeviceBlock block=(DeviceBlock)getBlockState().getBlock();long hz=RadioCatalog.geometryHz(kind,b,false);
        BlockPos stop=rotator!=null?RotatorControl.obstruction(this,l,hz,rotator.actual,p):fixedAim!=null
            ?FixedAiming.obstruction(this,l,fixedClearance(hz),p):AntennaPlacement.first(l,block,worldPosition,f,b,false,p,true);
        if(stop!=null){AntennaPlacement.red(p,"天线需要净空："+stop.toShortString());return false;}
        band=b.name();
        for(int n=0;n<=block.parts();n++){BlockPos q=worldPosition.above(n);var old=l.getBlockState(q);if(old.is(block)&&old.getValue(DeviceBlock.PART)==n)l.setBlock(q,old.setValue(DeviceBlock.FACING,f),Block.UPDATE_ALL);}
        for(Link x:radioLinks()){Device radio=peer(l,x);if(radio!=null&&radio.radio()){radio.clearMatch();radio.setChanged();}}
        refreshAntenna(true);return true;
    }
    final List<Link> power=new ArrayList<>();
    Link rf;
    public ItemStack docked=ItemStack.EMPTY;
    Device(BlockPos p,BlockState s){super(HamRadio.DEVICE,p,s);kind=((DeviceBlock)s.getBlock()).kind;rotator=RotatorGeometry.isRotatorFamily(kind)?new RotatorControl():null;polarMode=YagiDesign.isKind(kind)?2:0;var m=RadioCatalog.BY_ID.get(kind);if(m!=null)tuning=new Tuning(m);}
    public Direction facing(){return getBlockState().getValue(DeviceBlock.FACING);}
    boolean primary(){return getBlockState().getValue(DeviceBlock.PART)==0;}
    boolean radio(){return tuning!=null;}
    boolean battery(){return kind.equals("battery");}
    boolean dock(){return kind.equals("handheld_dock");}
    boolean generator(){return kind.equals("solar_panel")||kind.equals("wind_turbine");}
    boolean antenna(){return AntennaGeometry.TYPES.contains(kind);}
    boolean access(ServerPlayer p){return !p.isSpectator()&&(shared||owner==null||owner.equals(p.getUUID()));}
    boolean owns(ServerPlayer p){return owner==null||owner.equals(p.getUUID());}
    static Device at(ServerLevel l,BlockPos p){return l.hasChunkAt(p)&&l.getBlockEntity(p) instanceof Device d&&d.primary()&&!d.isRemoved()?d:null;}
    static Collection<Device> loaded(ServerLevel l){return LOADED.getOrDefault(l,Map.of()).values();}
    Link to(Device d,long n){return new Link(d.getBlockPos(),d.serial.toString(),n);}
    static Device peer(ServerLevel l,Link link){if(link==null)return null;Device d=at(l,link.pos);return d!=null&&d.serial.toString().equals(link.serial)?d:null;}
    @Override public void setRemoved(){if(level instanceof ServerLevel l){var a=LOADED.get(l);if(a!=null)a.remove(worldPosition,this);}super.setRemoved();}
    void sync(){setChanged();if(level instanceof ServerLevel l)l.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);}
    static String tag(String s){return s!=null&&s.startsWith("[HMR]")?s:"[HMR] "+s;}
    static void message(ServerPlayer p,String s){p.sendOverlayMessage(Component.literal(tag(s)));}
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    @Override public CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider p){return saveWithoutMetadata(p);}
    @Override protected void loadAdditional(ValueInput i){
        super.loadAdditional(i);serial=uuid(i.getStringOr("serial",""),serial);owner=uuid(i.getStringOr("owner",""),null);
        capacity=Math.clamp(i.getLongOr("capacity",RadioPhysics.BATTERY_CAPACITY),500,RadioPhysics.BATTERY_CAPACITY);energy=Math.clamp(i.getLongOr("energy",0),0,capacity);bars=WeatherPhysics.bars(energy,capacity);burnt=i.getBooleanOr("burnt",false);scheduledBurn=i.getLongOr("scheduled_burn",0);dustAge=Math.clamp(i.getLongOr("dust_age",0),0,336000);dustTick=i.getLongOr("dust_tick",0);dustVisual=WeatherPhysics.dustLevel(dustAge);wetness=Math.clamp(i.getDoubleOr("wetness",0),0,1);matchGamma=i.getDoubleOr("match_gamma",-1);vectorMatch=i.getBooleanOr("match_vector",false);matchRe=i.getDoubleOr("match_re",0);matchIm=i.getDoubleOr("match_im",0);shared=i.getBooleanOr("shared",true);enabled=i.getBooleanOr("enabled",true);
        if(rotator!=null){var t=i.read("rotator",CompoundTag.CODEC);if(t.isPresent())rotator.load(t.get());}
        fixedAim=FixedAiming.supports(kind)&&i.getBooleanOr("fixed_aim",false)?FixedAiming.angles(i.getDoubleOr("fixed_az",0),i.getDoubleOr("fixed_el",0)):null;
        fixedClearance=Set.of();
        antennaHz=i.getLongOr("antenna_geometry_hz",0);antennaClear=i.getBooleanOr("antenna_clear",false);rotorActive=i.getBooleanOr("rotor_active",false);rotorEpoch=i.getLongOr("rotor_epoch",0);rotorAngle=i.getDoubleOr("rotor_angle",0);
        if(needsPower()){beaconHz=i.getLongOr("beacon_hz",0);beaconMsg=i.getStringOr("beacon_msg","EXPHAM");bcastHz=i.getLongOr("bcast_hz",0);disc=i.getStringOr("disc","");observeTick=Math.clamp(i.getIntOr("observe_tick",0),0,OBS_TOTAL);
            discovered.clear();for(var dt:i.listOrEmpty("discovered",net.minecraft.nbt.CompoundTag.CODEC))try{discovered.add(dt.getStringOr("id",""));}catch(RuntimeException ignored){}}
        tuner=i.getBooleanOr("tuner_installed",false);tuneFrequency=i.getLongOr("tuner_frequency",0);tuneAntenna=i.getStringOr("tuner_antenna","");tuneBand=i.getStringOr("tuner_band","");radialDroop=Math.clamp(i.getDoubleOr("radial_droop",22.5),10,45);
        polarMode=YagiDesign.isKind(kind)?Math.clamp(i.getIntOr("polar_mode",2),0,3):0;switchCh=Math.clamp(i.getIntOr("switch_ch",0),0,3);
        band=i.getStringOr("band",kind.equals("portable_hf")?"20 m":"");moreRf.clear();for(Link x:i.listOrEmpty("additional_rf",Link.CODEC)){if(x.length>0&&moreRf.size()<8)moreRf.add(migrateLink(x,true));} rf=i.read("rf",Link.CODEC).map(x->migrateLink(x,true)).orElse(null);power.clear();for(Link x:i.listOrEmpty("power",Link.CODEC)){if(x.length>0&&power.size()<MAX_LINKS)power.add(migrateLink(x,false));}
        docked=i.read("docked",ItemStack.CODEC).filter(s->s.getItem() instanceof GearItems.Handheld).orElse(ItemStack.EMPTY);
        display=new RadioDisplay(i.getLongOr("screen_a",0),i.getLongOr("screen_b",0));
        var m=RadioCatalog.BY_ID.get(kind);if(m!=null)tuning=Tuning.read(i.read("tuning",CompoundTag.CODEC).orElseGet(CompoundTag::new),m);
    }
    @Override protected void saveAdditional(ValueOutput o){
        super.saveAdditional(o);o.putString("serial",serial.toString());if(owner!=null)o.putString("owner",owner.toString());o.putLong("energy",energy);
        o.putBoolean("burnt",burnt);if(scheduledBurn>0)o.putLong("scheduled_burn",scheduledBurn);if(battery())o.putLong("capacity",capacity);if(kind.equals("solar_panel")){o.putLong("dust_age",dustAge);o.putLong("dust_tick",dustTick);}if(antennaEndpoint()){o.putDouble("wetness",wetness);o.putDouble("radial_droop",radialDroop);}if(matchGamma>=0)o.putDouble("match_gamma",matchGamma);if(!moreRf.isEmpty()){var rs=o.list("additional_rf",Link.CODEC);for(Link x:moreRf)rs.add(x);}
        o.putBoolean("shared",shared);o.putBoolean("enabled",enabled);if(kind.equals("coax_selector"))o.putInt("switch_ch",switchCh);o.putString("band",band);if(rf!=null)o.store("rf",Link.CODEC,rf);
        if(rotator!=null)o.store("rotator",CompoundTag.CODEC,rotator.tag());
        if(fixedAim!=null){o.putBoolean("fixed_aim",true);o.putDouble("fixed_az",fixedAim.az());o.putDouble("fixed_el",fixedAim.el());}
        if(antenna()){o.putLong("antenna_geometry_hz",antennaHz);o.putBoolean("antenna_clear",antennaClear);if(YagiDesign.isKind(kind))o.putInt("polar_mode",polarMode);}
        if(kind.equals("wind_turbine")){o.putBoolean("rotor_active",rotorActive);o.putLong("rotor_epoch",rotorEpoch);o.putDouble("rotor_angle",rotorAngle);}
        if(needsPower()){o.putLong("beacon_hz",beaconHz);o.putString("beacon_msg",beaconMsg);o.putLong("bcast_hz",bcastHz);o.putString("disc",disc);o.putInt("observe_tick",observeTick);
            if(!discovered.isEmpty()){var dl=o.list("discovered",net.minecraft.nbt.CompoundTag.CODEC);for(var g:discovered){var dt=new net.minecraft.nbt.CompoundTag();dt.putString("id",g);dl.add(dt);}}}
        if(tuner)o.putBoolean("tuner_installed",true);
        if(vectorMatch){o.putBoolean("match_vector",true);o.putDouble("match_re",matchRe);o.putDouble("match_im",matchIm);}
        if(tuneFrequency>0){o.putLong("tuner_frequency",tuneFrequency);o.putString("tuner_antenna",tuneAntenna);o.putString("tuner_band",tuneBand);}
        if(!power.isEmpty()){var list=o.list("power",Link.CODEC);for(Link x:power)list.add(x);}
        if(tuning!=null){o.store("tuning",CompoundTag.CODEC,tuning.tag());o.putLong("screen_a",display.primary());o.putLong("screen_b",display.secondary());}if(!docked.isEmpty())o.store("docked",ItemStack.CODEC,docked);
    }
    static UUID uuid(String s,UUID fallback){try{return UUID.fromString(s);}catch(IllegalArgumentException e){return fallback;}}
    @Override public void preRemoveSideEffects(BlockPos p,BlockState state){
        super.preRemoveSideEffects(p,state);
        if(primary()&&level instanceof ServerLevel l){if(tuner){Block.popResource(l,p,new ItemStack(HamRadio.ITEMS.get("antenna_tuner")));tuner=false;}if(!docked.isEmpty()){Block.popResource(l,p,docked);docked=ItemStack.EMPTY;}for(Link x:List.copyOf(power)){Device other=peer(l,x);if(other!=null){other.power.removeIf(y->y.serial.equals(serial.toString()));other.setChanged();}}
            for(Link x:radioLinks()){Device o=peer(l,x);if(o!=null)o.removeRf(serial.toString());}}
    }
    static void tick(Level level,BlockPos p,BlockState s,Device d){
        if(!(level instanceof ServerLevel l))return;
        if(!d.primary()){
            if(l.getGameTime()%40!=0)return;BlockPos r=DeviceBlock.root(l,p);if(l.hasChunkAt(r)&&at(l,r)==null)l.removeBlock(p,false);return;
        }
        LOADED.computeIfAbsent(l,k->new LinkedHashMap<>()).put(p,d);
        if(d.scheduledBurn>0&&l.getGameTime()>=d.scheduledBurn){d.scheduledBurn=0;d.burn(l);d.setChanged();}
        if(d.rotator!=null)d.rotator.step(l,d);
        if(d.kind.equals("radio_telescope")&&d.observeTick>0){
            if(d.consume(l,1)){d.observeTick++;if(d.observeTick>=OBS_TOTAL){d.observeTick=0;RadioServer.telescopeComplete(d);}}
            else{d.observeTick=0;d.sync();}
        }
        if(l.getGameTime()%20!=0){if(d.generator()||d.battery())FeBridge.pushReborn(l,d);return;}
        if(d.burnt!=d.getBlockState().getValue(DeviceBlock.BURNT)) l.setBlock(p,d.getBlockState().setValue(DeviceBlock.BURNT,d.burnt),Block.UPDATE_CLIENTS);
        if(d.power.removeIf(x->l.hasChunkAt(x.pos)&&peer(l,x)==null&&TowerB2Bridge.rotatorForLink(l,x)==null))d.setChanged();
        if(d.rf!=null&&l.hasChunkAt(d.rf.pos)&&peer(l,d.rf)==null&&TowerB2Bridge.rotatorForLink(l,d.rf)==null){d.rf=null;d.setChanged();}
        if(d.moreRf.removeIf(x->l.hasChunkAt(x.pos)&&peer(l,x)==null&&TowerB2Bridge.rotatorForLink(l,x)==null))d.setChanged();
        if(d.resaveLinks){d.resaveLinks=false;d.setChanged();}
        if(d.radio()){
            if(d.rf!=null)d.rf=d.assignLegacyPort(l,d.rf);
            d.moreRf.replaceAll(x->d.assignLegacyPort(l,x));
        }
        if(d.antenna())d.refreshAntenna(false);
        if(d.antennaEndpoint()){double target=l.isRaining()&&l.canSeeSky(p.above((int)Math.ceil((d.rotator==null?FixedAiming.highest(d.kind,d.antennaHz,d.fixedAim()):RotatorGeometry.highest(d.kind,d.antennaHz,d.rotator.actual)))))?1:0;d.wetness+=(target-d.wetness)*.022;d.setChanged();}
        if(d.kind.equals("solar_panel")){long now=l.getGameTime();long elapsed=d.dustTick==0?20:Math.max(0,now-d.dustTick);d.dustTick=now;d.dustAge=Math.min(336000,d.dustAge+Math.min(336000,elapsed));int stage=WeatherPhysics.dustLevel(d.dustAge);if(stage!=d.dustVisual){d.dustVisual=stage;d.sync();}else d.setChanged();}
        if(d.radio())d.refreshDisplay(l);
        if(!d.enabled||d.burnt){d.gen=0;d.rotor(false);return;}
        if(d.generator())d.generate(l);
        if(d.generator()||d.battery()){FeBridge.push(l,d);FeBridge.pushReborn(l,d);}
        if(d.dock()&&!d.docked.isEmpty()){
            var selectors=d.docked.get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
            if(selectors==null||selectors.strings().size()<23){GearItems.refreshScreen(d.docked);d.sync();}
            long n=Math.min(90,GearItems.capacity(d.docked)-GearItems.charge(d.docked));if(n>0&&d.consume(l,n)){long current=GearItems.charge(d.docked);GearItems.update(d.docked,t->t.putLong("energy",current+n));if(current==0){GearItems.refreshScreen(d.docked);d.sync();}else d.setChanged();}
        }
        if(d.radio())d.consume(l,2);
    }
    private void generate(ServerLevel l){
        boolean sun=kind.equals("solar_panel"); BlockPos sky=worldPosition.above(sun?2:5);
        long amount=0;
        if(l.dimensionType().hasSkyLight() && l.canSeeSky(sky) && AntennaPlacement.roof(l,worldPosition,facing(),kind)==null && (!sun||RadioPhysics.daylight(l.getDefaultClockTime())))
            amount=Math.max(0,Math.round((sun?(l.isThundering()?15:l.isRaining()?30:85)*WeatherPhysics.dust(dustAge/24000.0):45+(l.isThundering()?37:l.isRaining()?24:0)+Math.clamp((sky.getY()-64)/5,0,55))+WeatherPhysics.fluctuation(l.getGameTime(),worldPosition.hashCode())));
        gen=amount;rotor(!sun&&amount>0);
        for(Link x:power){Device b=peer(l,x);if(b==null||!b.battery()||!b.enabled||amount<=0)continue;
            long g=RadioPhysics.charge(b.energy,amount,x.length,b.capacity);
            if(g>0){b.chargeTo(b.energy+g);amount-=Math.min(amount,RadioPhysics.draw(g,x.length));}
        }
        energy=Math.min(FeBridge.capacity(this),energy+amount);setChanged();
    }
    void rotor(boolean active){if(kind.equals("wind_turbine")&&rotorActive!=active&&level!=null){long now=level.getGameTime();rotorAngle=rotorPhase(now,0);rotorEpoch=now;rotorActive=active;sync();}}
    boolean available(ServerLevel l,long cost){return consume(l,cost,false);}
    boolean consume(ServerLevel l,long cost){return consume(l,cost,true);}
    private boolean consume(ServerLevel l,long cost,boolean perform){
        if(!enabled||burnt)return false;
        long local=Math.min(energy,cost);
        if(local==cost){if(perform){energy-=cost;setChanged();}return true;}
        for(Link x:power){Device b=peer(l,x);if(b==null||!b.battery()||!b.enabled)continue;
            long need=RadioPhysics.draw(cost-local,x.length);if(b.energy>=need){if(perform){energy-=local;setChanged();b.chargeTo(b.energy-need);}return true;}
        }return false;
    }
    double distance2(ServerPlayer p){return p.position().add(0,.5,0).distanceToSqr(Vec3.atCenterOf(worldPosition));}
    String info(ServerLevel l){
        if(battery())return "储能 "+energy+" / "+capacity+" FE";
        if(kind.equals("coax_selector"))return "公共端 IN 导通至通道 "+("ABCD".charAt(switchCh))+"（无源切换，插损约 0.15 dB）";
        if(generator())return "发电 "+gen+" FE/秒"+(kind.equals("solar_panel")?"  积灰效率 "+Math.round(100*WeatherPhysics.dust(dustAge/24000.0))+"%":"");
        if(kind.equals("beacon_tx"))return "信标 "+(beaconHz>0?String.format(java.util.Locale.ROOT,"%.3f MHz",beaconHz/1e6):"未设频率")+" · 报文 "+beaconMsg;
        if(kind.equals("broadcast_station"))return "广播 "+(bcastHz>0?String.format(java.util.Locale.ROOT,"%.3f MHz",bcastHz/1e6):"未设频率")+" · "+(disc.isEmpty()?"未放入唱片":"正在播放 "+disc);
        if(kind.equals("radio_telescope"))return "射电望远镜 · 已发现脉冲星 "+discovered.size()+" / 3"+(observeTick>0?"  观测中 "+(observeTick*100/OBS_TOTAL)+"%":"");
        if(kind.equals("space_screen"))return "空间天气屏";
        if(antennaEndpoint())return (band.isEmpty()?"未调谐":"谐振 "+band)+(obstruction==null?"":"  受阻："+obstruction.toShortString()+"（接线保留）")+("160 m".equals(band)&&!kind.equals("inverted_v_160")?"  请切回兼容短波，或使用 160 m 专用倒 V（接线保留）":"");
        return (available(l,1)?"已供电":"未供电")+(dock()?"  "+(docked.isEmpty()?"空座":docked.getHoverName().getString()):"");
    }
    static boolean powerMatch(Device a, Device b){return a.battery()&&(b.radio()||b.dock()||b.generator()||b.needsPower())||b.battery()&&(a.radio()||a.dock()||a.generator()||a.needsPower());}
}
