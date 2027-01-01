package radio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import radio.RadioCatalog.*;
import radio.tower.rotator.TowerRotatorBlockEntity;
import radio.audio.ChannelRules;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.LoggerFactory;

final class RadioServer {
    static final Gson JSON=new GsonBuilder().disableHtmlEscaping().create();
    static final Map<UUID,Session> sessions=new HashMap<>();
    enum Origin{HAND,MIC,BLOCK}
    static final class Session {
        final Origin origin;
        final InteractionHand hand;
        final BlockPos pos;
        final String dim;
        final UUID serial;
        long txUntil,openAt,lastControl,lastText,lastFrameTick,chargedTick,heardAt;
        int frames,controls;
        boolean cw,streamCw,aprsWide,sstvHold,cwHold;
        long audioSlot=Long.MIN_VALUE,rxTailUntil;
        boolean audioListen;
        final Map<UUID,Long> relayListeners=new HashMap<>();
        long heartbeat;
        double paHeat,alcOverdrive;long lastHeatTick=Long.MIN_VALUE,totStart=Long.MIN_VALUE;boolean paWarned;
        double rxDesense;
        boolean wantSpectrum;
        double overload;long overloadAt;
        long satCompOffsetHz;
        long lastAudioStateKey=Long.MIN_VALUE;
        Boolean dwRestoreMain;
        boolean satTxActive, pttPrepared;
        long qsoLastQuery=-100, qsoLastExport=-1000;
        long qsoLastAt, qsoEmeLastAt;
        String qsoLastPeer;
        double signal=-160,snr=-60;
        long heardHz;Mode heardMode;
        String budget="尚无信号";
        ReceiverNoise.Parts noiseBudget;
        final ArrayDeque<String> log=new ArrayDeque<>();
        final ArrayDeque<Ft8Rx> ft8=new ArrayDeque<>();
        Pending pending;
        boolean ft8Auto, ftRrr, ft8Called;
        long lastAutoReplyTick = -300, exchangeUntil;
        String autoTarget = "";
        final Map<String, Long> ft8Seen = new HashMap<>();
        void clearExchange(){autoTarget="";ft8Called=false;exchangeUntil=0;}
        String ft8State="",gridNotice="";
        int gridSaved;
        boolean receiveFt8(Ft8Rx message,long now){
            ft8Seen.values().removeIf(time->now-time>=300);
            String key=message.sender+"|"+message.text;
            if(ft8Seen.containsKey(key))return false;
            if(ft8Seen.size()>=128)ft8Seen.remove(ft8Seen.keySet().iterator().next());
            ft8Seen.put(key,now);
            if(ft8.size()>=24)ft8.removeFirst();
            ft8.addLast(message);
            return true;
        }
        boolean background;
        String rotator="";int rotBrowse;
        long tuneUntil;String tuneState="";
        
        final Set<UUID> listeners=new HashSet<>();
        Session(Origin o,InteractionHand h,BlockPos p,ServerLevel l,UUID serial){origin=o;hand=h;pos=p;dim=l.dimension().identifier().toString();this.serial=serial;openAt=l.getGameTime();heartbeat=openAt;}
        void log(String s){if(log.size()>=12)log.removeFirst();log.addLast(s);}
    }
    record Endpoint(ServerPlayer player,Device device,ItemStack stack,Model model,Tuning t,Session session){
        ServerLevel level(){return player.level();}
        record RfRoute(Device antenna,long metres,Device.Link headLink){}
        Device.Link fixedLink(long hz,boolean tx){return rfRoute(hz,tx).headLink();}
        RfRoute rfRoute(long hz,boolean tx){
            if(device==null||device.burnt)return new RfRoute(null,0,null);
            var b=RadioCatalog.band(hz);Device.Link best=null,bestHead=null;Device bestAnt=null;long bestMetres=0;int priority=-1;
            for(var x:device.radioLinks()){
                Device ant=Device.peer(level(),x);
                if(ant!=null&&ant.kind.equals("coax_selector"))continue; // handled via SwitchTopology paths below
                if(ant==null){
                    var rot=TowerB2Bridge.rotatorForLink(level(),x);
                    if(rot==null)continue;
                    rot.refreshTower(level(),false);
                    if(!rot.enabled()||!rot.structureOk()||rot.antennaType()==null||!rot.antennaType().acceptsBand(b)||!TowerB2Bridge.portAllows(device,x,b,tx))continue;
                    if(1>priority){best=x;priority=1;bestAnt=null;bestMetres=x.length();bestHead=x;}
                    continue;
                }
                if(!ant.antennaEndpoint()||ant.burnt||!ant.enabled||ant.antenna()&&!ant.antennaClear||!ant.acceptsBand(b))continue;
                if(!RadioPorts.accepts(device.kind,x.port(),b,tx))continue;
                int rank=ant.rotator==null?0:(ant.rotator.mode==RotatorControl.Mode.SATELLITE||ant.rotator.mode==RotatorControl.Mode.MOON)?3:ant.serial.toString().equals(session.rotator)?2:1;
                if(rank>priority||rank==priority&&x.length()<bestMetres){best=x;priority=rank;bestAnt=ant;bestMetres=x.length();bestHead=x;}
            }
            for(var sp:device.coaxSwitchPaths(level())){
                Device target=sp.antenna();
                if(target==null||!target.antennaEndpoint()||target.burnt||!target.enabled||target.antenna()&&!target.antennaClear||!target.acceptsBand(b))continue;
                if(!RadioPorts.accepts(device.kind,sp.headLink().port(),b,tx))continue;
                long metres=sp.metres()+sp.switches()*switchExtraMetres(hz);
                int rank=target.rotator==null?0:(target.rotator.mode==RotatorControl.Mode.SATELLITE||target.rotator.mode==RotatorControl.Mode.MOON)?3:target.serial.toString().equals(session.rotator)?2:1;
                if(rank>priority||rank==priority&&metres<bestMetres){best=sp.headLink();priority=rank;bestAnt=target;bestMetres=metres;bestHead=sp.headLink();}
            }
            return new RfRoute(bestAnt,bestMetres,bestHead!=null?bestHead:best);
        }
        Device fixed(){return rfRoute(t.txHz(),true).antenna();}
        TowerRotatorBlockEntity towerRotator(){RfRoute rt=rfRoute(t.txHz(),true);return device==null||rt.antenna()!=null||rt.headLink()==null?null:TowerB2Bridge.rotatorForLink(level(),rt.headLink());}
        TunerMatch.Reflection vector(){Device a=fixed();if(a==null){var rot=towerRotator();return rot==null?null:TowerB2Bridge.vector(this,rot);}var b=RadioCatalog.resonant(a.band);if(b==null)return null;
            long hz=t.txHz();long resonance=RadioCatalog.antennaGroup(b).equals("UV")&&RadioCatalog.band(hz)!=null?RadioCatalog.band(hz).home():RadioCatalog.geometryFrequency(b,false);
            int count=0;BlockPos root=a.getBlockPos();int ground=0;for(int i=1;i<=12;i++){var q=root.below(i);if(level().getBlockState(q).canOcclude())break;ground++;}
            for(var q:BlockPos.betweenClosed(root.offset(-1,2,-1),root.offset(1,4,1)))if(level().getBlockState(q).is(net.minecraft.world.level.block.Blocks.IRON_BLOCK)||level().getBlockState(q).is(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("copper_block"))))count++;
            var z=TunerMatch.impedance(a.kind,hz,resonance,ground+AntennaGeometry.height(a.kind,b.home()),a.wetness,count/12.0,a.radialDroop);
            long metres=rfRoute(hz,true).metres();return TunerMatch.vector(z,RadioPhysics.coax(hz/1e6,metres),hz,metres);}
        double reflection(){var v=vector();return v==null?1:v.magnitude();}
        double txReflection(){
            if(device!=null)return inputGamma();
            String a=GearItems.ant(stack);long hz=t.txHz();var b=RadioCatalog.band(hz);
            if(!RadioCatalog.compatibleAntenna(a,b))return Double.NaN;
            return TunerMatch.gamma(TunerMatch.impedance(a,hz,b.home(),1.5,0,0));
        }
        double tunerInsertion(){
            if(device==null||tunerLimit()<=0||!tuneMemory()||!matched())return 1.0;
            return Math.pow(10,-TunerMatch.tunerLossDb(TunerMatch.swr(device.matchGamma))/10);
        }
        double radiationEff(){
            if(!shortAntennaLoss)return 1.0;
            String kind;double wet=0;
            if(device!=null){Device a=fixed();if(a==null)return 1.0;kind=a.kind;wet=a.wetness;}
            else {kind=GearItems.ant(stack);if(!kind.equals("portable_hf"))return 1.0;}
            var band=RadioCatalog.band(t.txHz());if(band==null)return 1.0;
            long resonance=RadioCatalog.geometryFrequency(t.txHz());
            return TunerMatch.radiationEfficiency(kind,t.txHz(),resonance,wet);
        }
        double watts(){
            double watts=model.watts(t.txHz(),t.mode,t.power),gamma=txReflection();
            return watts*(Double.isNaN(gamma)?1:Instrument.foldback(TunerMatch.swr(gamma)))*tunerInsertion()*radiationEff()*TxQuality.thermalScale(session.paHeat);
        }
        double swr(){return TunerMatch.swr(reflection());}
        double tunerLimit(){return device==null?0:RadioTuners.limit(model,device.tuner,t.txHz());}
        private boolean tuneMemory(){return device!=null&&device.tuneFrequency>0&&Math.abs(t.txHz()-(t.satDopplerAuto?session.satCompOffsetHz:0)-device.tuneFrequency)<=Math.max(500,device.tuneFrequency/500);}
        boolean matched(){var a=fixed();double limit=tunerLimit();
            if(a==null){var rot=towerRotator();return rot!=null&&limit>0&&tuneMemory()&&TowerB2Bridge.rotatorMatchesTune(this,rot)&&swr()<=limit&&TunerMatch.swr(inputGamma())<=1.5;}
            return a!=null&&limit>0&&tuneMemory()&&a.serial.toString().equals(device.tuneAntenna)&&a.band.equals(device.tuneBand)&&swr()<=limit&&TunerMatch.swr(inputGamma())<=1.5;}
        double inputGamma(){var v=vector();if(v==null)return 1;
            if(!tuneMemory()||tunerLimit()<=0)return v.magnitude();
            var a=fixed();boolean mem=a!=null?a.serial.toString().equals(device.tuneAntenna)&&a.band.equals(device.tuneBand):TowerB2Bridge.rotatorMatchesTune(this,towerRotator());
            if(!mem||TunerMatch.swr(v.magnitude())>tunerLimit())return v.magnitude();
            return device.vectorMatch?v.referencedTo(new TunerMatch.Reflection(device.matchRe,device.matchIm)).magnitude():Math.min(1,Math.abs(v.magnitude()-device.matchGamma)+.021);
        }
        boolean permittedTx(){long hz=t.txHz();if(!model.allowed(hz,t.currentMode())||site(hz,true)==null||!hasPower(1))return false;
            return RadioTuners.couplerAllows(RadioCatalog.hf(hz),matched(),RadioCatalog.hf(hz)?swr():1);}
        boolean tune(){
            if(device==null||tunerLimit()<=0||!model.allowed(t.txHz(),t.mode)){session.tuneState="当前频率无可用天调";return false;}
            var a=fixed();var rot=a==null?towerRotator():null;var v=vector();if((a==null&&rot==null)||v==null){session.tuneState="未接兼容天线";return false;}
            if(!consume(3)){session.tuneState="供电不足";return false;}
            session.tuneUntil=level().getGameTime()+40;
            if(TunerMatch.swr(v.magnitude())>tunerLimit()){device.clearMatch();device.setChanged();session.tuneState="匹配失败：超出范围";return false;}
            device.tuneFrequency=t.txHz();device.tuneBand=a!=null?a.band:RadioCatalog.band(t.txHz()).name();device.tuneAntenna=a!=null?a.serial.toString():rot.serial().toString();device.matchGamma=v.magnitude();device.matchRe=v.re();device.matchIm=v.im();device.vectorMatch=true;device.setChanged();session.tuneState="匹配成功";return true;
        }
        void meter(Map<String,Object> x){
            long now=level().getGameTime();boolean tuning=session.tuneUntil>now;
            boolean powered=hasPower(1),carrier=(tuning||session.txUntil>now)&&powered;
            x.put("tunerBuiltIn",RadioTuners.builtIn(model.id()));x.put("tunerLimit",tunerLimit());x.put("matched",matched());x.put("tuner",device!=null&&device.tuner);
            x.put("tuneState",session.tuneState);x.put("meterTx",carrier);x.put("rxMode",t.rxMode().name());x.put("meterClock",now);
            if(!powered){x.put("meterState","无供电");return;}
            if(!carrier){
                x.put("meterState",site(t.rxHz())==null?"未接兼容天线":"待机  无载波");
                if(session.heardHz==t.rxHz()&&session.heardMode==t.rxMode()&&now-session.heardAt<=12&&session.signal>=-160&&site(t.rxHz())!=null)x.put("meterRx",session.signal);
                return;
            }
            if(site(t.txHz(),true)==null){x.put("meterState","未接兼容天线");return;}
            double gamma=txReflection();if(!Double.isFinite(gamma))return;
            double rated=model.watts(t.txHz(),t.mode,t.power),watts=tuning?Math.min(10,rated):watts();
            var input=TunerMatch.power(watts,gamma);
            var raw=TunerMatch.power(model.watts(t.txHz(),t.mode,t.power)*Instrument.foldback(TunerMatch.swr(gamma)),device==null?gamma:reflection());
            String state=tuning?session.tuneState:watts<rated*.85?"保护降额（驻波/线圈/温度）":"发射测量";
            x.put("meterState",state);x.put("swr",Math.min(99,raw.swr()));x.put("meter",Math.min(99,input.swr()));x.put("fwd",input.forward());x.put("ref",input.reflected());
        }
        boolean active(){return hasPower(1)&&site(t.hz)!=null;}
        boolean hasPower(long n){return device==null?GearItems.charge(stack)>=n:device.available(level(),n);}
        boolean consume(long n){if(device!=null)return device.consume(level(),n);long a=GearItems.charge(stack);if(a<n)return false;GearItems.drain(stack,n,level().getRandom().nextInt(500)+1);return true;}
        void save(){
            if(device!=null){device.tuning=t;device.setChanged();device.refreshDisplay(level());}
            else {
                GearItems.update(stack,tag->{CompoundTag cfg=t.tag();for(String x:cfg.keySet())tag.put(x,cfg.get(x));});
                if(FrontPanels.of(model.id())!=null)RadioDisplay.handheld(stack,model.id(),t).apply(stack,GearItems.ant(stack));
            }
        }
        Site site(long hz){return site(hz,false);}
        Site site(long hz,boolean tx){
            Band b=RadioCatalog.band(hz);
            if(device==null){String a=GearItems.ant(stack);return RadioCatalog.compatibleAntenna(a,b)?new Site(player.getEyePosition(),player.getViewVector(1),a,0,hz):null;}
            RfRoute rt=rfRoute(hz,tx);Device.Link cable=rt.headLink();if(cable==null)return null;
            Device other=rt.antenna()!=null?rt.antenna():Device.peer(level(),cable);if(other==null)return TowerB2Bridge.site(this,cable,hz);
            if(!other.antennaEndpoint())return null;
            long lineMetres=rt.antenna()!=null?rt.metres():cable.length();
            if(other.rotator!=null){
                var pose=other.rotator.actual;
                var feed=pose.transform(RotatorGeometry.feed(other.kind,other.antennaHz));
                return stationSite(level(),other,RotatorControl.at(other).add(feed.x(),feed.y(),feed.z()),RotatorControl.axis(pose),lineMetres,hz,null);
            }
            var aim=other.fixedAim();
            return stationSite(level(),other,FixedAiming.feed(other,other.antennaHz),RotatorControl.axis(aim),lineMetres,hz,other.hasFixedAim()?aim:null);
        }
    }
    /** Equivalent extra coax metres representing the ~0.15 dB insertion loss of the passive selector switch. */
    static long switchExtraMetres(long hz){
        double perMetreLoss=RadioPhysics.coax(hz/1e6,100)/100.0;
        if(perMetreLoss<=1e-6)return 2;
        return Math.clamp(Math.round(0.15/perMetreLoss),1L,20L);
    }
    private record CouplingKey(UUID antenna,long hz){}
    private record CouplingTick(long tick,Map<CouplingKey,Double> losses){}
    private static final Map<ServerLevel,CouplingTick> COUPLING=new WeakHashMap<>();
    private static Site stationSite(ServerLevel level,Device antenna,Vec3 feed,Vec3 axis,long line,long hz,RotatorGeometry.Aim aim){
        double height=Double.NaN,loss=0;
        if(yagiHeight&&(YagiDesign.isKind(antenna.kind)||antenna.kind.equals("yagi")||antenna.kind.equals(RotatorGeometry.KIND)||hz>30_000_000&&hz<=500_000_000&&Set.of("portable_yagi","uv_antenna","gp","horizontal_dipole","upright_v").contains(antenna.kind))){
            var root=antenna.getBlockPos();int terrain=root.getY();
            for(Direction dir:Direction.Plane.HORIZONTAL){
                var p=root.relative(dir,2);
                if(level.hasChunkAt(p))terrain=Math.min(terrain,level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ()));
            }
            height=Math.max(0,feed.y-terrain);
        }
        if(antennaCoupling){
            long now=level.getGameTime();var cached=COUPLING.get(level);
            if(cached==null||cached.tick!=now){cached=new CouplingTick(now,new HashMap<>());COUPLING.put(level,cached);}
            loss=cached.losses.computeIfAbsent(new CouplingKey(antenna.serial,hz),key->couplingAt(level,antenna,feed,hz));
        }
        return new Site(feed,axis,antenna.kind,line,hz,antenna.rotator,aim,height,loss,antenna.polarMode);
    }
    private static double couplingAt(ServerLevel level,Device antenna,Vec3 feed,long hz){
        double nearest=Double.POSITIVE_INFINITY,half=299792458.0/(2*hz);var band=RadioCatalog.band(hz);
        for(Device other:Device.loaded(level)){
            if(other==antenna||!other.antennaEndpoint()||!other.enabled||other.burnt||!other.antennaClear||!other.acceptsBand(band))continue;
            // Horizontal feed offsets are bounded by the fixed/rotator model geometry.
            if(Math.hypot(other.getBlockPos().getX()+.5-feed.x,other.getBlockPos().getZ()+.5-feed.z)>half+2)continue;
            Vec3 otherFeed;
            if(other.rotator!=null){var p=other.rotator.actual.transform(RotatorGeometry.feed(other.kind,other.antennaHz));otherFeed=RotatorControl.at(other).add(p.x(),p.y(),p.z());}
            else otherFeed=FixedAiming.feed(other,other.antennaHz);
            nearest=Math.min(nearest,feed.distanceTo(otherFeed));
        }
        return RfDetail.coupling(hz,nearest);
    }
    record Site(Vec3 pos,Vec3 direction,String ant,long coax,long hz,RotatorControl rotator,RotatorGeometry.Aim fixedAim,double height,double coupling,int polarMode){
        Site(Vec3 pos,Vec3 direction,String ant,long coax,long hz,RotatorControl rotator,RotatorGeometry.Aim fixedAim,double height,double coupling){this(pos,direction,ant,coax,hz,rotator,fixedAim,height,coupling,YagiDesign.isKind(ant)?2:0);}
        Site(Vec3 pos,Vec3 direction,String ant,long coax,long hz,RotatorControl rotator,RotatorGeometry.Aim fixedAim){this(pos,direction,ant,coax,hz,rotator,fixedAim,Double.NaN,0);}
        Site(Vec3 pos,Vec3 direction,String ant,long coax,long hz,RotatorControl rotator){this(pos,direction,ant,coax,hz,rotator,null);}
        Site(Vec3 pos,Vec3 direction,String ant,long coax,long hz){this(pos,direction,ant,coax,hz,null,null);}
        Vec3 skyAxis(){
            if(!Double.isFinite(height)||rotator!=null||fixedAim!=null&&Math.abs(fixedAim.el())>1e-6)return direction;
            double el=RfDetail.yagiElevation(hz,height);
            return new Vec3(direction.x,0,direction.z).normalize().scale(Math.cos(el)).add(0,Math.sin(el),0);
        }
        double heightGain(Vec3 sky,double terrainHeight){
            double el=Math.asin(Math.clamp(sky.y,-1,1)),h=Double.isFinite(height)?height:terrainHeight;
            double inherited=RfDetail.groundImage(hz,h,el,vertical());
            if(!Double.isFinite(height))return inherited;
            double main=Math.asin(Math.clamp(skyAxis().y,-1,1));
            return inherited+10*Math.log10(Math.max(.004,Math.pow(Math.max(0,Math.cos(el-main)),4)));
        }
        boolean forceGround(){return rotator!=null&&rotator.mode==RotatorControl.Mode.GROUND;}
        boolean forceSky(){return rotator!=null&&rotator.mode==RotatorControl.Mode.SKY;}
        boolean vertical(){if(YagiDesign.isKind(ant))return polarMode==0;return Set.of("gp","rubber_duck","portable_yagi","uv_antenna","portable_hf").contains(ant)|| (ant.equals("yagi")||rotator!=null)&&!RadioCatalog.hf(hz);}
        double axis(Vec3 to){
            if(fixedAim!=null){var side=fixedAim.transform(new AntennaGeometry.Point(-1,0,0));return to.x*side.x()+to.y*side.y()+to.z*side.z();}
            return direction.z*to.x-direction.x*to.z;
        }
        double verticalAxis(Vec3 to){
            if(fixedAim==null)return to.y;
            var up=fixedAim.transform(new AntennaGeometry.Point(0,1,0));
            return to.x*up.x()+to.y*up.y()+to.z*up.z();
        }
        Vec3 polarization(Vec3 ray){
            var pose=fixedAim!=null?fixedAim:rotator!=null?rotator.actual:null;
            Vec3 vector;
            if(pose!=null){
                boolean vert=YagiDesign.isKind(ant)?polarMode!=1:vertical();
                var axis=pose.transform(vert?new AntennaGeometry.Point(0,1,0):new AntennaGeometry.Point(1,0,0));
                vector=new Vec3(axis.x(),axis.y(),axis.z());
            }else if(vertical())vector=new Vec3(0,1,0);
            else vector=new Vec3(-direction.z,0,direction.x);
            Vec3 proj=vector.subtract(ray.scale(vector.dot(ray)));
            if(proj.lengthSqr()<1e-8){Vec3 alt=new Vec3(1,0,0).subtract(ray.scale(ray.x));return alt.lengthSqr()<1e-8?new Vec3(0,0,1):alt.normalize();}
            return proj.normalize();
        }
        double gain(Vec3 to){
            if(YagiDesign.isKind(ant)){
                var pose=fixedAim!=null?fixedAim:rotator!=null?rotator.actual:null;
                Vec3 f=direction.normalize(),r,u;
                if(pose!=null){
                    var pr=pose.transform(new AntennaGeometry.Point(1,0,0));var pu=pose.transform(new AntennaGeometry.Point(0,1,0));var pf=pose.transform(new AntennaGeometry.Point(0,0,-1));
                    r=new Vec3(pr.x(),pr.y(),pr.z());u=new Vec3(pu.x(),pu.y(),pu.z());f=new Vec3(pf.x(),pf.y(),pf.z()).normalize();
                }else{
                    r=new Vec3(0,1,0).cross(f).normalize();u=f.cross(r).normalize();
                }
                return YagiDesign.gainAlong(ant,hz,polarMode,to.dot(r),to.dot(u),to.dot(f));
            }
            double c=Math.clamp(direction.dot(to),-1,1);return switch(ant){
            case RotatorGeometry.KIND->RadioCatalog.hf(hz)?10+RotatorPropagation.focus(c):RadioPhysics.yagi(c,false);
            case "portable_yagi"->RadioPhysics.yagi(c,true);case "yagi"->RadioPhysics.yagi(c,false);
            case "microwave_dish"->RadioPhysics.dishGain(c);
            case "horizontal_dipole"->RadioPhysics.dipole(axis(to));case "upright_v"->RadioPhysics.dipole(axis(to))*.54+.4;case "inverted_v","inverted_v_160"->RadioPhysics.dipole(axis(to))*.35;
            case "gp","uv_antenna"->(ant.equals("gp")?2:-4)+10*Math.log10(Math.max(.06,1-Math.pow(verticalAxis(to),2)));default->LinkMath.rubber(to.y);};}
    }
    record Budget(double signal,double snr,double path,double txLine,double rxLine,String kind,Vec3 bend,List<Vec3> turns,long event,long expiry) {
        Budget penalize(double db){return new Budget(signal,snr-db,path,txLine,rxLine,kind,bend,turns,event,expiry);}
        Budget(double signal,double snr,double path,double txLine,double rxLine,String kind,Vec3 bend){
            this(signal,snr,path,txLine,rxLine,kind,bend,bend==null?List.of():List.of(bend),0,Long.MAX_VALUE);
        }
        String text(){return String.format(Locale.ROOT,"%s %.1f dB  馈线 TX %.1f / RX %.1f dB  SNR %.1f dB",switch(kind){case "sky"->"天波";case "sky_2"->"双跳天波";case "sky_3"->"三跳天波";case "scatter"->"电离层散射";case "meteor"->"流星余迹散射";case "aurora"->"极光散射";case "sky_e"->"偶发 E 层天波";case "surface"->"地波";case "satellite"->"卫星";case "obstructed"->"受遮挡";case "eme"->"月面反射";default->"直达";},path,txLine,rxLine,snr);}
    }
    record Pending(long due,String message,long hz,long txHz,boolean automatic,boolean reply){
        Pending(long due,String message,long hz,long txHz,boolean automatic){this(due,message,hz,txHz,automatic,false);}
        boolean matches(Tuning tuning){return tuning.currentMode()==Mode.FT8&&Math.abs(tuning.currentHz()-hz)<=50&&Math.abs(tuning.txHz()-txHz)<=50;}
        Pending reschedule(long time){return new Pending(Ft8Messages.nextSlot(time),message,hz,txHz,automatic,reply);}
        boolean dueAt(long time,Tuning tuning,boolean armed){
            return time>=due&&time<=due+40&&matches(tuning)&&(!automatic||armed);
        }
    }
    record Ft8Rx(long slot,long hz,int snr,String sender,String text,int audioOffset){
        Ft8Rx(long slot,long hz,int snr,String sender,String text){this(slot,hz,snr,sender,text,TxQuality.ft8AudioOffset(sender));}
    }
    static boolean ft8AutoReply=true;
    static boolean legacyNoise;
    static String noiseEnvironment=ReceiverNoise.DEFAULT;
    static boolean yagiHeight=true,antennaCoupling=true;
    static boolean shortAntennaLoss=false;
    static double totSeconds=180;
    static boolean emeEnabled=true,emeDopplerAutoDefault=true;
    private static final Map<ServerLevel,TickMemo<List<Device>>> RELAY_MEMO=new WeakHashMap<>();
    private static final Map<ServerLevel,TickMemo<Object>> ROUTE_MEMO=new WeakHashMap<>();
    static final AtomicLong INTERFERENCE_SOLVES=new AtomicLong(), ROUTE_LINK_SOLVES=new AtomicLong();
    @SuppressWarnings("unchecked")
    static boolean currentListenSlotIsB(Endpoint e){
        var t=e.t;if(!RadioCatalog.dual(e.model)||!t.hasB())return t.bSelected&&t.hasB();
        if(satelliteAutoOwnsRx(e))return false;
        if(t.dwMode==DualWatch.MAIN_ONLY)return t.bSelected;
        return dwFor(e).listenSlot(t.dwMode,t.bSelected)==1;
    }
    private static <T> T memoCompute(ServerLevel level,String key,java.util.function.Supplier<T> fn){
        var memo=(TickMemo<Object>)ROUTE_MEMO.computeIfAbsent(level,k->new TickMemo<>(0,16384));
        return (T)memo.compute(level.getGameTime(),key,(java.util.function.Supplier<Object>)fn);
    }
    private static List<Device> relayCandidates(ServerLevel level,long now){
        TickMemo<List<Device>> m=RELAY_MEMO.computeIfAbsent(level,k->new TickMemo<>(20,16));
        List<Device> list=m.compute(now/20,level.dimension().identifier(),()->{
            var out=new ArrayList<Device>();
            for(Device d:Device.loaded(level))if(d.tuning!=null&&d.tuning.relay&&!d.isRemoved())out.add(d);
            return List.copyOf(out);
        });
        return list;
    }
    static double emeMinMoonEl=2.0,emeDopplerRadiusKm=20.0;
    private static final List<String> ENVIRONMENTS=List.of("quiet","rural","suburban","urban","auto");
    private static Path noiseConfig(){return FabricLoader.getInstance().getConfigDir().resolve("hamradio.json");}
    record Config(double distanceScale,List<Band> bands,Boolean enableGame17cm,Double observerLatitude,Double observerLongitude,Double observerAltitudeMetres,Boolean allowCustomTail,Boolean ft8AutoReply,Boolean legacyNoise,String noiseEnvironment,Boolean yagiHeight,Boolean antennaCoupling,Boolean shortAntennaLoss,Double totSeconds,Boolean emeEnabled,Boolean emeDopplerAuto,Double emeMinMoonEl,Double emeDopplerRadiusKm,Boolean satDopplerAuto){
        boolean autoReplyEnabled(){return !Boolean.FALSE.equals(ft8AutoReply);}
    }
    static void config(){
        Path p=noiseConfig();Gson g=new GsonBuilder().setPrettyPrinting().create();
        try {if(!Files.exists(p)){Files.createDirectories(p.getParent());Files.writeString(p,g.toJson(new Config(25,RadioCatalog.DEFAULT_BANDS,true,null,null,null,true,true,false,ReceiverNoise.DEFAULT,true,true,false,180.0,true,true,2.0,20.0,true)));return;}
            Config c=g.fromJson(Files.readString(p),Config.class);if(c!=null&&Double.isFinite(c.distanceScale)&&c.distanceScale>=1&&c.distanceScale<=10000)RadioCatalog.distanceScale=c.distanceScale;
            if(c!=null){ft8AutoReply=c.autoReplyEnabled();legacyNoise=Boolean.TRUE.equals(c.legacyNoise);
                noiseEnvironment=ENVIRONMENTS.contains(Objects.requireNonNullElse(c.noiseEnvironment,""))?c.noiseEnvironment:ReceiverNoise.DEFAULT;
                yagiHeight=!Boolean.FALSE.equals(c.yagiHeight);antennaCoupling=!Boolean.FALSE.equals(c.antennaCoupling);
                shortAntennaLoss=Boolean.TRUE.equals(c.shortAntennaLoss);
                totSeconds=c.totSeconds!=null&&Double.isFinite(c.totSeconds)?Math.clamp(c.totSeconds,30,1800):180;
                emeEnabled=!Boolean.FALSE.equals(c.emeEnabled);emeDopplerAutoDefault=!Boolean.FALSE.equals(c.emeDopplerAuto);Tuning.defaultEmeDopplerAuto=emeDopplerAutoDefault;Tuning.defaultSatDopplerAuto=!Boolean.FALSE.equals(c.satDopplerAuto);
                emeMinMoonEl=c.emeMinMoonEl!=null&&Double.isFinite(c.emeMinMoonEl)?Math.clamp(c.emeMinMoonEl,-10.0,80.0):2.0;emeDopplerRadiusKm=c.emeDopplerRadiusKm!=null&&Double.isFinite(c.emeDopplerRadiusKm)?Math.clamp(c.emeDopplerRadiusKm,1.0,1000.0):20.0;
            }
            if(c!=null)SatelliteService.configure(c.observerLatitude,c.observerLongitude,c.observerAltitudeMetres,c.allowCustomTail);
            if(c!=null)RadioCatalog.bands=RadioCatalog.withMicrowave(RadioCatalog.DEFAULT_BANDS,!Boolean.FALSE.equals(c.enableGame17cm));
            if(c!=null&&c.bands!=null&&c.bands.size()<=32){var clean=c.bands.stream().filter(b->b!=null&&b.name()!=null&&b.name().length()<18&&b.low()>1000000&&b.high()<1400000000&&b.has(b.home())&&RadioCatalog.DEFAULT_BANDS.stream().anyMatch(x->x.name().equals(b.name()))).toList();if(!clean.isEmpty())RadioCatalog.bands=RadioCatalog.withMicrowave(clean,!Boolean.FALSE.equals(c.enableGame17cm));}
        }catch(IOException|RuntimeException e){LoggerFactory.getLogger("HamRadio").warn("Invalid game radio configuration, retaining supported rules",e);}
    }
    private static void propagationProfile(){
        PropagationProfile.current=PropagationProfile.DEFAULT;
        syncGroundwaveProfile(PropagationProfile.current);
        var override=noiseConfig().resolveSibling("hamradio").resolve("propagation.json");
        try(var stream=Files.isRegularFile(override)?Files.newInputStream(override):RadioServer.class.getResourceAsStream("/data/hamradio/propagation.json")){
            if(stream==null)return;
            var profile=JSON.fromJson(new java.io.InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8),PropagationProfile.class);
            if(profile==null||!profile.valid())throw new IllegalArgumentException("propagation.json schema or coefficient range");
            PropagationProfile.current=profile;
            syncGroundwaveProfile(profile);
        }catch(IOException|RuntimeException e){LoggerFactory.getLogger("HamRadio").warn("Invalid propagation profile; using built-in defaults",e);}
    }
    private static void syncGroundwaveProfile(PropagationProfile p){
        dev.groundwave.ionosphere.PropagationProfile.current=
            new dev.groundwave.ionosphere.PropagationProfile(p.schemaVersion(),p.manMade(),p.galactic(),
                p.atmosphereMhz(),p.atmosphereFactor(),p.groundConductivity(),p.dLayer(),p.eLayer(),
                p.f1Layer(),p.f2Layer());
    }
    private static boolean maySetNoise(ServerPlayer player){var server=player.level().getServer();return server.isSingleplayerOwner(player.nameAndId())||server.getPlayerList().isOp(player.nameAndId());}
    private static void setNoise(Endpoint e,String value){
        if(!maySetNoise(e.player)||!ENVIRONMENTS.contains(value))return;
        Path config=noiseConfig();
        Path tmp=config.resolveSibling("hamradio.json.tmp");
        try{
            JsonObject j=Files.exists(config)?JsonParser.parseString(Files.readString(config)).getAsJsonObject():new JsonObject();
            j.addProperty("noiseEnvironment",value);
            Files.createDirectories(config.getParent());
            Files.writeString(tmp,new GsonBuilder().setPrettyPrinting().create().toJson(j));
            try{Files.move(tmp,config,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(tmp,config,StandardCopyOption.REPLACE_EXISTING);}
            noiseEnvironment=value;NOISE_AREAS.clear();e.session.noiseBudget=null;
        }catch(IOException|RuntimeException ex){e.session.log("无法保存噪声环境设置");LoggerFactory.getLogger("HamRadio").warn("Could not save noiseEnvironment",ex);try{Files.deleteIfExists(tmp);}catch(IOException ignored){}}
    }
    static void init(){
        propagationProfile();Packets.init();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity,l)->{if(entity instanceof net.minecraft.world.entity.LightningBolt bolt) l.getServer().execute(()->weatherStrike(l,bolt.position()));});
        net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.register((player,level,hand,pos,side)->{
            if(player instanceof ServerPlayer p&&AntennaPlacement.DRAFTS.containsKey(p.getUUID())){AntennaPlacement.cancel(p);return net.minecraft.world.InteractionResult.FAIL;}
            return net.minecraft.world.InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player,level,hand,entity,hit)->{
            if(player instanceof ServerPlayer p&&AntennaPlacement.DRAFTS.containsKey(p.getUUID())){AntennaPlacement.cancel(p);return net.minecraft.world.InteractionResult.FAIL;}
            return net.minecraft.world.InteractionResult.PASS;
        });
        ServerPlayNetworking.registerGlobalReceiver(Packets.Control.TYPE,(pl,ctx)->control(ctx.player(),pl));
        ServerPlayNetworking.registerGlobalReceiver(Packets.TailImport.TYPE,(pl,ctx)->TailAudio.accept(ctx.player(),pl.pcm()));
        ServerPlayNetworking.registerGlobalReceiver(Packets.Voice.TYPE,(pl,ctx)->voice(ctx.player(),pl.data()));
        ServerLifecycleEvents.SERVER_STARTED.register(s->{radio.propagation.LiveSpaceWeather.serverStarted();SatelliteService.start();qsoInit(s);});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{for(ServerPlayer p:List.copyOf(s.getPlayerList().getPlayers()))closeSession(p,false,true);sessions.clear();radio.propagation.LiveSpaceWeather.serverStopping();});
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{closeSession(handler.getPlayer(),false,true);SatelliteService.disconnect(handler.getPlayer().getUUID());WaveView.disconnect(handler.getPlayer().getUUID());WireRoute.cancel(handler.getPlayer());TailAudio.disconnect(handler.getPlayer().getUUID());AntennaPlacement.DRAFTS.remove(handler.getPlayer().getUUID());});
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{radio.propagation.LiveSpaceWeather.serverStopping();SatelliteService.stop();WaveView.clear();WireRoute.clear();TailAudio.clear();AprsChannel.clear();sessions.clear();NOISE_AREAS.clear();COUPLING.clear();Device.LOADED.clear();AntennaPlacement.DRAFTS.clear();EmeLink.clear();RELAY_MEMO.clear();ROUTE_MEMO.clear();DW_STATES.clear();qsoShutdown();});
        WebBridge.init();
        ServerTickEvents.END_SERVER_TICK.register(RadioServer::tick);
    }
    static void weatherStrike(ServerLevel l,Vec3 strike){
        RadioAtmosphere.strike(l,strike);
        for(Device d:List.copyOf(Device.loaded(l))){
            if(!d.antennaEndpoint()||d.burnt)continue;
            BlockPos root=d.getBlockPos();long hz=d.antennaHz>0?d.antennaHz:14_200_000L;
            Vec3 apex=new Vec3(root.getX()+.5,root.getY()+(d.rotator!=null?RotatorGeometry.highest(d.kind,d.antennaHz>0?d.antennaHz:hz,d.rotator.actual):FixedAiming.highest(d.kind,d.antennaHz>0?d.antennaHz:hz,d.fixedAim())),root.getZ()+.5);
            if(strike.distanceToSqr(apex)>121)continue;
            boolean rod=WeatherPhysics.integralProtection(d.kind),hitRod=false;
            BlockPos top=BlockPos.containing(apex);
            for(BlockPos q:BlockPos.betweenClosed(top.offset(-5,1,-5),top.offset(5,5,5))){
                if(!l.hasChunkAt(q)||!(l.getBlockState(q).getBlock() instanceof net.minecraft.world.level.block.LightningRodBlock))continue;
                var state=l.getBlockState(q);if(state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)!=Direction.UP||!l.canSeeSky(q.above()))continue;
                Vec3 tip=Vec3.atBottomCenterOf(q).add(0,1,0);Vec3 v=tip.subtract(apex);
                if(WeatherPhysics.protects(v.x,v.y,v.z)){rod=true;if(tip.distanceToSqr(strike)<=2.25)hitRod=true;}
            }
            if((hitRod||strike.distanceToSqr(apex)<=25)&&l.canSeeSky(top.above())&&WeatherPhysics.burns(l.getRandom().nextDouble(),rod)){
                d.burn(l);if(WeatherPhysics.cascades(l.getRandom().nextDouble()))for(Device.Link x:d.radioLinks()){
                    Device target=Device.peer(l,x);if(target!=null&&target.radio()&&!target.burnt){target.scheduledBurn=l.getGameTime()+100;target.setChanged();}
                }
            }
        }
    }
    static void openHeld(ServerPlayer p,InteractionHand h){
        if(p.isSpectator())return;
        ItemStack s=p.getItemInHand(h); Session q=new Session(Origin.HAND,h,null,p.level(),GearItems.serial(s));Ft8Preferences.restore(p,q);putSession(p,q);send(p,q,"open");
    }
    static void openMic(ServerPlayer p,InteractionHand h){
        if(p.isSpectator())return;
        var a=nearest(p);if(a==null){Device.message(p,"10 米内没有可访问、通电的基地台。");return;}
        Session q=new Session(Origin.MIC,h,null,p.level(),a.serial);Ft8Preferences.restore(p,q);putSession(p,q);send(p,q,"open");
    }
    static void openBlock(ServerPlayer p,Device d){
        Session q=new Session(Origin.BLOCK,null,d.getBlockPos(),p.level(),d.serial);Ft8Preferences.restore(p,q);putSession(p,q);send(p,q,"open");
    }
    static Device nearest(ServerPlayer p){return Device.loaded(p.level()).stream().filter(d->d.radio()&&RadioPhysics.micInRange(d.distance2(p))&&d.access(p)&&d.available(p.level(),1)).min(Comparator.comparingDouble(d->d.distance2(p))).orElse(null);}
    static Device device(ServerPlayer p,Session s){
        if(s.origin==Origin.MIC){
            var target=p.getItemInHand(s.hand).getItem() instanceof GearItems.Mic?nearest(p):null;
            return target!=null&&(s.serial==null||target.serial.equals(s.serial))?target:null;
        }
        if(s.origin!=Origin.BLOCK||!s.dim.equals(p.level().dimension().identifier().toString()))return null;
        Device d=Device.at(p.level(),s.pos);double reach=p.blockInteractionRange()+.8;
        return d!=null&&d.serial.equals(s.serial)&&d.access(p)&&d.distance2(p)<=reach*reach?d:null;
    }
    static Endpoint endpoint(ServerPlayer p,Session s){
        if(p.isSpectator()||s==null||!s.dim.equals(p.level().dimension().identifier().toString()))return null;
        if(s.origin==Origin.HAND){ItemStack h=p.getItemInHand(s.hand);
            if(!(h.getItem() instanceof GearItems.Handheld i)||!s.serial.toString().equals(GearItems.data(h).getStringOr("serial","")))return null;
            return new Endpoint(p,null,h,i.model,Tuning.read(GearItems.data(h),i.model),s);}
        var d=device(p,s);return d!=null&&d.radio()?new Endpoint(p,d,ItemStack.EMPTY,RadioCatalog.BY_ID.get(d.kind),d.tuning,s):null;
    }
    static Session mobile(ServerPlayer p){
        for(InteractionHand h:InteractionHand.values()){ItemStack i=p.getItemInHand(h);Session q=null;
            if(i.getItem() instanceof GearItems.Handheld)q=new Session(Origin.HAND,h,null,p.level(),GearItems.serial(i));
            else if(i.getItem() instanceof GearItems.Mic&&nearest(p)!=null)q=new Session(Origin.MIC,h,null,p.level(),null);
            if(q!=null){q.background=true;return q;}
        }return null;
    }
    static Session forSignal(ServerPlayer p){Session q=sessions.get(p.getUUID());return q!=null?q:mobile(p);}
    static void send(ServerPlayer p,Session s,String op){
        if(!ServerPlayNetworking.canSend(p,Packets.State.TYPE))return;
        Endpoint e=endpoint(p,s); Device d=e!=null?e.device:device(p,s);Map<String,Object> x=new LinkedHashMap<>();
        x.put("valid",e!=null||d!=null); x.put("origin",s.origin.name());x.put("log",s.log);x.put("kind",e!=null?e.model.id().equals("repeater")?"repeater":"radio":d==null?"":d.kind);
        if(d!=null){
            x.put("title",d.getBlockState().getBlock().getName().getString());x.put("titleKey",d.getBlockState().getBlock().getDescriptionId());x.put("info",d.info(p.level()));x.put("on",d.enabled);x.put("shared",d.shared);x.put("owner",d.owns(p));
            var lines=new ArrayList<String>();for(Device.Link q:d.power){if(lines.size()>=128)break;Device peer=Device.peer(p.level(),q);lines.add("供电 "+q.pos().toShortString()+"  "+q.length()+" m  "+String.format(Locale.ROOT,"%.1f%%",100*(1-RadioPhysics.powerEfficiency(q.length())))+(peer==null?" 未加载":""));}
            for(var link:d.radioLinks()){Device peer=Device.peer(p.level(),link);lines.add("馈线 "+link.pos().toShortString()+"  "+link.length()+" m"+(e!=null?String.format(Locale.ROOT,"  %.2f dB",RadioPhysics.coax(e.t.hz/1e6,link.length())):"")+(peer==null?" 未加载":""));}x.put("lines",lines);
            if(d.antennaEndpoint()){x.put("band",d.band);x.put("droop",d.radialDroop);x.put("bands",RadioCatalog.bands.stream().filter(d::canRetune).map(Band::name).toList());x.put("facing",d.facing().getName());x.put("rotDevice",d.rotator!=null);
                x.put("fixedAim",FixedAiming.supports(d.kind));x.put("fixedAz",d.fixedAim().az());x.put("fixedEl",d.fixedAim().el());
                x.put("integralRod",WeatherPhysics.integralProtection(d.kind));
                x.put("polarMode",d.polarMode);x.put("polarLabel",YagiDesign.polarLabel(d.polarMode));x.put("polarSwitch",YagiDesign.isKind(d.kind));if(d.rotator!=null){x.put("rotStatus",d.rotator.status);x.put("rotAz",d.rotator.actual.az());x.put("rotEl",d.rotator.actual.el());x.put("moonPreaim",d.rotator.moonPreaim);x.put("moonOffAz",d.rotator.moonOffAz);x.put("moonOffEl",d.rotator.moonOffEl);}}
            if(d.needsPower()){
                if(d.kind.equals("beacon_tx")){x.put("beaconHz",d.beaconHz);x.put("beaconMsg",d.beaconMsg);}
                if(d.kind.equals("broadcast_station")){x.put("bcastHz",d.bcastHz);x.put("disc",d.disc);}
                if(d.kind.equals("radio_telescope")){x.put("obsProgress",d.observeTick);x.put("obsTotal",Device.OBS_TOTAL);x.put("discovered",java.util.List.copyOf(d.discovered));x.put("deepSpec",d.lastSpec);}
                if(d.kind.equals("space_screen")){var f=radio.propagation.LiveSpaceWeather.feed();x.put("space",Map.of("sfi",f.sfi(),"kp",f.kp(),"aIndex",f.aIndex(),"aurora",AuroraService.active(),"source",f.source()));}
            }
            if(d.kind.equals("coax_selector")){
                x.put("coaxSwitch",true);x.put("switchCh",d.switchCh);
                String[] slotLines={"A：未接天线","B：未接天线","C：未接天线","D：未接天线"};
                String inInfo="公共端 IN 未接电台";boolean inOk=false;
                for(var lnk:d.radioLinks()){
                    Device peer=Device.peer(p.level(),lnk);
                    if(lnk.port()<0){if(peer!=null&&peer.radio()){inOk=true;inInfo="IN 已连接 "+peer.getBlockState().getBlock().getName().getString()+"（"+lnk.length()+" m）";}else if(peer!=null&&peer.kind.equals("coax_selector")){inOk=true;inInfo="IN 已级联上级切换器（"+lnk.length()+" m）";}}
                    else if(lnk.port()>=0&&lnk.port()<4){
                        int ch=lnk.port();String desc=peer!=null?"已接 "+peer.getBlockState().getBlock().getName().getString()+(peer.band!=null&&!peer.band.isEmpty()?"（"+peer.band+"）":"")+" · "+lnk.length()+" m":"线缆对端未加载";
                        slotLines[ch]=(d.switchCh==ch?"▶ ":"")+("ABCD".charAt(ch))+"："+desc;
                    }
                }
                x.put("inInfo",inInfo);x.put("inConnected",inOk);x.put("swLines",java.util.Arrays.asList(slotLines));
            }
        }
        if(e!=null){Tuning t=e.t;Model m=e.model;Band b=RadioCatalog.band(t.currentHz());Site site=e.site(t.currentHz());
            x.put("modelId",m.id());x.put("title",m.maker()+" "+m.label());x.put("hz",t.hz);x.put("hzB",t.second);x.put("selB",t.bSelected&&t.hasB());x.put("activeHz",t.currentHz());x.put("dual",RadioCatalog.dual(m));x.put("rxHz",t.rxHz());x.put("tail",t.currentTail());x.put("tx",t.txHz());x.put("band",b==null?"":b.name());x.put("mode",t.currentMode().name());x.put("step",RadioCatalog.STEPS[t.currentStep()]);x.put("sql",t.currentSquelch());x.put("power",m.watts(t.txHz(),t.currentMode(),t.currentPower()));x.put("maxPower",m.max(t.txHz(),t.currentMode()));x.put("call",t.call);x.put("offset",t.currentOffset());x.put("tone",t.currentTone());x.put("memory",t.memory+1);x.put("memoryHz",t.memories[t.memory]);x.put("relay",t.relay);x.put("aprsWide",s.aprsWide);x.put("antenna",site==null?"":site.ant);x.put("ready",e.active());x.put("txReady",e.permittedTx()&&(s.txUntil>p.level().getGameTime()&&s.chargedTick>p.level().getGameTime()||e.hasPower(txCost(e))));x.put("hf",RadioCatalog.hf(t.txHz()));x.put("rfGain",t.rfGain);x.put("filterNarrow",t.filterNarrow);x.put("micGain",t.micGain);x.put("cwPitch",t.cwPitch);x.put("tot",t.tot);x.put("alc",s.alcOverdrive);x.put("paHeat",s.paHeat);x.put("rxDesense",s.rxDesense);x.put("shortAntennaLoss",shortAntennaLoss);x.put("totSeconds",(int)totSeconds);e.meter(x);var parts=noiseParts(p.level(),t.rxHz(),t.rxMode(),SpaceWeather.at(p.level()),p.position());
            var budget=s.heardHz==t.rxHz()&&s.heardMode==t.rxMode()&&p.level().getGameTime()-s.heardAt<=12?s.noiseBudget:null;
            if(budget!=null&&budget.environment()==parts.environment()&&budget.legacy()==parts.legacy())parts=budget;
            var weather=SpaceWeather.at(p.level());
            double legacyFloor=ReceiverNoise.legacy(t.rxHz(),t.rxMode()==Mode.APRS?3000:t.rxMode().bandwidth(),weather.extraNoise(),thunderNoise(p.level()),parts.environment()).total();
            x.put("noise",parts.total());
            x.put("noiseInfo",Map.of("environment",ENVIRONMENTS.get(parts.environment()),"policy",noiseEnvironment,
                "floor",parts.total(),"external",Double.isFinite(parts.external())?parts.external():-300,"thermal",parts.thermal(),
                "receiver",parts.receiver(),"snrDelta",legacyFloor-parts.total(),"legacy",parts.legacy(),"canSet",maySetNoise(p)));
            if(s.wantSpectrum)x.put("signals",spectrum(e));x.put("powered",e.hasPower(1));
            // Always send the bcast key (empty object when not receiving): the client only learns
            // that playback must stop when a subsequent update carries an empty bcast — omitting the
            // key entirely left the music looping forever after walking out of range or powering off.
            {var bcast=broadcastFor(e);x.put("bcast",bcast!=null?bcast:Map.of());}x.put("keyed",s.txUntil>p.level().getGameTime());x.put("rxTail",s.rxTailUntil>p.level().getGameTime());x.put("dbm",s.signal);x.put("snr",s.snr);x.put("budget",s.budget);x.put("emeDopplerAuto",t.emeDopplerAuto);x.put("satDopplerAuto",t.satDopplerAuto);x.put("dwMode",t.dwMode);x.put("noiseBlanker",t.noiseBlanker);x.put("keyerMode",t.keyerMode);for(int mi=0;mi<5;mi++)x.put("cwMacro"+mi,t.cwMacros[mi]);
            if(RadioCatalog.dual(m)&&t.hasB()){
                var lw=currentListenWatch(e);var dw=dwFor(e);
                x.put("dwListenB",currentListenSlotIsB(e));
                x.put("dwAlt",dw.isAlternating()&&!satelliteAutoOwnsRx(e));x.put("dwInRx",dw.inFormalRx());
                x.put("dwHasLast",dw.hasLastActive());x.put("dwLastB",dw.lastActiveB());
            }x.put("overload",s.overload);x.put("overloadActive",s.overload>0.02);
            x.put("modes",Arrays.stream(Mode.values()).filter(z->m.allowed(t.hz,z)).map(Mode::name).toList());x.put("bands",RadioCatalog.bands.stream().filter(m::supports).map(Band::name).toList());
            long now=p.level().getGameTime();var rxBand=RadioCatalog.band(t.rxHz());
            x.put("grid",t.grid);x.put("gridNotice",s.gridNotice);x.put("gridSaved",s.gridSaved);
            x.put("ft8Rx",t.rxMode()==Mode.FT8?s.ft8.stream().filter(v->rxBand!=null&&RadioCatalog.band(v.hz)==rxBand).toList():List.of());
            x.put("ft8Other",s.ft8.stream().filter(v->RadioCatalog.band(v.hz)!=rxBand).count());
            x.put("ft8Sql",t.rxSquelch());x.put("ft8Listening",t.rxMode()==Mode.FT8);
            x.put("ft8Supported",m.modes().contains(Mode.FT8));x.put("ft8ReplyEnabled",ft8AutoReply);
            x.put("ft8Clock",now);x.put("ft8Due",s.pending==null?0:s.pending.due);x.put("ft8State",s.ft8State);
            x.put("ft8Queued",s.pending==null?"":s.pending.message);x.put("ft8Auto",s.ft8Auto);x.put("ftRrr",s.ftRrr);
            if(e.device==null)x.put("info","内置电池 "+GearItems.charge(e.stack)+" / "+GearItems.capacity(e.stack)+" FE");
        }
        var ms=EmeLink.moonState(p.level(),d!=null?d.getBlockPos():p.blockPosition());x.put("emeEnabled",emeEnabled);x.put("moonUp",ms!=null);
        if(ms!=null){x.put("moonAz",ms.az());x.put("moonEl",ms.el());x.put("moonPhaseIndex",ms.phaseIndex());x.put("moonPhaseName",EmeLink.PHASE_NAMES[ms.phaseIndex()]);x.put("moonIllum",ms.illumination());
            long gt=p.level().getGameTime();Vec3 mp=ms.dir();double mhz=e!=null?e.t.rxHz()/1e6:145.5;
            x.put("faradayDeg",EmeLink.faradayRotationDeg(gt,p.position(),p.position().add(mp.scale(200)),mhz));
        }
        RotatorControl.panel(p,d,s,x);
        String json=JSON.toJson(x);
        if(json.length()>Packets.STATE_JSON_MAX-384){x.remove("signals");x.remove("rotPass");x.put("log",List.of("状态负载过大，已省略部分频谱/过境列表"));json=JSON.toJson(x);}
        if(json.length()<=Packets.STATE_JSON_MAX)ServerPlayNetworking.send(p,new Packets.State(op,json));
    }
    static void control(ServerPlayer p,Packets.Control c){
        if(c.op().equals("sat_doppler_panel")){
            ItemStack stack=p.getMainHandItem();
            if(stack.getItem() instanceof GearItems.Handheld hm){
                Tuning ht=Tuning.read(GearItems.data(stack),hm.model);
                boolean turnOn=!ht.satDopplerAuto;
                if(!turnOn){
                    Session sess=sessions.get(p.getUUID());
                    if(sess!=null&&sess.satTxActive)stopTransmission(p,sess,true);
                    ht=Tuning.read(GearItems.data(stack),hm.model);ht.satDopplerAuto=false;
                    SatelliteService.clearAutoFollow(ht,hm.model,SatelliteService.byId(SatelliteService.selected.getOrDefault(p.getUUID(),0)));
                }else{ht.satDopplerAuto=true;ht.clearSatelliteFollow();}
                final Tuning saved=ht;
                GearItems.update(stack,tag->{CompoundTag cfg=saved.tag();for(String k:cfg.keySet())tag.put(k,cfg.get(k));});
                RadioDisplay.handheld(stack,hm.model.id(),ht).apply(stack,GearItems.ant(stack));
                if(turnOn){int sid=SatelliteService.selected.getOrDefault(p.getUUID(),0);if(sid!=0)SatelliteService.satelliteAutoTuneNow(p,sid);}
            }
            SatelliteService.send(p,"personal");return;
        }
        if(c.op().equals("cancel_preview")){AntennaPlacement.cancel(p);return;}
        if(SatelliteService.control(p,c))return;

        boolean recreate=c.op().equals("ptt")||c.op().equals("cw")||c.op().equals("audio_listen")||c.op().equals("cw_hold")||c.op().equals("sstv_hold");
        Session s=sessions.get(p.getUUID());if(s==null&&recreate){s=mobile(p);if(s!=null)putSession(p,s);}if(s==null)return;
        long cmdNow=p.level().getGameTime();
        if(c.op().equals("qso_sync")){
            if(cmdNow!=s.qsoLastQuery){s.qsoLastQuery=cmdNow;int pg=0,rows=12;try{String[] q=c.arg().split(",");if(q.length>=1&&!q[0].isBlank())pg=Integer.parseInt(q[0].trim());if(q.length>=2&&!q[1].isBlank())rows=Integer.parseInt(q[1].trim());}catch(NumberFormatException ignored){}qsoSend(p,null,pg,rows);}
            return;
        }
        if(c.op().equals("qso_export")){
            if(cmdNow-s.qsoLastExport<100){Device.message(p,"导出请求过于频繁，请稍后再试");return;}
            s.qsoLastExport=cmdNow;
            Path f=qsoExport(p);String msg=f!=null?"已导出 CSV："+f.toAbsolutePath():"导出失败：无法写入存档目录";Device.message(p,msg);qsoSend(p,msg);return;
        }
        if(c.op().equals("audio_listen")){
            s.audioListen=c.arg().equals("on");if(s.audioListen&&s.background)s.heartbeat=p.level().getGameTime();
            if(s.background&&!s.audioListen&&s.txUntil==0)closeSession(p,false,false);return;
        }
        if(c.op().equals("sstv_hold")){
            s.sstvHold=c.arg().equals("on");
            if(s.sstvHold){s.background=true;s.audioListen=false;s.heartbeat=p.level().getGameTime();}
            if(s.background&&!s.audioListen&&!s.sstvHold&&s.txUntil==0)closeSession(p,false,false);
            return;
        }
        if(c.op().equals("heartbeat")){s.heartbeat=p.level().getGameTime();boolean want=c.arg().equals("1");if(want&&!s.wantSpectrum){s.wantSpectrum=true;if(!s.background)send(p,s,"update");}else s.wantSpectrum=want;return;}
        if(c.op().equals("close")){closeSession(p,false,true);return;}
        if(c.op().equals("cw_hold")){
            s.cwHold=c.arg().equals("on");
            if(s.cwHold){s.background=true;s.audioListen=false;s.heartbeat=p.level().getGameTime();}
            else{stopTransmission(p,s,true);if(s.background&&!s.audioListen)closeSession(p,false,false);}
            return;
        }
        if(c.op().equals("release")){stopTransmission(p,s,true);s.cwHold=false;if(s.background&&!s.audioListen)closeSession(p,false,false);return;}
        long now=p.level().getGameTime();if(now!=s.lastControl){s.lastControl=now;s.controls=0;}if(++s.controls>7)return;
        Endpoint e=endpoint(p,s);Device d=e==null?device(p,s):e.device;
        if(e==null&&d==null)return;
        if(e!=null&&c.op().equals("noise_env")&&!s.background){setNoise(e,c.arg());send(p,s,"update");return;}
        if(c.op().equals("sw_sel")){
            if(d!=null&&d.kind.equals("coax_selector")&&d.access(p)&&p.level().mayInteract(p,d.getBlockPos())&&!d.burnt){
                try{
                    int ch=Integer.parseInt(c.arg().trim());
                    if(ch>=0&&ch<4&&ch!=d.switchCh){
                        for(Device.Link x:d.radioLinks()){
                            Device peer=Device.peer(p.level(),x);
                            if(peer!=null&&peer.radio()){peer.clearMatch();peer.setChanged();}
                        }
                        for(ServerPlayer pl:p.level().getServer().getPlayerList().getPlayers()){
                            var ss=sessions.get(pl.getUUID());if(ss==null||ss.txUntil<=p.level().getGameTime())continue;
                            Endpoint pe=endpoint(pl,ss);if(pe==null||pe.device==null)continue;
                            boolean through=pe.device.controlNeighborsThroughSwitch(p.level()).contains(d);
                            if(through){ss.paHeat=Math.min(1.2,ss.paHeat+0.12);ss.log("带载切换同轴开关：驻波冲击功放发热");Device.message(pl,"发射中切换同轴开关！负载反射冲击功放，PA 发热上升。");if(pl!=p)Device.message(p,"已对正在发射的线路执行带载切换（PA 发热冲击）。");}
                        }
                        d.switchCh=ch;d.setChanged();d.sync();
                    }
                }catch(NumberFormatException ignored){}
            }
            send(p,s,"update");return;
        }
        if(e==null&&d!=null&&YagiDesign.isKind(d.kind)&&c.op().equals("ant_polar")){
            if(d.access(p)&&p.level().mayInteract(p,d.getBlockPos())){d.polarMode=(d.polarMode+1)%4;d.setChanged();d.sync();}
            send(p,s,"update");return;
        }
        if(e==null&&d!=null&&d.rotator!=null&&Set.of("rot_stop","rot_moon","rot_polar","rot_moon_preaim","rot_moon_offset").contains(c.op())){
            if(d.access(p)&&p.level().mayInteract(p,d.getBlockPos())&&!d.burnt){
                var r=d.rotator;
                if(c.op().equals("rot_stop")){r.stop("已停止");d.setChanged();}
                else if(c.op().equals("rot_moon")){r.startMoon(p,p.level(),d.getBlockPos(),d.antennaHz);d.setChanged();}
                else if(c.op().equals("rot_moon_preaim")){r.moonPreaim=!r.moonPreaim;r.status=r.moonPreaim?"预指月出已开启":"预指月出已关闭";d.setChanged();d.sync();}
                else if(c.op().equals("rot_moon_offset")){
                    if(c.arg().trim().equalsIgnoreCase("reset")){r.moonOffAz=0;r.moonOffEl=0;}
                    else{String[] o=c.arg().trim().split("[ ,，]+");if(o.length==2){try{r.moonOffAz=Math.clamp(r.moonOffAz+Double.parseDouble(o[0]),-45,45);r.moonOffEl=Math.clamp(r.moonOffEl+Double.parseDouble(o[1]),-30,30);}catch(NumberFormatException ignored){}}}
                    r.status=String.format(Locale.ROOT,"对月微调偏置：方位 %+.1f° 仰角 %+.1f°",r.moonOffAz,r.moonOffEl);d.setChanged();d.sync();
                }
                else if(YagiDesign.isKind(d.kind)){d.polarMode=(d.polarMode+1)%4;r.status="极化："+YagiDesign.polarLabel(d.polarMode);d.setChanged();d.sync();}
            }
            send(p,s,"update");return;
        }
        if(RotatorControl.command(p,e,c)){if(c.op().equals("rot_track")&&e!=null&&e.device!=null){for(Device ad:e.device.rfNeighborsThroughSwitch(p.level())){if(ad!=null&&ad.rotator!=null&&ad.rotator.mode==RotatorControl.Mode.SATELLITE)SatelliteService.tuneRadioToRotatorSatellite(e.device,ad.rotator.satellite);}}send(p,s,"update");return;}
        if(e!=null&&e.model.id().equals("repeater")&&!Set.of("band","frequency","downlink","tone","power","tot").contains(c.op()))return;
        if(s.background&&!c.op().equals("ptt")&&!c.op().equals("cw")&&!c.op().equals("sstv_hold")&&!c.op().equals("cw_hold"))return;
        if(d!=null&&(d.burnt||!p.level().mayInteract(p,d.getBlockPos())))return;
        if(e==null&&FixedAiming.control(p,d,c)){send(p,s,"update");return;}
        if(d!=null&&c.op().equals("gp_droop")&&(d.kind.equals("gp")||d.kind.equals("uv_antenna"))){
            double[] opts={15,22.5,30,37.5,45};int idx=0;for(int i=0;i<opts.length;i++)if(Math.abs(opts[i]-d.radialDroop)<.1)idx=i;
            d.radialDroop=opts[(idx+1)%opts.length];d.clearMatch();d.setChanged();d.sync();send(p,s,"update");return;
        }
        if(c.op().equals("cw_macro_save")){
            if(e!=null){String[] parts=c.arg().split("\\|",2);if(parts.length==2){try{int idx=Integer.parseInt(parts[0].trim());if(idx>=0&&idx<5){String v=parts[1].strip();if(v.length()>60)v=v.substring(0,60);e.t.cwMacros[idx]=v;e.save();}}catch(NumberFormatException ignored){}}}
            send(p,s,"update");return;
        }
        if(c.op().equals("dw_mode")){
            if(e!=null&&RadioCatalog.dual(e.model)){
                Tuning t=e.t;if(!t.hasB())t.createB();
                t.dwMode=(t.dwMode+1)%4;dwFor(e).resetPhase(t.dwMode,t.bSelected,p.level().getGameTime()*50);
                if(satelliteAutoOwnsRx(e))s.log("卫星自动选频期间双守暂停；关闭自动选频后双守恢复工作");
                e.save();
            }
            send(p,s,"update");return;
        }
        if(c.op().equals("ft8_cancel")){s.pending=null;s.clearExchange();s.ft8State="已取消排队";send(p,s,"update");return;}
        if(c.op().equals("ft8_auto")){
            if(e==null||e.t.mode!=Mode.FT8||!Set.of("on","off").contains(c.arg()))return;
            s.ft8Auto=c.arg().equals("on");
            Ft8Preferences.saveAuto(p,s.ft8Auto);
            if(!s.ft8Auto)s.clearExchange();
            if(!s.ft8Auto&&s.pending!=null&&s.pending.automatic){s.pending=null;s.ft8State="自动发送已关闭，自动待发已取消";}
            send(p,s,"update");return;
        }
        if(c.op().equals("grid")){
            if(e==null)return;
            String grid=Ft8Messages.locator(c.arg());
            s.gridSaved++;
            if(grid==null)s.gridNotice="invalid";
            else {
                e.t.grid=grid;
                e.save();
                s.gridNotice=grid.isEmpty()?"cleared":"saved";
                if(s.pending!=null&&!matchesStationGrid(e.t,s.pending.message)){
                    s.pending=null;
                    s.ft8State="格网已变，已取消旧报文";
                }
            }
            send(p,s,"update");
            return;
        }
        if(c.op().equals("ft8_rrr")){
            if(e==null||e.t.mode!=Mode.FT8||!Set.of("on","off").contains(c.arg()))return;
            s.ftRrr=c.arg().equals("on");
            Ft8Preferences.saveRrr(p,s.ftRrr);
            send(p,s,"update");
            return;
        }
        if(c.op().equals("ft8_auto_text")){
            if(e==null||e.t.mode!=Mode.FT8||!s.ft8Auto)return;
            queueFt8(e,now,c.arg(),true);
            send(p,s,"update");return;
        }
        if(c.op().equals("ab")){
            if(e==null||!RadioCatalog.dual(e.model))return;
            if(satelliteAutoOwnsRx(e)){s.log("卫星自动选频开启中：固定 A 收 / B 发（关闭自动补偿后可手动选 VFO）");send(p,s,"update");return;}
            e.t.toggleSide();e.save();s.pending=null;s.tuneUntil=0;s.tuneState="";
            send(p,s,"update");return;
        }
        if(c.op().equals("recall_b")){
            if(e==null||!RadioCatalog.dual(e.model))return;
            Tuning t=e.t;long h=t.memories[t.memory];Mode mm=t.memoryModes[t.memory];
            if(h>0&&e.model.allowed(h,mm)){t.setB(h,mm);t.select(true);e.save();}
            send(p,s,"update");return;
        }
        if(e!=null&&Set.of("rf_gain","filter_bw","mic_gain","cw_pitch","tot","eme_doppler","sat_doppler","noise_nb","keyer_mode").contains(c.op())){
            Tuning t=e.t;
            switch(c.op()){
                case "rf_gain"->t.rfGain=(t.rfGain+1)%4;
                case "eme_doppler"->t.emeDopplerAuto=!t.emeDopplerAuto;
                case "sat_doppler"->{t.satDopplerAuto=!t.satDopplerAuto;if(t.satDopplerAuto)t.clearSatelliteFollow();else{SatelliteService.disableAutoDoppler(e);s.satTxActive=false;}}
                case "noise_nb"->t.noiseBlanker=!t.noiseBlanker;
                case "keyer_mode"->t.keyerMode=(t.keyerMode+1)%4;
                case "filter_bw"->t.filterNarrow=!t.filterNarrow;
                case "mic_gain"->t.micGain=(t.micGain+1)%3;
                case "cw_pitch"->{String v=c.arg();try{t.cwPitch=v.isBlank()?(t.cwPitch==700?800:t.cwPitch==800?500:t.cwPitch==500?600:700):Math.clamp(Integer.parseInt(v),500,800);}catch(NumberFormatException ex){t.cwPitch=700;}}
                case "tot"->t.tot=!t.tot;
            }
            e.save();send(p,s,"update");return;
        }
        boolean valid=true;String a=c.arg();
        if(e!=null&&(c.op().equals("ptt")||c.op().equals("cw"))){
            handlePtt(e,s,now,c.op().equals("cw"),a);
            if(!s.background&&!a.equals("hold")&&!a.equals("stream"))send(p,s,"update");
            return;
        }
        try{
            if(c.op().equals("shared")&&d!=null&&d.owns(p)){d.shared=!d.shared;d.setChanged();}
            else if(c.op().equals("toggle")&&d!=null){d.enabled=!d.enabled;if(d.radio())d.refreshDisplay(p.level());d.sync();}
            else if(d!=null&&d.needsPower()){valid=deviceKindCommand(p,d,c);}
            else if(e==null){valid=d.antennaEndpoint()&&c.op().equals("band")&&RadioCatalog.bands.stream().anyMatch(b->b.name().equals(a)&&d.canRetune(b));if(valid){if(d.antenna())valid=d.applyAntenna(p,a,d.facing());else{d.band=a;d.sync();}}}
            else {
                Tuning t=e.t;Model m=e.model;long previousTx=t.txHz();Mode previousMode=t.currentMode();
                boolean onB=t.bSelected&&t.hasB();
                if(onB)t.enterB();
                try{
                switch(c.op()){
                    case "tune"->{valid=e.tune();s.log(valid?"HF 天调匹配成功":"HF 天调无法匹配：检查供电、馈线和驻波范围。");}
                    case "uninstall_tuner"->{valid=d!=null&&d.tuner&&d.access(p)&&p.level().mayInteract(p,d.getBlockPos());if(valid){d.tuner=false;d.clearMatch();p.getInventory().placeItemBackInInventory(new ItemStack(HamRadio.ITEMS.get("antenna_tuner")));}}
                    case "tail"->t.tail=(t.tail+1)%5;
                    case "swap"->{valid=!onB&&RadioCatalog.dual(m);if(valid)t.swap();}
                    case "alternate"->{long hz=Long.parseLong(a);valid=!onB&&RadioCatalog.dual(m)&&m.allowed(hz,t.mode);if(valid){t.createB();t.second=hz;}}
                    case "downlink"->{long hz=Long.parseLong(a);valid=m.id().equals("repeater")&&m.allowed(hz,t.mode)&&hz!=t.hz&&RadioCatalog.band(hz)==RadioCatalog.band(t.hz);if(valid)t.offset=(int)(hz-t.hz);}
                    case "band"->{valid=t.band(m,a);if(valid&&m.id().equals("repeater"))t.offset=600000;}

                    case "frequency"->valid=t.direct(m,Long.parseLong(a));
                    case "up","down"->valid=t.freq(m,t.hz+(c.op().equals("up")?1:-1)*RadioCatalog.STEPS[t.step]);
                    case "mode"->{Mode mode=Tuning.parse(a,t.mode);valid=m.allowed(t.hz,mode);if(valid)t.mode=mode;}
                    case "step"->t.step=(t.step+1)%RadioCatalog.STEPS.length;
                    case "power"->t.power=(t.power+1)%m.powers().length;
                    case "sql"->t.squelch=(t.squelch+1)%10;
                    case "call"->{valid=a.matches("[A-Za-z0-9/]{0,12}")||t.mode==Mode.APRS&&a.matches("[A-Za-z0-9]{1,6}-(?:[0-9]|1[0-5])");if(valid){t.call=a.toUpperCase(Locale.ROOT);s.clearExchange();}}
                    case "offset"->t.offset=Math.clamp(Integer.parseInt(a),-20000000,20000000);
                    case "tone"->t.tone=Math.clamp(Integer.parseInt(a),0,4541);
                    case "memory"->t.memory=(t.memory+1)%8;
                    case "store"->{t.memories[t.memory]=t.hz;t.memoryModes[t.memory]=t.mode;}
                    case "recall"->{long h=t.memories[t.memory];valid=h>0&&m.allowed(h,t.memoryModes[t.memory]);if(valid){t.hz=h;t.mode=t.memoryModes[t.memory];}}
                    case "relay"->{valid=e.device!=null&&(t.mode==Mode.APRS||(m.id().equals("ic_2730a")||m.id().equals("ft_991a")||m.id().equals("ic_9700"))&&t.mode.fm()&&t.offset!=0);if(valid)t.relay=!t.relay;}
                    case "antenna"->valid=e.device==null&&antenna(p,e.stack,a);
                    case "ptt","cw"->{return;}
                    case "aprs_wide"->{if(t.mode==Mode.APRS)s.aprsWide=!s.aprsWide;else valid=false;}
                    case "text"->{if(t.mode==Mode.FT8)valid=queueFt8(e,now,a,false);
                        else if(t.mode==Mode.APRS)AprsChannel.submit(e,a,now);
                        else valid=false;}
                    default->{return;}
                }
                }finally{ if(onB)t.leaveB(); }
                if(s.pending!=null&&!s.pending.matches(t)){s.pending=null;s.ft8State="已过期：频率或模式已变";}
                if(t.currentMode()!=previousMode||Math.abs(t.txHz()-previousTx)>50)s.clearExchange();
                if(t.txHz()!=previousTx||t.currentMode()!=previousMode){s.tuneUntil=0;s.tuneState="";}
                if(valid&& !Set.of("ptt","cw","text","antenna","aprs_wide").contains(c.op())){if(s.txUntil>0)stopTransmission(p,s,true);s.txUntil=0;
                    if(d!=null&&d.tuneFrequency>0&&!e.tuneMemory())d.clearMatch();e.save();}
            }
        }catch(IllegalArgumentException ex){valid=false;}
        if(!valid&&!a.equals("hold")){s.log("操作被拒：检查机型、波段、天线、供电或权限。");}
        if(!s.background&&!a.equals("hold")&&!a.equals("stream"))send(p,s,"update");
    }
    static boolean matchesStationGrid(Tuning tuning,String message){
        String end=message.substring(message.lastIndexOf(' ')+1);
        return !Ft8Messages.grid(end)||end.equals(tuning.grid4());
    }
    static boolean queueFt8(Endpoint e,long now,String text,boolean automatic){
        return queueFt8(e,now,text,automatic,false);
    }
    private static boolean queueFt8(Endpoint e,long now,String text,boolean automatic,boolean reply){return queueFt8(e,now,text,automatic,reply,0);}
    private static boolean queueFt8(Endpoint e,long now,String text,boolean automatic,boolean reply,long targetHz){
        // Auto-QSO QSYs the selected VFO to the remote station's frequency (like double-clicking a CQ in WSJT-X).
        if(automatic&&targetHz>0&&Math.abs(e.t.currentHz()-targetHz)>25&&e.model.allowed(targetHz,Mode.FT8)){
            Tuning t=e.t;boolean onB=t.bSelected&&t.hasB();
            if(onB)t.enterB();
            try{t.hz=targetHz;}finally{if(onB)t.leaveB();}
            e.save();
        }
        Session session=e.session;
        String error=Ft8Messages.validationError(text);
        if(error.isEmpty()&&!matchesStationGrid(e.t,Ft8Messages.normalize(text)))error="未排队：报文格网与电台设置不一致";
        if(error.isEmpty()&&(e.t.mode!=Mode.FT8||!e.permittedTx()))error="未排队：检查模式、天线、天调和供电";
        if(!error.isEmpty()){
            session.ft8State=error;
            return false;
        }
        session.pending=new Pending(Ft8Messages.nextSlot(now),Ft8Messages.normalize(text),e.t.hz,e.t.txHz(),automatic,reply);
        session.ft8State=reply?"自动应答已排队":automatic?"自动待发：下一时隙发送":"已排队：下一时隙发送";
        return true;
    }
    static void maybeAutoReply(Endpoint self,Ft8Rx rx,long now){
        Session session=self.session;
        if(now<session.lastAutoReplyTick)session.lastAutoReplyTick=-300;
        if(!ft8AutoReply||session.background||!session.ft8Auto||session.pending!=null||self.t.mode!=Mode.FT8
                ||RadioCatalog.band(rx.hz)!=RadioCatalog.band(self.t.rxHz())||Math.abs(rx.hz-self.t.rxHz())>6_000
                ||now-session.lastAutoReplyTick<300||self.device!=null&&!self.level().mayInteract(self.player,self.device.getBlockPos()))return;
        if(now>=session.exchangeUntil)session.clearExchange();
        String own=Ft8Messages.normalize(self.t.call);
        String reply=Ft8Messages.autoReply(own,session.autoTarget,session.ft8Called,rx.text,rx.snr,session.ftRrr);
        if(reply.isEmpty())return;
        if(queueFt8(self,now,reply,true,true,rx.hz))session.log("自动应答待发  "+reply);
    }
    private static void noteFt8Sent(Endpoint endpoint,Pending pending,long now){
        var session=endpoint.session;
        if(pending.reply){
            session.lastAutoReplyTick=now;
            Ft8Preferences.recordReply(endpoint.player,now);
        }
        String[] words=pending.message.split(" ");
        if(!words[1].equals(endpoint.t.call))return;
        long until=now+1800;
        if(words[0].equals("CQ")){
            session.clearExchange();session.ft8Called=true;session.exchangeUntil=until;
        }else if(words[2].equals("73"))session.clearExchange();
        else {session.autoTarget=words[0];session.ft8Called=false;session.exchangeUntil=until;}
    }
    static boolean antenna(ServerPlayer p,ItemStack r,String a){
        String old=GearItems.ant(r);if(a.equals(old)||!(a.isEmpty()||Set.of("rubber_duck","portable_yagi").contains(a)))return false;
        var inv=p.getInventory();
        if(!a.isEmpty()&&!p.hasInfiniteMaterials()){
            ItemStack stock=p.getOffhandItem();if(!stock.is(HamRadio.ITEMS.get(a))){stock=ItemStack.EMPTY;for(int i=0;i<inv.getContainerSize();i++){var it=inv.getItem(i);if(it.is(HamRadio.ITEMS.get(a))){stock=it;break;}}}
            if(stock.isEmpty())return false;stock.shrink(1);
        }
        GearItems.setAnt(r,a);if(!old.isEmpty()&&HamRadio.ITEMS.containsKey(old)&&!p.hasInfiniteMaterials())inv.placeItemBackInInventory(new ItemStack(HamRadio.ITEMS.get(old)));
        return true;
    }
    static boolean start(Endpoint e,long now,boolean cw){
        if(e.t.mode==Mode.FT8||!e.permittedTx()||cw!=(e.t.mode==Mode.CW)||e.session.chargedTick<=now&&!e.hasPower(txCost(e)))return false;
        if(e.t.tot&&e.session.totStart>0&&now-e.session.totStart>totSeconds*20)return false;
        e.session.txUntil=now+12;e.session.cw=cw;return true;
    }
    static boolean onAir(Endpoint e){return e.session.txUntil>e.level().getGameTime()&&e.permittedTx();}
    static long txCost(Endpoint e){return RadioPhysics.txEnergy(e.model.watts(e.t.txHz(),e.t.currentMode(),e.t.currentPower()),e.device==null);}
    static boolean chargeTx(Endpoint e,long now){
        if(now>=e.session.chargedTick){if(!e.consume(txCost(e))){stopTransmission(e.player,e.session,true);if(!e.session.background){e.session.log("发射中断：FE 不足");send(e.player,e.session,"update");}return false;}e.session.chargedTick=now+20;}return true;
    }
    static void voice(ServerPlayer p,byte[] data){
        if(data.length!=Packets.FRAME)return;Session s=sessions.get(p.getUUID());if(s==null)return;
        long now=p.level().getGameTime();if(now!=s.lastFrameTick){s.lastFrameTick=now;s.frames=0;}if(++s.frames>6)return;
        if(s.txUntil<=now)return;Endpoint e=endpoint(p,s);if(e==null||e.device!=null&&!p.level().mayInteract(p,e.device.getBlockPos())||!(e.t.mode.voice()||s.streamCw&&s.cw)||!onAir(e)||!chargeTx(e,now))return;
        s.heartbeat=now;if(s.streamCw&&s.cw||s.sstvHold)s.txUntil=Math.max(s.txUntil,now+10);
        route(e,data,null);
    }
    static void tick(MinecraftServer server){
        AuroraService.tick(server);Radiosonde.tick(server);
        if(server.getTickCount()%100==0)Radiosonde.broadcast(server);
        SatelliteService.refresh(SatelliteService.utc());
        RadioInterop.tick(server);
        for(var level:server.getAllLevels())AprsChannel.tick(level);
        for(var p:server.getPlayerList().getPlayers()){
            AntennaPlacement.tick(p);SatelliteService.tick(p);MeteorService.tick(p);WaveView.tick(p);
            Session s=sessions.get(p.getUUID());if(s==null)continue;long time=p.level().getGameTime();Endpoint e=endpoint(p,s);if(time-s.overloadAt>4)s.overload=0;
            if(s.txUntil<=time&&(s.txUntil>0||s.pttPrepared||s.satTxActive||s.dwRestoreMain!=null)){
                stopTransmission(p,s,true);
                if(s.background&&!s.audioListen){closeSession(p,false,false);continue;}
                e=endpoint(p,s);
            }
            if(e!=null){
                DualWatch dw=dwFor(e);
                int tickMode=(RadioCatalog.dual(e.model)&&e.t.hasB()&&!satelliteAutoOwnsRx(e))?e.t.dwMode:DualWatch.MAIN_ONLY;
                dw.tick(time*50,tickMode,e.t.bSelected,s.txUntil>time);
                double dt=s.lastHeatTick==Long.MIN_VALUE?0:Math.min(2,(time-s.lastHeatTick)/20.0);s.lastHeatTick=time;
                double maxW=Math.max(1,e.model.watts(e.t.txHz(),e.t.currentMode(),e.model.powers().length-1));
                double frac=s.txUntil>time?Math.min(1.2,e.watts()/maxW):0;
                s.paHeat=TxQuality.updateHeat(s.paHeat,frac,dt,e.device==null||e.model.handheld());
                boolean hot=s.paHeat>.7;if(hot&&!s.paWarned){s.paWarned=true;s.log("PA 温度偏高，热保护降额中");}else if(!hot&&s.paHeat<.45)s.paWarned=false;
                if(s.txUntil<=time)s.totStart=Long.MIN_VALUE;
                else{
                    if(s.totStart==Long.MIN_VALUE)s.totStart=time;
                    if(e.t.tot&&(time-s.totStart)/20.0>=totSeconds){stopTransmission(p,s,true);s.totStart=Long.MIN_VALUE;s.log(String.format(Locale.ROOT,"TOT 发射超时（%d 秒），已自动断发",(int)totSeconds));send(p,s,"update");}
                }
            }
            if(time-s.heartbeat>80||e==null&&device(p,s)==null){closeSession(p,true,true);continue;}
            if(e!=null){
                if(e.t.mode.carrierOnly()&&onAir(e)&&chargeTx(e,time))route(e,null,null);
                if(s.cw&&!s.streamCw&&onAir(e)&&chargeTx(e,time)){int frames=time%2==0?2:3;for(int i=0;i<frames;i++)route(e,CW,null);}
                {var aw=audioStateWatch(e);long ak=aw.hz()*32L+aw.mode().ordinal();if(time%4==0||ak!=s.lastAudioStateKey){s.lastAudioStateKey=ak;audioState(e);}}
                if(e.device==null&&time%20==0&&!s.background)e.consume(1);
                if(time-s.heardAt>24){s.signal=-160;s.snr=-60;s.budget="尚无信号";}
            }
            if(s.pending!=null&&time>=s.pending.due){
                Pending q=s.pending;s.pending=null;
                if(e==null||!q.matches(e.t)||!matchesStationGrid(e.t,q.message))s.ft8State="已过期：频率或模式已变";
                else if(q.automatic&&!s.ft8Auto||q.reply&&!ft8AutoReply)s.ft8State="已取消：自动发送已关闭";
                else if(!e.permittedTx()||e.device!=null&&!e.level().mayInteract(p,e.device.getBlockPos()))s.ft8State="未发送：天线、天调、供电或权限不满足";
                else if(time>q.due+40){s.pending=q.reschedule(time);s.ft8State="已错过时隙，重排至下一时隙";}
                else if(!e.consume(txCost(e)))s.ft8State="未发送：电量不足";
                else {
                    noteFt8Sent(e,q,time);
                    s.txUntil=time+253;
                    int n=route(e,null,q.message);
                    s.receiveFt8(new Ft8Rx(time/300,q.txHz(),0,e.t.call,q.message),time);
                    s.ft8State="已发送  "+n+" 台收到";
                    s.log("FT8 → "+n+" 台  "+q.message);
                }
            }
            if(!s.background&&time%5==0)send(p,s,"update");
        }
        for(var lvl:server.getAllLevels())for(Device rd:Device.loaded(lvl))if(rd.tuning!=null&&rd.tuning.relay&&rd.relayTOTBlockUntil>0&&lvl.getGameTime()-rd.relayInActiveTick>20)rd.relayTOTBlockUntil=0;
        qsoTickSave(System.currentTimeMillis());
        if(server.getTickCount()%5==0)SatelliteService.tickAutoTune(server);
        if(server.getTickCount()%600==0){long gt=server.overworld().getGameTime()*50;DW_STATES.values().removeIf(dw->dw.lastTouchMs>0&&gt-dw.lastTouchMs>300_000);}
        EmeLink.tick(server);
        WebBridge.tick(server);
    }
    static final byte[] CW=new byte[Packets.FRAME];
    static {for(int i=0;i<CW.length;i++)CW[i]=Packets.encode((int)(7200*Math.sin(2*Math.PI*700*i/16000.0)));}
    static void route(AprsChannel.Listener receiver,List<AprsChannel.Wave> bursts,long now,int frames,AprsChannel channel){
        channel.receive(receiver,bursts,now,frames);
    }
    static int route(Endpoint tx,byte[] data,String text){
        long txf=tx.t.txHz();Site src=tx.site(txf,true);if(src==null)return 0;
        RadioInterop.capture(tx,data);
        List<Endpoint> all=new ArrayList<>();for(ServerPlayer p:tx.level().players()){Endpoint e=endpoint(p,forSignal(p));if(e!=null)all.add(e);}
        double watts=tx.watts();int delivered=0;
        // Update ALC overdrive estimate from voice frame peaks (20 ms PCM chunk).
        if(data!=null&&(tx.t.mode==Mode.USB||tx.t.mode==Mode.LSB||tx.t.mode==Mode.AM||tx.t.mode.fm())){
            double peak=0;for(int i=0;i<data.length;i++)peak=Math.max(peak,Math.abs(Packets.decode(data[i]))/32768.0);
            tx.session.alcOverdrive+=(TxQuality.alcOverdriveDb(tx.t.micGain,peak)-tx.session.alcOverdrive)*.35;
        }else tx.session.alcOverdrive*=.9;
        long nowTicks=tx.level().getGameTime();
        long slot=data==null?0:nextAudioSlot(tx.session);
        WaveView.emission(tx,src);List<Relay> relays=new ArrayList<>();
        final List<SatelliteService.SatUp> satUps=SatelliteService.uplinksFor(tx,src,txf,tx.t.currentMode(),tx.t.currentTone(),watts);
        if(tx.t.currentMode().fm()){for(Device d:relayCandidates(tx.level(),nowTicks)){if(d.isRemoved()||d==tx.device)continue;
            if(relays.size()>=8)break;Tuning t=d.tuning;if(t==null||!t.relay||d==tx.device||!t.mode.fm()||t.tone!=0&&t.tone!=tx.t.currentTone()||t.offset==0||!freqMatch(t.hz,txf,t.mode)||!d.available(tx.level(),1))continue;
            Model model=RadioCatalog.BY_ID.get(d.kind);if(!model.allowed(t.txHz(),t.mode)||t.txHz()==txf)continue;
            var r=new Endpoint(tx.player,d,ItemStack.EMPTY,model,t,tx.session);var inbound=r.site(t.hz);var outbound=r.site(t.txHz(),true);if(inbound==null||outbound==null)continue;
            Budget one=link(tx.level(),txf,tx.t.currentMode(),src,inbound,watts,-200);
            if(one.snr>=t.mode.requiredSnr()&&one.signal>=-124+t.squelch*3){
                long now=tx.level().getGameTime();d.relayInActiveTick=now;
                if(d.relayTOTBlockUntil>now)continue;
                if(t.tot){if(d.relayTOTStart<=0||now-d.relayTOTStart>(long)(totSeconds*20)*2)d.relayTOTStart=now;
                    if(now-d.relayTOTStart>=(long)(totSeconds*20)){d.relayTOTBlockUntil=now+1200;d.relayTOTStart=0;continue;}}
                if(now>=d.relayPaidUntil&&r.consume(txCost(r)))d.relayPaidUntil=now+20;if(d.relayPaidUntil>now)relays.add(new Relay(r,outbound));
            }
        }}
        for(Endpoint rx:all){
            long now=rx.level().getGameTime();
            var pending=rx.session.pending;
            if(rx.player==tx.player||rx.device!=null&&rx.device==tx.device||onAir(rx)||!rx.hasPower(1)
                    ||pending!=null&&pending.dueAt(now,rx.t,rx.session.ft8Auto)&&rx.permittedTx())continue;
            Site dst=null;Budget b=null;Relay via=null;Tuning.Watch watch=null;ReceiverNoise.Parts noiseParts=null;
            EmeLink.PathResult bestEmeR=null;Tuning.Watch bestEmeW=null;Site bestEmeSite=null;double maxOverload=0;
            double bestFeNoise=-300,bestNoiseDelta=0;String bestFrontNote="";double bestOffsetHz=0;
            for(var channel:List.of(currentListenWatch(rx))){
                Site site=rx.site(channel.hz());if(site==null)continue;
                var parts=noisePartsFor(rx,channel.hz(),channel.mode(),rx.t.bandwidthFor(channel.mode()));
                var fe=frontEndEntry(rx,channel,site,all,nowTicks);
                double rxSignalDelta=RfFrontEnd.wantedSignalDeltaDb(rx.t.rfGain);
                double rxNoiseDelta=fe.noiseRise()+RfFrontEnd.preampNoiseDeltaDb(rx.t.rfGain,fe.overloaded());
                var ib=interferenceDetail(all,tx,rx,site,channel);
                double interfereEff=ib.totalDbm(),strongestEff=ib.strongestDbm();
                double attLoss=rx.t.rfGain==RfFrontEnd.RF_ATT?12:rx.t.rfGain==RfFrontEnd.RF_ATT_DEEP?20:0;
                double pNoiseFloor=parts.totalAtMixer(attLoss)+fe.noiseRise()+RfFrontEnd.preampNoiseDeltaDb(rx.t.rfGain,fe.overloaded())-radio.audio.NoiseBlanker.serverBonusDb(RadioAtmosphere.strength(rx.level(),rx.player.position()),rx.t.noiseBlanker);
                Budget candidate=null;Relay candidateRelay=null;
                boolean admitted=channel.mode()==Mode.CW
                    ?ChannelRules.cwPass(txf-channel.hz(),rx.t.cwPitch,rx.t.bandwidthFor(Mode.CW))
                    :(data==null||!ServerPlayNetworking.canSend(rx.player,Packets.ChannelFrame.TYPE)?freqMatch(txf,channel.hz(),channel.mode()):ChannelRules.pass(txf-channel.hz(),rx.t.bandwidthFor(channel.mode())));
                double ibAtt=interfereEff>-250?interfereEff+rxSignalDelta:interfereEff, stAtt=strongestEff>-250?strongestEff+rxSignalDelta:strongestEff;
                if(modeMatch(tx.t,channel)&&admitted){
                    String lk="lk|"+tx.player.getUUID()+"|"+txf+"|"+channel.hz()+"|"+channel.mode()+"|"+Math.round(src.pos.x*100)+"|"+Math.round(src.pos.y*100)+"|"+Math.round(src.pos.z*100)+"|"+Math.round(site.pos.x*100)+"|"+Math.round(site.pos.y*100)+"|"+Math.round(site.pos.z*100)+"|"+site.ant+"|"+site.polarMode+"|"+site.direction+"|"+watts+"|"+ibAtt+"|"+stAtt+"|"+pNoiseFloor+"|"+rxSignalDelta;
                    candidate=memoCompute(tx.level(),lk,()->{
                        ROUTE_LINK_SOLVES.incrementAndGet();
                        return link(tx.level(),txf,channel.mode(),src,site,watts,ibAtt,parts,stAtt,pNoiseFloor-parts.total(),rxSignalDelta);
                    });
                }
                RfFrontEnd.Overload candOv=candidate!=null&&candidate.signal>-150?RfFrontEnd.inChannel(RfFrontEnd.tierOf(rx.model.id(),rx.model.handheld()),candidate.signal-rxSignalDelta,watts,tx.model.handheld(),rx.t.rfGain):RfFrontEnd.Overload.CLEAN;
                double chOverload=Math.max(candOv.severity(),fe.overloaded()?Math.min(0.7,fe.noiseRise()/40.0):0);
                if(candidate!=null&&candOv.desenseDb()>0)candidate=candidate.penalize(candOv.desenseDb());
                if(candidate==null||candidate.snr<channel.mode().requiredSnr())for(Relay relay:relays){Endpoint r=relay.e;
                    if(r.device==rx.device||!modeMatch(r.t,channel)||!freqMatch(r.t.txHz(),channel.hz(),channel.mode()))continue;
                    var alt=link(tx.level(),r.t.txHz(),channel.mode(),relay.site,site,r.watts(),ibAtt,parts,stAtt,pNoiseFloor-parts.total(),rxSignalDelta);if(candidate==null||alt.snr>candidate.snr){candidate=alt;candidateRelay=relay;}
                }
                double chSatOffset=0;
                if(!satUps.isEmpty()){
                    String sk="sat|"+rx.player.getUUID()+"|"+channel.hz()+"|"+channel.mode()+"|"+rx.t.bandwidthFor(channel.mode())+"|"+Math.round(site.pos.x)+"|"+Math.round(site.pos.y)+"|"+Math.round(site.pos.z)+"|"+site.direction+"|"+site.ant+"|"+site.polarMode;
                    SatelliteService.SatEval satEv=memoCompute(tx.level(),sk,()->SatelliteService.evaluateWithUplinks(satUps,site,channel.hz(),channel.mode(),rx.t.bandwidthFor(channel.mode())));
                    if(satEv!=null){double snr=satEv.signalDbm()+rxSignalDelta-pNoiseFloor;if(candidate==null||snr>candidate.snr){
                        var bend=src.pos.lerp(site.pos,.5).add(SatelliteService.direction(satEv.look()).scale(96));
                        candidate=new Budget(satEv.signalDbm()+rxSignalDelta,snr,0,0,0,"satellite",bend);candidateRelay=null;chSatOffset=satEv.offsetHz();
                    }}
                }
                if(text!=null&&tx.t.currentMode()==Mode.FT8&&channel.mode()==Mode.FT8&&RadioCatalog.band(txf)!=null&&RadioCatalog.band(txf)==RadioCatalog.band(channel.hz())){
                    Budget captured=link(tx.level(),txf,Mode.FT8,src,site,watts,ibAtt,parts,stAtt,pNoiseFloor-parts.total(),rxSignalDelta);
                    var ftOv=RfFrontEnd.inChannel(RfFrontEnd.tierOf(rx.model.id(),rx.model.handheld()),captured.signal-rxSignalDelta,watts,tx.model.handheld(),rx.t.rfGain);
                    double ftSnr=captured.snr-ftOv.desenseDb();
                    chOverload=Math.max(chOverload,ftOv.severity());
                    double p=TxQuality.ft8DecodeProbability(ftSnr,Mode.FT8.requiredSnr());
                    if(p>=0.02&&captured.signal>=-160+channel.squelch()*1.5){
                        long slotId=now/300;String sender=((String[])text.split(" ")).length>1?text.split(" ")[1]:text;
                        if(TxQuality.ft8Decodes(ftSnr,Mode.FT8.requiredSnr(),slotId,sender,rx.player.getUUID().getLeastSignificantBits())){
                            int db=Math.clamp(TxQuality.ft8ReportDb(ftSnr),-50,49);
                            var message=new Ft8Rx(slotId,txf,db,sender,text,TxQuality.ft8AudioOffset(sender));
                            if(rx.session.receiveFt8(message,now)){qsoNoteFt8(rx.player,tx.player,message,txf,false);maybeAutoReply(rx,message,now);}
                        }
                    }
                    EmeLink.scheduleFt8For(rx.player.getUUID(),tx.player,src,txf,channel.hz(),text,rx.t,watts,ftSnr);
                }
                if(chOverload>maxOverload)maxOverload=chOverload;
                if(emeEnabled&&data!=null&&text==null&&(channel.mode().voice()||channel.mode()==Mode.CW)&&modeMatch(tx.t,channel)&&Math.abs(txf-channel.hz())<=2000){
                    String ek="em|"+tx.player.getUUID()+"|"+rx.player.getUUID()+"|"+txf+"|"+channel.hz()+"|"+channel.mode()+"|"+watts+"|"+rx.t.emeDopplerAuto+"|"+src.direction+"|"+site.direction;
                    EmeLink.PathResult er=memoCompute(tx.level(),ek,()->EmeLink.evaluate(tx.level(),src,site,txf,channel.mode(),watts,rx.t,Double.NaN));
                    if(er!=null&&er.snr()>=channel.mode().requiredSnr()&&Math.abs(er.shiftHz())<=radio.audio.ComplexMixer.MAX_OFFSET-80
                            &&(bestEmeR==null||er.snr()>bestEmeR.snr())&&(candidate==null||er.snr()>candidate.snr)){
                        bestEmeR=er;bestEmeW=channel;bestEmeSite=site;
                    }
                }
                if(candidate==null)continue;
                if(b==null||candidate.snr>b.snr){
                    b=candidate;via=candidateRelay;dst=site;noiseParts=parts;watch=channel;bestOffsetHz=chSatOffset;
                    bestFeNoise=fe.noiseRise();bestNoiseDelta=pNoiseFloor;
                    bestFrontNote=(fe.noiseRise()>=1.5?String.format(Locale.ROOT,"  前端阻塞+%.1fdB",fe.noiseRise()):"")+(rx.t.rfGain==RfFrontEnd.RF_ATT?"  ATT -12dB":rx.t.rfGain==RfFrontEnd.RF_ATT_DEEP?"  ATT -20dB":rx.t.rfGain==RfFrontEnd.RF_PREAMP?"  Preamp":"");
                }
            }
            rx.session.overload=maxOverload;rx.session.overloadAt=now;
            if(bestEmeR!=null&&bestEmeW!=null&&(b==null||bestEmeR.snr()>b.snr)){
                EmeLink.scheduleVoiceFor(rx.player.getUUID(),tx.player,src,bestEmeSite,bestEmeW,data,txf,bestEmeW.mode(),watts,rx.t,Double.NaN);
                continue;
            }
            if(b==null||watch==null||dst==null)continue;
            if(watch.mode().carrierOnly()&&!radio.audio.ChannelRules.carrier(!b.kind.equals("none"),b.snr,b.signal,watch.mode().requiredSnr()))continue;
            Session q=rx.session;boolean first=rx.level().getGameTime()-q.heardAt>20;
            if(!b.kind.equals("none")&&(q.heardAt!=now||q.heardHz!=watch.hz()||q.heardMode!=watch.mode()||b.signal>=q.signal)){
                q.signal=b.signal;q.snr=b.snr;q.budget=b.text()+bestFrontNote;q.rxDesense=bestFeNoise;q.heardAt=now;q.heardHz=watch.hz();q.heardMode=watch.mode();q.noiseBudget=noiseParts;
            }
            if(tx.t.currentMode().carrierOnly()||watch.mode().carrierOnly()){delivered++;continue;}
            boolean extended=data!=null&&ServerPlayNetworking.canSend(rx.player,Packets.ChannelFrame.TYPE);
            if(!ChannelRules.receives(!b.kind.equals("none"),extended,watch.squelch(),b.snr,b.signal,watch.mode().requiredSnr(),bestNoiseDelta)){
                if(!b.kind.equals("none")&&RadioCatalog.dual(rx.model)&&rx.t.hasB()&&!satelliteAutoOwnsRx(rx))dwFor(rx).noteSignal(now*50,rx.t.dwMode,false);
                continue;
            }
            if(!b.kind.equals("none")&&RadioCatalog.dual(rx.model)&&rx.t.hasB()&&!satelliteAutoOwnsRx(rx))dwFor(rx).noteSignal(now*50,rx.t.dwMode,true,watch.mode()==Mode.CW?900L:120L);
            if(data!=null&&text==null&&!b.kind.equals("none"))qsoNoteLive(rx,tx,b,watch,via,now);
            String call=tx.t.call.isBlank()?tx.player.getGameProfile().name():tx.t.call;
            if(text!=null)q.log(tx.t.currentMode()+"  "+call+": "+text);
            else if(data!=null&&(extended||ServerPlayNetworking.canSend(rx.player,Packets.Audio.TYPE))){
                tx.session.listeners.add(rx.player.getUUID());
                if(first)q.log("RX "+call+"  "+tx.t.currentMode()+"  "+String.format(Locale.ROOT,"%.1f dBm",b.signal));
                if(via!=null)tx.session.relayListeners.put(rx.player.getUUID(),watch.hz());
                else tx.session.relayListeners.remove(rx.player.getUUID());
                if(extended){
                    long source=tx.player.getUUID().getMostSignificantBits()^tx.player.getUUID().getLeastSignificantBits();
                    long carrier=via!=null?via.e.t.txHz():b.kind.equals("satellite")?SatelliteService.audioCarrier(tx,src):txf;
                    double offset=b.kind.equals("satellite")?Math.clamp(bestOffsetHz,-600.0,600.0):ChannelRules.offset(carrier,watch.hz(),tx.player.getUUID().hashCode(),rx.player.getUUID().hashCode(),0);
                    // SQ uses the summed channel's noise estimate, while each contributor keeps its own amplitude.
                    if(radio.audio.ComplexMixer.allowed(offset))ServerPlayNetworking.send(rx.player,new Packets.ChannelFrame(data,watch.mode().ordinal(),source,slot,
                        ChannelRules.gain(b.signal),(float)offset,false));
                }else ServerPlayNetworking.send(rx.player,new Packets.Audio(data,watch.mode().ordinal(),(float)Math.clamp((b.snr-2)/25,0,1)));
                WebBridge.playerAudio(rx.player,data,watch.mode(),ChannelRules.gain(b.signal),(float)Math.clamp((b.snr-2)/25,0,1),watch.hz(),b.snr);
            }
            if(via==null){
                Vec3 delta=dst.pos.subtract(src.pos);
                boolean overlaps=b.bend==null&&(b.kind.equals("direct")||b.kind.equals("obstructed"))
                    &&delta.lengthSqr()>0&&delta.length()<=WaveRange.BLOCKS
                    &&WaveView.emissionAxes(src).stream().anyMatch(axis->WaveView.sameRay(axis,delta));
                if(!overlaps)WaveView.tracePath(tx.level(),src.pos,dst.pos,b.kind,b.turns,txf,b.event,b.expiry);
            }
            else{
                var relayIn=via.e.site(via.e.t.hz);
                if(relayIn!=null){
                    var inbound=link(tx.level(),txf,tx.t.currentMode(),src,relayIn,watts,-200);
                    WaveView.tracePath(tx.level(),src.pos,relayIn.pos,"relay",inbound.turns,txf,inbound.event,inbound.expiry);
                }
                WaveView.tracePath(tx.level(),via.site.pos,dst.pos,"relay",b.turns,via.e.t.txHz(),b.event,b.expiry);
            }
            delivered++;
        }
        if(emeEnabled){
            if(text!=null&&tx.t.currentMode()==Mode.FT8)EmeLink.scheduleFt8For(tx.player.getUUID(),tx.player,src,txf,tx.t.currentHz(),text,tx.t,watts,-100.0);
            else if(data!=null&&text==null&&tx.t.currentMode()!=Mode.FT8){
                for(var w:tx.t.watches())if((w.mode().voice()||w.mode()==Mode.CW)&&Math.abs(txf-w.hz())<=2000){
                    Site selfSite=tx.site(w.hz());
                    if(selfSite!=null)EmeLink.scheduleVoiceFor(tx.player.getUUID(),tx.player,src,selfSite,w,data,txf,w.mode(),watts,tx.t,Double.NaN);
                }
            }
        }
        webBlockAudio(tx,data,src,watts,all,relays);
        WaveView.finishEmission(tx,src,delivered>0);
        return delivered;
    }
    /** Website listeners on placed radio blocks. Read-only: uses available() (no FE drain) and never creates a game session. */
    static void webBlockAudio(Endpoint tx,byte[] data,Site src,double watts,List<Endpoint> all,List<Relay> relays){
        if(data==null||!WebBridge.hasListeners())return;
        var want=WebBridge.listening();
        for(Device d:Device.loaded(tx.level())){
            if(!want.contains("d:"+d.serial)||!d.radio()||d.burnt||!d.enabled)continue;
            Tuning t=d.tuning;if(t==null)continue;
            Model model=RadioCatalog.BY_ID.get(d.kind);if(model==null)continue;
            Session vs=new Session(Origin.BLOCK,null,d.getBlockPos(),tx.level(),d.serial);
            Endpoint rx=new Endpoint(tx.player,d,ItemStack.EMPTY,model,t,vs);
            if(!rx.hasPower(1)||onAir(rx))continue;
            Budget best=null;Tuning.Watch watch=null;
            for(var channel:List.of(currentListenWatch(rx))){
                Site site=rx.site(channel.hz());if(site==null)continue;
                var parts=noiseParts(rx.level(),channel.hz(),channel.mode(),SpaceWeather.at(rx.level()),rx.player.position());
                Budget candidate=null;
                if(modeMatch(tx.t,channel)&&(ChannelRules.pass(tx.t.txHz()-channel.hz(),channel.mode().bandwidth())||freqMatch(tx.t.txHz(),channel.hz(),channel.mode())))
                    candidate=link(tx.level(),tx.t.txHz(),channel.mode(),src,site,watts,interferenceDetail(all,tx,rx,site,channel).totalDbm(),parts);
                if(candidate==null||candidate.snr<channel.mode().requiredSnr())for(Relay relay:relays){Endpoint r=relay.e;
                    if(!modeMatch(r.t,channel)||!freqMatch(r.t.txHz(),channel.hz(),channel.mode()))continue;
                    var alt=link(tx.level(),r.t.txHz(),channel.mode(),relay.site,site,r.watts(),interferenceDetail(all,tx,rx,site,channel).totalDbm(),parts);
                    if(candidate==null||alt.snr>candidate.snr)candidate=alt;
                }
                double sat=SatelliteService.satelliteSignal(tx,rx,channel.hz(),channel.mode());
                if(sat>-200){double snr=sat-parts.total();if(candidate==null||snr>candidate.snr)candidate=new Budget(sat,snr,0,0,0,"satellite",null);}
                if(candidate==null)continue;
                if(best==null||candidate.snr>best.snr){best=candidate;watch=channel;}
            }
            if(best==null||watch==null||watch.mode().carrierOnly())continue;
            if(!ChannelRules.receives(!best.kind.equals("none"),true,watch.squelch(),best.snr,best.signal,watch.mode().requiredSnr()))continue;
            WebBridge.blockAudio("d:"+d.serial,data,watch.mode(),ChannelRules.gain(best.signal),(float)Math.clamp((best.snr-2)/25,0,1),watch.hz(),best.snr);
        }
    }
    static long nextAudioSlot(Session s){
        long now=Math.floorDiv(System.nanoTime(),20_000_000L);
        return s.audioSlot=Math.min(now+4,Math.max(now-2,s.audioSlot+1));
    }
    private static final Map<String,DualWatch> DW_STATES=new HashMap<>();
    private static final Map<UUID,QsoLog.Book> QSO_BOOKS=new HashMap<>();
    private static Path qsoFile;
    private static boolean qsoDirty;
    private static long qsoLastSaveMs;

    static void qsoInit(MinecraftServer server){
        QSO_BOOKS.clear();
        qsoFile=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data").resolve("hamradio-qso.json");
        QSO_BOOKS.putAll(QsoLog.load(qsoFile));qsoDirty=false;qsoLastSaveMs=0;
    }
    static void qsoShutdown(){
        if(qsoDirty&&qsoFile!=null)try{QsoLog.save(qsoFile,QSO_BOOKS);}catch(Exception e){}
        QSO_BOOKS.clear();qsoFile=null;qsoDirty=false;
    }
    private static void qsoTickSave(long nowMs){
        if(qsoDirty&&qsoFile!=null&&nowMs-qsoLastSaveMs>=5000){
            qsoLastSaveMs=nowMs;
            try{QsoLog.save(qsoFile,QSO_BOOKS);qsoDirty=false;}catch(Exception ignored){}
        }
    }
    static void grantQso(ServerPlayer p,String id){
        if(p==null||p.level().getServer()==null)return;
        var server=p.level().getServer();
        if(!id.equals("first_contact")){var root=server.getAdvancements().get(HamRadio.id("qso/first_contact"));if(root!=null)p.getAdvancements().award(root,"done");}
        var holder=server.getAdvancements().get(HamRadio.id("qso/"+id));
        if(holder!=null)p.getAdvancements().award(holder,"done");
    }
    private static void checkPeerMilestones(ServerPlayer p,QsoLog.Book book){
        if(book==null)return;
        var st=QsoLog.stats(book);
        if(st.uniquePeers()>=10)grantQso(p,"ten_peers");
    }
    static void qsoNoteLive(Endpoint rx,Endpoint tx,Budget b,Tuning.Watch watch,Relay via,long nowTick){
        Session s=rx.session;
        boolean samePeer=s.qsoLastPeer!=null&&s.qsoLastPeer.equals(tx.player.getUUID().toString());
        if(samePeer&&nowTick-s.qsoLastAt<1200)return;
        s.qsoLastAt=nowTick;s.qsoLastPeer=tx.player.getUUID().toString();
        String call=tx.t.call.isBlank()?tx.player.getGameProfile().name():tx.t.call;
        double distKm=rx.player.position().distanceTo(tx.player.position())*RadioCatalog.distanceScale/1000.0;
        String report=QsoLog.report(b.signal(),b.snr(),watch.mode().name(),watch.hz());
        String path=QsoLog.pathLabel(b.kind(),via!=null);
        QsoLog.Book book=QSO_BOOKS.computeIfAbsent(rx.player.getUUID(),k->new QsoLog.Book());
        QsoLog.add(book,new QsoLog.Entry(System.currentTimeMillis(),call,tx.player.getUUID().toString(),watch.hz(),watch.mode().name(),report,path,distKm,"",b.signal()));
        qsoDirty=true;
        grantQso(rx.player,"first_contact");
        if(via==null&&"satellite".equals(b.kind))grantQso(rx.player,"first_sat");
        if(via==null&&"eme".equals(b.kind))grantQso(rx.player,"eme_contact");
        checkPeerMilestones(rx.player,book);
    }
    static void qsoNoteFt8(ServerPlayer rxp,ServerPlayer txp,Ft8Rx msg,long hz,boolean eme){
        QsoLog.Book book=QSO_BOOKS.computeIfAbsent(rxp.getUUID(),k->new QsoLog.Book());
        double distKm=txp!=null?rxp.position().distanceTo(txp.position())*RadioCatalog.distanceScale/1000.0:0;
        String path=eme?"月面反射":"直达/天波";
        QsoLog.add(book,new QsoLog.Entry(System.currentTimeMillis(),msg.sender(),txp!=null?txp.getUUID().toString():msg.sender(),hz,"FT8",Integer.toString(msg.snr()),path,distKm,msg.text(),-120));
        qsoDirty=true;
        grantQso(rxp,"first_ft8");
        checkPeerMilestones(rxp,book);
    }
    static void qsoNoteEme(ServerPlayer rp,UUID senderId,long hz,Mode mode,double signal,double snr,boolean selfEcho,Vec3 dstPos,Vec3 srcPos){
        long gt=rp.level().getGameTime();
        if(selfEcho)grantQso(rp,"first_eme");
        else {grantQso(rp,"eme_contact");ServerPlayer sp=rp.level().getServer().getPlayerList().getPlayer(senderId);if(sp!=null)grantQso(sp,"eme_contact");}
        Session s=sessions.get(rp.getUUID());
        long last=s!=null?s.qsoEmeLastAt:-10000;
        if(gt-last<1200)return;
        if(s!=null)s.qsoEmeLastAt=gt;
        QsoLog.Book book=QSO_BOOKS.computeIfAbsent(rp.getUUID(),k->new QsoLog.Book());
        double distKm=selfEcho?384400.0:dstPos.distanceTo(srcPos)*RadioCatalog.distanceScale/1000.0;
        String peer=selfEcho?(rp.getGameProfile().name()+"（自听）"):("台友-"+senderId.toString().substring(0,8));
        // Prefer sender's real callsign when online
        if(!selfEcho){ServerPlayer sp=rp.level().getServer().getPlayerList().getPlayer(senderId);if(sp!=null)peer=sp.getGameProfile().name();}
        String report=QsoLog.report(signal,snr,mode.name(),hz);
        QsoLog.add(book,new QsoLog.Entry(System.currentTimeMillis(),peer,selfEcho?"":senderId.toString(),hz,mode.name(),report,selfEcho?"月面反射（自听）":"月面反射",distKm,selfEcho?"延迟约2.56秒的自回声":"","+0".equals("")?0:signal));
        qsoDirty=true;
        grantQso(rp,"first_contact");
        checkPeerMilestones(rp,book);
    }
    static void qsoNoteEmeFt8Self(ServerPlayer rp,Ft8Rx msg,long hz,double signal,double snr,Vec3 dstPos){
        grantQso(rp,"first_eme");grantQso(rp,"first_ft8");
        long gt=rp.level().getGameTime();Session s=sessions.get(rp.getUUID());
        if(s!=null&&gt-s.qsoEmeLastAt<1200)return;
        if(s!=null)s.qsoEmeLastAt=gt;
        QsoLog.Book book=QSO_BOOKS.computeIfAbsent(rp.getUUID(),k->new QsoLog.Book());
        QsoLog.add(book,new QsoLog.Entry(System.currentTimeMillis(),rp.getGameProfile().name()+"（自听）","",hz,"FT8",Integer.toString(msg.snr()),"月面反射（自听）",384400.0,msg.text(),signal));
        qsoDirty=true;grantQso(rp,"first_contact");
    }
    static void qsoSend(ServerPlayer p,String notice){qsoSend(p,notice,0,12);}
    /** Server-side newest-first pagination with a hard JSON budget below Packets.State's 16,384-character wire cap. */
    static void qsoSend(ServerPlayer p,String notice,int page,int pageSize){
        if(!ServerPlayNetworking.canSend(p,Packets.State.TYPE))return;
        String json=QsoLog.pageJson(QSO_BOOKS.computeIfAbsent(p.getUUID(),k->new QsoLog.Book()),page,pageSize,notice);
        if(json.length()<=Packets.STATE_JSON_MAX)ServerPlayNetworking.send(p,new Packets.State("qso",json));
    }
    /** Commands for the EXHAM gameplay devices (beacon / broadcast / telescope / space screen). */
    private static boolean deviceKindCommand(ServerPlayer p,Device d,Packets.Control c){
        // 权限：常规操作需 access（owner 或 shared 公开）；从广播站取出唱片仅限 owner，
        // 否则任何路人都可把别人广播站里的唱片收进自己背包。
        boolean takingDisc=c.op().equals("bcast_disc")&&!d.disc.isEmpty();
        if(!d.access(p)||(takingDisc&&!d.owns(p)))return false;
        boolean valid=true;
        switch(c.op()){
            case "beacon_hz"->{long hz=parseHz(a(c));if(hz>0&&RadioCatalog.band(hz)!=null&&d.available(p.level(),1)){d.beaconHz=hz;d.sync();}else valid=false;}
            case "beacon_msg"->{String m=a(c);if(m.length()<=40&&m.chars().noneMatch(Character::isISOControl)&&d.available(p.level(),1)){d.beaconMsg=m;d.sync();}else valid=false;}
            case "bcast_hz"->{long hz=parseHz(a(c));if(hz>0&&RadioCatalog.band(hz)!=null&&d.available(p.level(),1)){d.bcastHz=hz;d.sync();}else valid=false;}
            case "bcast_disc"->{
                var hand=p.getMainHandItem();
                if(!d.disc.isEmpty()){var ref=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(HamRadio.id(d.disc));if(ref.isEmpty()||!p.getInventory().add(new ItemStack(ref.get().value())))return true;d.disc="";d.sync();}
                else if(hand.get(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE)!=null){d.disc=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(hand.getItem()).toString();hand.shrink(1);d.sync();}
                else valid=false;
            }
            case "observe"->{if(d.kind.equals("radio_telescope")&&d.observeTick==0&&d.available(p.level(),1)&&!d.burnt){d.observeTick=1;d.sync();}else valid=false;}
            case "stop_observe"->{if(d.kind.equals("radio_telescope")){d.observeTick=0;d.sync();}}
            default->valid=false;
        }
        return valid;
    }
    private static String a(Packets.Control c){return c.arg()==null?"":c.arg().trim();}
    private static long parseHz(String v){
        try{return Long.parseLong(v);}catch(NumberFormatException e){
            for(var b:RadioCatalog.bands)if(b.name().equals(v))return b.home();
            return 0;
        }
    }
    /** 场强仪：列出当前可收听/可观测的发射源（电台发射、信标、广播站、探空气球）。 */
    static void fieldScan(ServerPlayer p){
        record Src(String name,long hz,double x,double y,double z,double strength){}
        var out=new ArrayList<Src>();
        for(var en:List.copyOf(sessions.entrySet())){
            var s=en.getValue();if(s.txUntil<=p.level().getGameTime())continue;
            // endpoint(p,s) validates that s belongs to p, so passing the scanner's own player with
            // another player's session always returned null and radio TX sources never appeared.
            var srv=p.level().getServer();
            var tx=srv==null?null:srv.getPlayerList().getPlayer(en.getKey());
            if(tx==null)continue;
            var e=endpoint(tx,s);if(e==null)continue;
            var pos=e.player().position();
            out.add(new Src("电台 "+(e.t().call.isBlank()?"—":e.t().call),e.t().txHz(),pos.x,pos.y,pos.z,e.watts()));
        }
        for(var d:Device.loaded(p.level())){
            if(d.kind.equals("beacon_tx")&&d.available(p.level(),1)&&d.beaconHz>0)
                out.add(new Src("信标"+(d.beaconMsg.isBlank()?"":"「"+d.beaconMsg+"」"),d.beaconHz,d.getBlockPos().getX()+.5,d.getBlockPos().getY()+1,d.getBlockPos().getZ()+.5,2));
            if(d.kind.equals("broadcast_station")&&d.available(p.level(),1)&&d.bcastHz>0&&!d.disc.isEmpty())
                out.add(new Src("广播站",d.bcastHz,d.getBlockPos().getX()+.5,d.getBlockPos().getY()+1,d.getBlockPos().getZ()+.5,5));
        }
        var level=p.level();
        for(var s:Radiosonde.ACTIVE.values()){
            if(!s.dim().equals(level.dimension().identifier().toString()))continue;
            double t=level.getGameTime()-s.startTick();
            var pos=Radiosonde.sounderPosFor(s,t);
            out.add(new Src(s.call()+"（探空）",434_500_000L,pos.getX()+.5,pos.getY(),pos.getZ()+.5,3));
        }
        if(out.isEmpty()){p.sendSystemMessage(Component.literal("[场强仪] 未检测到任何发射源。"));return;}
        out.sort((x,y)->{
            double dx1=y.x()-p.getX(),dz1=y.z()-p.getZ(),dx0=x.x()-p.getX(),dz0=x.z()-p.getZ();
            return Double.compare(y.strength()/Math.max(16,Math.hypot(dx1,dz1)),x.strength()/Math.max(16,Math.hypot(dx0,dz0)));
        });
        int shown=0;
        for(var src:out){
            if(shown>=6)break;shown++;
            double dx=src.x()-p.getX(),dz=src.z()-p.getZ();
            double dist=Math.hypot(dx,dz);
            double bear=Math.toDegrees(Math.atan2(dx,-dz));
            double rel=((bear-p.getYRot())%360+540)%360-180;
            String dir=rel>=-22.5&&rel<22.5?"正前":rel<-112.5?"左后":rel<-67.5?"左":rel<-22.5?"左前":rel<22.5?"":rel<67.5?"右前":rel<112.5?"右":"右后";
            int bars=Math.clamp((int)Math.round(src.strength()*2*10/Math.max(16,dist)),1,10);
            p.sendSystemMessage(Component.literal(String.format(Locale.ROOT,"[场强仪] %s · %.3f MHz · %s %.0f m · %s",
                    src.name(),src.hz()/1e6,dir,dist,"▮".repeat(bars)+"▯".repeat(10-bars))));
        }
    }
    /** 若收音机正收到活跃广播（频率匹配、距离 ≤800 m、广播站供电且装有唱片），返回客户端播放信息。 */
    private static Map<String,Object> broadcastFor(Endpoint e){
        var level=e.player().level();long hz=e.t().rxHz();
        for(var d:Device.loaded(level)){
            if(!d.kind.equals("broadcast_station")||d.bcastHz!=hz||d.disc.isEmpty()||!d.available(level,1))continue;
            double dist=e.player().position().distanceTo(Vec3.atCenterOf(d.getBlockPos()));
            if(dist>800)continue;
            return Map.of("disc",d.disc,"vol",(int)Math.clamp(100-dist/8,10,100));
        }
        return null;
    }
    /** 深空射电望远镜观测完成：生成频谱与脉冲星发现。 */
    static void telescopeComplete(Device d){
        var level=(ServerLevel)d.getLevel();
        long utc=level.getGameTime()/20L;
        int activePsr=(int)Math.floorDiv(utc,3600L)%3;
        var rnd=new java.util.Random(d.serial().getMostSignificantBits()^utc);
        StringBuilder spec=new StringBuilder();
        for(int i=0;i<64;i++){
            double noise=8+rnd.nextDouble()*6;
            if(i==32+activePsr*6&&rnd.nextDouble()<0.9)noise=55+rnd.nextDouble()*30;
            spec.append((char)('0'+(int)Math.clamp(noise/6.5,0,9)));
        }
        d.lastSpec=spec.toString();
        String psr="PSR-26.2-"+(char)('A'+activePsr);
        String msg;
        if(activePsr>=0&&d.discovered.add(psr))msg="射电望远镜：发现脉冲星 "+psr+"！已收录（"+d.discovered.size()+"/3）";
        else if(activePsr>=0)msg="射电望远镜：收到已知脉冲星 "+psr+" 的脉冲";
        else msg="射电望远镜：本次观测只有宇宙背景噪声";
        for(ServerPlayer p:level.players())if(p.position().distanceToSqr(Vec3.atCenterOf(d.getBlockPos()))<48*48)AntennaPlacement.red(p,msg);
        d.sync();
    }
    static Path qsoExport(ServerPlayer p){
        QsoLog.Book book=QSO_BOOKS.computeIfAbsent(p.getUUID(),k->new QsoLog.Book());
        Path dir=p.level().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("hamradio-qso");
        Path file=dir.resolve(p.getGameProfile().name().replaceAll("[^A-Za-z0-9_.-]","_")+"-qso.csv");
        try{Files.createDirectories(dir);Files.writeString(file,QsoLog.toCsv(book),java.nio.charset.StandardCharsets.UTF_8);return file;}
        catch(Exception ex){return null;}
    }

    static DualWatch dwFor(Endpoint e){
        String key=e.device!=null?"d:"+e.device.serial:"h:"+GearItems.data(e.stack).getStringOr("serial",e.player.getUUID().toString());
        return DW_STATES.computeIfAbsent(key,k->new DualWatch());
    }
    static boolean satelliteAutoOwnsRx(Endpoint e){return e!=null&&e.t.satDopplerAuto&&e.t.satBaseRx>0;}
    /** The single channel this receiver is currently listening to under the active dual-watch mode. */
    static Tuning.Watch currentListenWatch(Endpoint rx){
        var t=rx.t;
        if(!RadioCatalog.dual(rx.model)||!t.hasB())return t.watches().get(0);
        if(satelliteAutoOwnsRx(rx))return t.watches().get(0);
        if(t.dwMode==DualWatch.MAIN_ONLY)return t.watches().get(t.bSelected?1:0);
        int slot=dwFor(rx).listenSlot(t.dwMode,t.bSelected);
        return t.watches().get(Math.clamp(slot,0,1));
    }
    /** IF/spectrum presentation channel: anchored to main VFO during idle hopping so 200 ms updates never alias; follows lock immediately. */
    static Tuning.Watch audioStateWatch(Endpoint e){
        var t=e.t;
        if(satelliteAutoOwnsRx(e))return t.watches().get(0);
        if(RadioCatalog.dual(e.model)&&t.hasB()&&t.dwMode!=DualWatch.MAIN_ONLY&&t.dwMode!=DualWatch.CROSS_BAND&&dwFor(e).isAlternating())
            return t.watches().get(t.bSelected?1:0);
        return currentListenWatch(e);
    }
    /** Applies dual-watch PTT slot decision on fresh TX start only; returns whether the user's selected VFO was overridden. */
    static boolean applyDualWatchTx(Endpoint e){
        if(e==null||!RadioCatalog.dual(e.model)||!e.t.hasB()||satelliteAutoOwnsRx(e))return false;
        boolean mainB=e.t.bSelected;
        int txSlot=dwFor(e).beginTx(e.t.dwMode,mainB,e.level().getGameTime()*50);
        e.t.bSelected=txSlot==1;
        boolean overrode=txSlot!=(mainB?1:0);
        e.session.dwRestoreMain=overrode?mainB:null;
        return overrode;
    }

    /** Transactional PTT/CW start and heartbeat refresh: tuning commands never enter here, failed starts roll back cleanly. */
    static void handlePtt(Endpoint e,Session s,long now,boolean cw,String a){
        Tuning t=e.t();
        boolean fresh=!s.pttPrepared||s.txUntil<=now;
        if(!fresh){
            // Heartbeat refresh from held PTT key: extend TX window only, never re-run beginTx (which would wipe dwRestoreMain).
            start(e,now,cw);
            return;
        }
        boolean prevMain=t.bSelected;
        Boolean prevRestore=s.dwRestoreMain;
        s.pttPrepared=false;
        boolean satPrepared=t.mode!=Mode.APRS&&SatelliteService.prepareTransmit(e);
        applyDualWatchTx(e);
        boolean started=t.mode!=Mode.APRS&&start(e,now,cw);
        if(started){
            s.pttPrepared=true;
            if(satPrepared)s.satTxActive=true;
            s.streamCw=s.cw&&a.equals("stream");s.heartbeat=now;
            if(!a.equals("hold")&&!a.equals("stream"))s.log("发射 "+t.currentMode()+"  "+t.txHz()+" Hz");
            e.save();
        }else{
            if(satPrepared)SatelliteService.restoreTransmit(e,t);
            t.bSelected=prevMain;s.dwRestoreMain=prevRestore;s.satTxActive=false;
            dwFor(e).resetPhase(t.dwMode,prevMain,now*50);
            e.save();
            if(!a.equals("hold"))s.log("操作被拒：检查机型、波段、天线、供电或权限。");
        }
    }

    /** Central TX stop: plays tail audio, restores any dual-watch/satellite TX VFO override, persists and clears TX flags. */
    static void stopTransmission(ServerPlayer p,Session s,boolean playTail){
        if(s==null)return;
        Endpoint e=p!=null?endpoint(p,s):null;
        if(e!=null){if(playTail)finishAudio(e);else{s.relayListeners.clear();s.listeners.clear();}}
        else{s.relayListeners.clear();s.listeners.clear();}
        if(e!=null){
            Tuning t=e.t();boolean dirty=false;
            if(s.satTxActive){SatelliteService.restoreTransmit(e,t);dirty=true;}
            if(s.dwRestoreMain!=null){t.bSelected=s.dwRestoreMain;dirty=true;}
            if(dirty)e.save();
        }else if(s.dwRestoreMain!=null||s.satTxActive){
            restoreOrphanTuning(p,s);
        }
        s.txUntil=0;s.cw=false;s.streamCw=false;s.sstvHold=false;
        s.pttPrepared=false;s.satTxActive=false;s.dwRestoreMain=null;s.satCompOffsetHz=0;
        WebBridge.flushRemainingAudio();
    }

    /** Replacing a player's session must clean up the previous session's temporary TX state before dropping it. */
    private static void putSession(ServerPlayer p,Session next){
        Session old=sessions.get(p.getUUID());
        if(old!=null&&old!=next)closeSession(p,false,true);
        sessions.put(p.getUUID(),next);
    }

    /** All session-removal paths funnel here so temporary TX VFOs and audio tails are never leaked. */
    static void closeSession(ServerPlayer p,boolean notifyClosed,boolean stopTx){
        if(p==null)return;
        Session s=sessions.get(p.getUUID());if(s==null)return;
        if(stopTx)stopTransmission(p,s,true);
        else{s.relayListeners.clear();s.listeners.clear();}
        if(notifyClosed&&!s.background&&p.isAlive())send(p,s,"closed");
        sessions.remove(p.getUUID(),s);
    }

    private static void restoreOrphanTuning(ServerPlayer p,Session s){
        if(p==null||s.serial==null)return;
        if(s.origin==Origin.HAND){
            for(int i=0;i<p.getInventory().getContainerSize();i++){
                ItemStack it=p.getInventory().getItem(i);
                if(it!=null&&it.getItem() instanceof GearItems.Handheld hm&&s.serial.toString().equals(GearItems.data(it).getStringOr("serial",""))){
                    Tuning t=Tuning.read(GearItems.data(it),hm.model);
                    if(s.satTxActive&&t.satBaseRx>0){
                        SatelliteService.Sat sat=SatelliteService.byId(SatelliteService.selected.getOrDefault(p.getUUID(),0));
                        SatelliteService.restoreDownlink(t,hm.model,sat,0,t.satDopplerAuto);
                    }
                    if(s.dwRestoreMain!=null)t.bSelected=s.dwRestoreMain;
                    if(!t.hasB())t.bSelected=false;
                    GearItems.update(it,tag->{CompoundTag cfg=t.tag();for(String k:cfg.keySet())tag.put(k,cfg.get(k));});
                    RadioDisplay.handheld(it,hm.model.id(),t).apply(it,GearItems.ant(it));
                    return;
                }
            }
        }
        if(p.level().getServer()==null)return;
        for(ServerLevel lvl:p.level().getServer().getAllLevels()){
            for(Device d:Device.loaded(lvl)){
                if(d.serial.equals(s.serial)&&d.tuning!=null){
                    Tuning t=d.tuning;
                    if(s.satTxActive)SatelliteService.restoreDeviceDownlink(d,t);
                    if(s.dwRestoreMain!=null)t.bSelected=s.dwRestoreMain;
                    if(!t.hasB())t.bSelected=false;
                    d.setChanged();d.refreshDisplay(lvl);return;
                }
            }
        }
    }

    static void audioState(Endpoint e){
        if(!ServerPlayNetworking.canSend(e.player,Packets.ChannelFrame.TYPE))return;
        if(e.session.background&&!e.session.audioListen)return;
        var level=e.level();var lw=audioStateWatch(e);var site=e.site(lw.hz());boolean enabled=site!=null&&e.hasPower(1)&&!onAir(e)
            &&!e.model.id().equals("repeater")&&(lw.mode().voice()||lw.mode()==Mode.CW||lw.mode()==Mode.APRS);
        double flash=RadioAtmosphere.strength(level,e.player.position());
        var data=new LinkedHashMap<String,Object>();
        data.put("active",enabled);data.put("open",lw.squelch()==0);data.put("txNoise",lw.squelch()==0);data.put("mode",lw.mode().ordinal());data.put("hz",lw.hz());
        data.put("storm",level.isThundering()?.23:0);data.put("flash",flash);data.put("noise",noisePartsFor(e,lw.hz(),lw.mode(),e.t.bandwidthFor(lw.mode())).totalAtMixer(e.t.rfGain==RfFrontEnd.RF_ATT?12:e.t.rfGain==RfFrontEnd.RF_ATT_DEEP?20:0));
        data.put("pitch",e.t.cwPitch);data.put("bandwidth",e.t.bandwidthFor(lw.mode()));data.put("filtNarrow",e.t.filterNarrow);data.put("overload",e.session.overload);data.put("nb",e.t.noiseBlanker);
        ServerPlayNetworking.send(e.player,new Packets.State("channel_state",JSON.toJson(data)));
    }
    static void finishAudio(Endpoint e){
        var s=e.session;
        if(!s.relayListeners.isEmpty()){
            for(var p:e.level().players()){
                var hz=s.relayListeners.get(p.getUUID());if(hz==null)continue;
                var rx=endpoint(p,forSignal(p));
                if(rx==null||!rx.t.watching(hz)||!rx.hasPower(1)||onAir(rx))continue;
                rx.session.rxTailUntil=e.level().getGameTime()+2;
                if(ServerPlayNetworking.canSend(p,Packets.ChannelFrame.TYPE)){
                    ServerPlayNetworking.send(p,new Packets.State("relay_tail",JSON.toJson(Map.of("frames",5))));
                }else if(ServerPlayNetworking.canSend(p,Packets.Audio.TYPE))for(int i=0;i<5;i++)ServerPlayNetworking.send(p,new Packets.Audio(new byte[Packets.FRAME],rx.t.rxMode().ordinal(),1));
            }
            s.relayListeners.clear();
        }
        TailAudio.end(e);
    }
    record Relay(Endpoint e,Site site){}
    static boolean freqMatch(long a,long b,Mode m){return Math.abs((long)a-b)<=switch(m){case CW->220;case FT8->25;case USB,LSB->190;case AM->500;case NFM,FM,APRS,DSTAR,C4FM->1000;};}
    /** A transmitter matches a watched channel, including the FM tone guard. */
    static boolean modeMatch(Tuning t,Tuning.Watch r){Mode m=t.currentMode();return (m==r.mode()||m.fm()&&r.mode().fm())&&(!r.mode().fm()||r.tone()==0||r.tone()==t.currentTone());}
    record Interference(double totalDbm,double strongestDbm){}
    static double interference(List<Endpoint> all,Endpoint tx,Endpoint rx,Site dst,Tuning.Watch watch){
        return interferenceDetail(all,tx,rx,dst,watch).totalDbm();
    }
    /** In-channel co-channel signals plus ALC splatter / excess FM deviation spilling from adjacent channels. */
    private record IbPart(UUID sender,long playerMost,long playerLeast,double levelDbm){}
    static Interference interferenceDetail(List<Endpoint> all,Endpoint tx,Endpoint rx,Site dst,Tuning.Watch watch){
        String key="ib|"+rx.player.getUUID()+"|"+watch.hz()+"|"+watch.mode()+"|"+Math.round(dst.pos.x*10)+"|"+Math.round(dst.pos.y*10)+"|"+Math.round(dst.pos.z*10);
        List<IbPart> parts=memoCompute(rx.level(),key,()->computeIbParts(all,tx,rx,dst,watch));
        double sum=-200,strongest=-300;int limit=0;
        for(var p:parts){
            if(p.sender().equals(tx.player.getUUID()))continue;
            if(++limit>10)break;
            sum=RadioPhysics.addDbm(sum,p.levelDbm());strongest=Math.max(strongest,p.levelDbm());
        }
        return new Interference(sum,strongest);
    }
    private static List<IbPart> computeIbParts(List<Endpoint> all,Endpoint ignore,Endpoint rx,Site dst,Tuning.Watch watch){
        INTERFERENCE_SOLVES.incrementAndGet();
        var out=new ArrayList<IbPart>();double half=watch.mode().bandwidth()/2.0;
        for(Endpoint t:all){
            if(t.player==rx.player||!onAir(t))continue;
            long df=Math.abs((long)t.t.txHz()-watch.hz());
            double txHalf=t.t.mode.fm()?TxQuality.fmDeviationSpread(t.t.mode.bandwidth(),t.session.alcOverdrive)*.5:half;
            boolean inBand=df<=Math.max(half,txHalf);
            double splat=inBand?0:TxQuality.splatterRelativeDb(t.session.alcOverdrive,df);
            if(!inBand&&splat<=-70)continue;
            Site s=t.site(t.t.txHz(),true);if(s==null)continue;
            double sig=link(t.level(),t.t.txHz(),watch.mode(),s,dst,t.watts(),-200).signal;
            out.add(new IbPart(t.player.getUUID(),0,0,inBand?sig:sig+splat));
        }
        return List.copyOf(out);
    }
    record FrontEntry(double noiseRise,boolean overloaded){}
    record FrontCache(long tick,Map<String,FrontEntry> map){}
    private static final Map<ServerLevel,FrontCache> FRONT_CACHE=new WeakHashMap<>();
    /** Off-channel strong-signal front-end blocking with a per-tick cache (safe under many voice frames per second). */
    static FrontEntry frontEndEntry(Endpoint rx,Tuning.Watch watch,Site dst,List<Endpoint> all,long tick){
        String key=rx.player.getUUID()+"|"+watch.hz()+"|"+watch.mode().ordinal()+"|"+rx.t.rfGain+"|"+rx.t.bandwidthFor(watch.mode());
        var cached=FRONT_CACHE.get(rx.level());
        if(cached==null||cached.tick!=tick){cached=new FrontCache(tick,new HashMap<>());FRONT_CACHE.put(rx.level(),cached);}
        FrontEntry hit=cached.map.get(key);if(hit!=null)return hit;
        long halfBw=Math.round(rx.t.bandwidthFor(watch.mode())*.5),maxSpan=RadioCatalog.hf(watch.hz())?500_000L:5_000_000L;
        double b1=-300,b2=-300;int checked=0;
        for(Endpoint t:all){
            if(t==rx||t.player==rx.player||!onAir(t))continue;
            long df=Math.abs((long)t.t.txHz()-watch.hz());if(df<=halfBw||df>maxSpan)continue;
            Site s=t.site(t.t.txHz(),true);if(s==null)continue;
            // Cheap free-space pre-screen before full multi-path link solve.
            double dist=s.pos.distanceTo(dst.pos)*RadioCatalog.distanceScale;
            if(30+10*Math.log10(Math.max(.01,t.watts()))+20-RadioPhysics.freeSpace(Math.max(1,t.t.txHz()/1e6),Math.max(1,dist))<-125)continue;
            double level=link(t.level(),t.t.txHz(),watch.mode(),s,dst,t.watts(),-200).signal;
            if(level>b1){b2=b1;b1=level;}else if(level>b2)b2=level;
            if(++checked>=10)break;
        }
        var fr=RfFrontEnd.blocking(RfFrontEnd.tierOf(rx.model.id(),rx.model.handheld()),b1,b2,rx.t.rfGain);
        FrontEntry out=new FrontEntry(fr.noiseRiseDb(),fr.overloaded());
        if(cached.map.size()<512)cached.map.put(key,out);
        return out;
    }
    static double polarizationLoss(Site src,Site dst,Vec3 ray){
        if(YagiDesign.isKind(src.ant())||YagiDesign.isKind(dst.ant()))return EmeLink.polarizationLoss(src,dst,ray,0,src.hz/1e6,2.5,false);
        if(src.fixedAim==null&&dst.fixedAim==null)return src.vertical()==dst.vertical()?0:18;
        Vec3 a=src.polarization(ray),b=dst.polarization(ray);
        if(a.lengthSqr()<.001||b.lengthSqr()<.001)return 18;
        double cosine=a.dot(b);
        return -10*Math.log10(Math.clamp(cosine*cosine,Math.pow(10,-1.8),1));
    }
    static Budget link(ServerLevel level,long hz,Mode mode,Site src,Site dst,double watts,double interfere){
        return link(level,hz,mode,src,dst,watts,interfere,noiseParts(level,hz,mode,SpaceWeather.at(level),dst.pos));
    }
    static Budget link(ServerLevel level,long hz,Mode mode,Site src,Site dst,double watts,double interfere,ReceiverNoise.Parts parts){
        return link(level,hz,mode,src,dst,watts,interfere,parts,-300,0,0);
    }
    static Budget link(ServerLevel level,long hz,Mode mode,Site src,Site dst,double watts,double interfere,ReceiverNoise.Parts parts,double strongestIb,double rxNoiseDeltaDb,double rxSignalDeltaDb){
        Vec3 delta=dst.pos.subtract(src.pos);
        Vec3 direction=delta.lengthSqr()<.01?new Vec3(0,0,1):delta.normalize();
        double mhz=hz/1e6, scale=RadioCatalog.distanceScale;
        double distance=Math.max(1,delta.length()*scale);
        double txLoss=RadioPhysics.coax(mhz,src.coax), rxLoss=RadioPhysics.coax(mhz,dst.coax);
        double noiseBase=parts.total()+rxNoiseDeltaDb;
        double noise=RadioPhysics.addDbm(noiseBase,interfere);
        double coupled=src.coupling+dst.coupling;
        double base=LinkMath.received(watts,txLoss,rxLoss,0,0,0,coupled);
        boolean ground=src.forceGround()||dst.forceGround(), skyOnly=src.forceSky()||dst.forceSky();
        double path=1e6, signal=-1e6;
        String kind="none";
        Vec3 bend=null;
        if((src.rotator!=null&&!src.rotator.pathAvailable)||(dst.rotator!=null&&!dst.rotator.pathAvailable))
            return new Budget(signal,signal-noise,path,txLoss,rxLoss,kind,null);
        if(!skyOnly){
            if(RadioCatalog.hf(hz)&&ground){
                var a=groundAt(level,src.pos);var b=groundAt(level,dst.pos);
                boolean sea=a==RfDetail.Ground.SEA&&b==RfDetail.Ground.SEA;
                path=RotatorPropagation.groundLoss(mhz,distance,sea)+(RfDetail.groundCorrection(a,mhz,distance)+RfDetail.groundCorrection(b,mhz,distance))*.5;
                Vec3 horizontal=new Vec3(delta.x,0,delta.z).normalize();
                signal=base+src.gain(horizontal)+dst.gain(horizontal.scale(-1))-path-(!src.vertical()||!dst.vertical()?14:0);
                kind="surface";
            }else{
                double rain=level.isRaining()?RfDetail.rainLoss(mhz,distance,level.isThundering(),Math.asin(Math.clamp(direction.y,-1,1)),src.vertical()):0;
                path=LinkMath.directPath(mhz,distance,Math.hypot(delta.x,delta.z)*scale,radioHeight(level,src.pos),radioHeight(level,dst.pos),occlusion(level,src.pos,dst.pos),rain);
                double blocked=path-RadioPhysics.freeSpace(mhz,distance)-rain;
                signal=LinkMath.received(watts,txLoss,rxLoss,src.gain(direction),dst.gain(direction.scale(-1)),path,polarizationLoss(src,dst,direction)+coupled);
                kind=blocked>=2.7?"obstructed":"direct";
            }
        }
        double sigAdj=signal+rxSignalDeltaDb;
        double noiseForSig=mode.fm()&&strongestIb>-250?RfFrontEnd.fmEffectiveNoiseDbm(sigAdj,interfere,strongestIb,noiseBase):noise;
        Budget best=new Budget(sigAdj,sigAdj-noiseForSig,path,txLoss,rxLoss,kind,bend);
        Budget second=null;boolean hadSky=false;
        if(!ground){
            double txHeight=Double.NaN,rxHeight=Double.NaN;
            for(var candidate:skyPaths(level,hz,src.pos,dst.pos)){
                boolean sky=candidate.hops()>0;
                if(skyOnly&&!sky)continue;
                double txGain=sky&&src.rotator==null&&src.fixedAim==null?-.5:src.gain(candidate.tx());
                double rxGain=sky&&dst.rotator==null&&dst.fixedAim==null?-.5:dst.gain(candidate.rx());
                double pol=polarizationLoss(src,dst,candidate.tx());
                if(sky){
                    if(!hadSky){txHeight=radioHeight(level,src.pos);rxHeight=radioHeight(level,dst.pos);hadSky=true;}
                    txGain+=src.heightGain(candidate.tx(),txHeight);
                    rxGain+=dst.heightGain(candidate.rx(),rxHeight);
                }
                double raw=base+txGain+rxGain-candidate.loss()-pol;
                double db=raw+rxSignalDeltaDb, candNoise=mode.fm()&&strongestIb>-250?RfFrontEnd.fmEffectiveNoiseDbm(db,interfere,strongestIb,noiseBase):noise;
                if(db>best.signal){second=best;best=new Budget(db,db-candNoise,candidate.loss(),txLoss,rxLoss,candidate.kind(),candidate.points().getFirst(),candidate.points(),candidate.event(),candidate.expiry());}
                else if(second==null||db>second.signal)second=new Budget(db,db-candNoise,candidate.loss(),txLoss,rxLoss,candidate.kind(),null);
            }
        }
        if(hadSky&&second!=null&&best.signal-second.signal<24){
            double phase=(best.path-second.path)*.31+Math.hypot(delta.x,delta.z)*.007+mhz;
            double qsb=RfDetail.twoRayDb(second.signal-best.signal,level.getGameTime(),phase);
            best=new Budget(best.signal+qsb,best.snr+qsb,best.path-qsb,best.txLine,best.rxLine,best.kind,best.bend,best.turns,best.event,best.expiry);
        }
        return best;
    }
    private record SkyKey(long hz,Vec3 a,Vec3 b){}
    private record SkyCache(long tick,Map<SkyKey,List<RadioSky.Path>> paths){}
    private static final Map<ServerLevel,SkyCache> SKY_CACHE=new WeakHashMap<>();
    static Ionosphere.Field ionosphere(ServerLevel level){return new Ionosphere.Field(level.getDefaultClockTime(),SatelliteService.latitude(),SatelliteService.longitude(),RadioCatalog.distanceScale);}
    private static double radioHeight(ServerLevel level,Vec3 p){
        var pos=BlockPos.containing(p);
        return level.hasChunkAt(pos)?p.y-level.getHeight(Heightmap.Types.MOTION_BLOCKING,pos.getX(),pos.getZ()):3;
    }
    private static RfDetail.Ground groundAt(ServerLevel level,Vec3 p){
        var col=BlockPos.containing(p.x,level.getSeaLevel(),p.z);
        if(!level.hasChunkAt(col))return RfDetail.Ground.SOIL;
        var top=new BlockPos(col.getX(),level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,col.getX(),col.getZ())-1,col.getZ());
        var state=level.getBlockState(top);
        if(state.getFluidState().is(net.minecraft.tags.FluidTags.WATER))
            return level.getBiome(top).is(net.minecraft.tags.BiomeTags.IS_OCEAN)?RfDetail.Ground.SEA:RfDetail.Ground.FRESH;
        String name=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        if(name.contains("sand")||name.contains("terracotta")||name.contains("snow"))return RfDetail.Ground.DRY;
        if(name.contains("brick")||name.contains("concrete")||name.contains("planks"))return RfDetail.Ground.BUILT;
        return RfDetail.Ground.SOIL;
    }
    static RadioSky.Surface radioSurface(ServerLevel level){
        return new RadioSky.Surface(){
            private BlockPos column(Vec3 p){return BlockPos.containing(p.x,level.getSeaLevel(),p.z);}
            @Override public Vec3 bounce(Vec3 p){
                var column=column(p);
                if(!level.hasChunkAt(column))return p;
                return new Vec3(p.x,level.getHeight(Heightmap.Types.MOTION_BLOCKING,column.getX(),column.getZ())+.75,p.z);
            }
            @Override public double reflect(Vec3 p){
                var column=column(p);
                if(!level.hasChunkAt(column))return Double.POSITIVE_INFINITY;
                var ground=BlockPos.containing(p).below();
                var state=level.getBlockState(ground);
                if(state.isAir()||!level.canSeeSky(ground.above()))return Double.POSITIVE_INFINITY;
                return state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)?5:12;
            }
            @Override public double reflect(Vec3 p,double elevation,double mhz){
                if(!Double.isFinite(reflect(p)))return Double.POSITIVE_INFINITY;
                return RfDetail.bounce(groundAt(level,p),mhz,elevation);
            }
            @Override public double obstruction(Vec3 a,Vec3 b){return occlusion(level,a,b);}
        };
    }
    private static List<RadioSky.Path> skyPaths(ServerLevel level,long hz,Vec3 a,Vec3 b){
        if(hz>54_000_000&&(hz<144_000_000||hz>148_000_000))return List.of();
        long tick=level.getGameTime();var cache=SKY_CACHE.get(level);
        if(cache==null||cache.tick!=tick){cache=new SkyCache(tick,new HashMap<>());SKY_CACHE.put(level,cache);}
        var key=new SkyKey(hz,a,b);var previous=cache.paths.get(key);if(previous!=null)return previous;
        var field=ionosphere(level);var surface=radioSurface(level);var result=new ArrayList<RadioSky.Path>();
        double mhz=hz/1e6;
        if(RadioCatalog.hf(hz))for(var hop:RadioSky.hops(field,mhz,a,b,surface)){
            var kind=hop.number()==1?"sky":"sky_"+hop.number();
            result.add(new RadioSky.Path(kind,hop.number(),hop.loss(),RadioSky.ray(a,b,hop.txEl()),RadioSky.ray(b,a,hop.rxEl()),hop.peaks(),0,Long.MAX_VALUE));
        }
        if(hz>=50_000_000&&hz<=54_000_000){
            var mid=a.lerp(b,.5);var weather=field.at(field.at(mid.x,mid.z)).weather();
            var es=RotatorPropagation.sporadicE(mhz,Math.hypot(b.x-a.x,b.z-a.z)*field.scale(),weather);
            if(es!=null){double el=Math.toRadians(es.el());
                result.add(new RadioSky.Path("sky_e",1,es.loss(),RadioSky.ray(a,b,el),RadioSky.ray(b,a,el),
                    List.of(mid.add(0,Math.min(160,Math.tan(el)*Math.hypot(b.x-a.x,b.z-a.z)*.5),0)),0,Long.MAX_VALUE));
            }
        }
        var scatter=RadioSky.scatter(field,mhz,a,b,surface);if(scatter!=null)result.add(scatter);
        if(hz>=50_000_000){
            var feed=MeteorService.feed(level);
            for(var trail:feed.trails()){
                var candidate=RadioSky.meteor(mhz,a,b,field.scale(),trail,feed.clock(),surface);
                if(candidate!=null)result.add(candidate);
            }
        }
        if(hz>=144_000_000&&hz<=148_000_000){
            var ap=RadioSky.aurora(mhz,a,b,field.scale(),surface);
            if(ap!=null)result.add(ap);
        }
        var list=List.copyOf(result);if(cache.paths.size()<384)cache.paths.put(key,list);return list;
    }
    static double noise(ServerLevel level,long hz,Mode mode,Vec3 at){return noiseParts(level,hz,mode,SpaceWeather.at(level),at).total();}
    private record NoiseArea(int x,int z){}
    private record NoiseCell(long bucket,int kind){}
    private static final Map<ServerLevel,Map<NoiseArea,NoiseCell>> NOISE_AREAS=new WeakHashMap<>();
    static int environment(ServerLevel level,Vec3 at){
        int preset=ENVIRONMENTS.indexOf(noiseEnvironment);if(preset>=0&&preset<4)return preset;
        BlockPos block=BlockPos.containing(at);var area=new NoiseArea(block.getX(),block.getZ());
        long now=level.getGameTime()/100;var cache=NOISE_AREAS.computeIfAbsent(level,k->new HashMap<>());
        var prev=cache.get(area);if(prev!=null&&prev.bucket==now)return prev.kind;
        // Systematic samples, 8 blocks apart inside the 64-block circular window. No chunk loads.
        int[] counts={0,0};
        for(int dx=-64;dx<=64;dx+=8)for(int dz=-64;dz<=64;dz+=8){
            if(dx*dx+dz*dz<=64*64)sampleNoise(level,block.getX()+dx,block.getZ()+dz,counts);
        }
        if(counts[1]<49){
            counts=new int[2];int x0=Math.floorDiv(block.getX(),32)*32,z0=Math.floorDiv(block.getZ(),32)*32;
            for(int x=4;x<32;x+=8)for(int z=4;z<32;z+=8)sampleNoise(level,x0+x,z0+z,counts);
        }
        int hit=counts[0],loaded=counts[1];
        int kind=loaded<4?1:hit*2>=loaded?3:hit*5>=loaded?2:hit>0?1:0;
        if(cache.size()>=256)cache.entrySet().removeIf(e->e.getValue().bucket!=now);
        if(cache.size()<256)cache.put(area,new NoiseCell(now,kind));return kind;
    }
    private static void sampleNoise(ServerLevel level,int x,int z,int[] counts){
        if(!level.hasChunkAt(new BlockPos(x,level.getSeaLevel(),z)))return;
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1;
        var state=level.getBlockState(new BlockPos(x,y,z));
        var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path=id.getPath();counts[1]++;
        if(!id.getNamespace().equals("minecraft")||path.contains("brick")||path.contains("concrete")||path.contains("planks")||path.contains("terracotta")||path.contains("glass")||path.contains("redstone")||path.startsWith("cut_copper"))counts[0]++;
    }
    private static double thunderNoise(ServerLevel level){return level.isThundering()?3+WeatherPhysics.lightningNoise(level.getGameTime()):0;}
    static ReceiverNoise.Parts noiseParts(ServerLevel level,long hz,Mode mode,SpaceWeather.Conditions weather,Vec3 at){
        return noiseParts(level,hz,mode,weather,at,mode==Mode.APRS?3000:mode.bandwidth());
    }
    static ReceiverNoise.Parts noiseParts(ServerLevel level,long hz,Mode mode,SpaceWeather.Conditions weather,Vec3 at,int bw){
        return noiseParts(level,hz,mode,weather,at,bw,0.8);
    }
    static ReceiverNoise.Parts noiseParts(ServerLevel level,long hz,Mode mode,SpaceWeather.Conditions weather,Vec3 at,int bw,double nfDb){
        double thunder=thunderNoise(level);
        int kind=environment(level,at);
        if(legacyNoise)return ReceiverNoise.legacy(hz,bw,weather.extraNoise(),thunder,kind);
        return ReceiverNoise.parts(hz,bw,kind,weather.sunlight(),RadioCatalog.hf(hz)?weather.extraNoise():0,thunder,nfDb);
    }
    static ReceiverNoise.Parts noisePartsFor(Endpoint e,long hz,Mode mode,int bw){
        return noiseParts(e.level(),hz,mode,SpaceWeather.at(e.level()),e.player.position(),bw,RfFrontEnd.modelNfDb(e.model,hz));
    }
    record Peak(long hz,String mode,int bandwidth,double dbm){}
    static List<Peak> spectrum(Endpoint rx){
        String key="spec|"+rx.player.getUUID()+"|"+rx.t.currentHz()+"|"+rx.t.currentMode()+"|"+rx.player.getBlockX()+"|"+rx.player.getBlockY()+"|"+rx.player.getBlockZ()+"|"+rx.session.txUntil;
        return memoCompute(rx.level(),key,()->computeSpectrum(rx));
    }
    private static List<Peak> computeSpectrum(Endpoint rx){
        long center=rx.t.currentHz(),now=rx.level().getGameTime();
        var dest=rx.site(center);var result=new ArrayList<Peak>();if(dest==null||!rx.hasPower(1))return result;
        Endpoint self=endpoint(rx.player,sessions.get(rx.player.getUUID()));
        if(self!=null&&self.session.txUntil>now)result.add(new Peak(self.t.txHz(),self.t.currentMode().name(),self.t.currentMode().bandwidth(),-36));
        for(var player:rx.level().players()){
            if(player==rx.player)continue;
            Endpoint tx=endpoint(player,sessions.get(player.getUUID()));if(tx==null)continue;
            long carrier=tx.t.txHz();double db;
            {
                if(!onAir(tx))continue;
                Site src=tx.site(carrier,true);if(src==null)continue;
                db=link(rx.level(),carrier,tx.t.currentMode(),src,dest,tx.watts(),-200).signal;
                if(Math.abs(carrier-center)>25_000D)continue;
            }
            result.add(new Peak(carrier,tx.t.currentMode().name(),tx.t.currentMode().bandwidth(),db));if(result.size()>=18)break;
        }return result;
    }
    static double occlusion(ServerLevel l,Vec3 a,Vec3 b){
        double len=a.distanceTo(b);int n=(int)Math.min(64,Math.max(1,Math.ceil(len)));int blocks=0,unknown=0;
        BlockPos last=null;for(int i=1;i<n;i++){BlockPos e=BlockPos.containing(a.lerp(b,i/(double)n));if(e.equals(last))continue;last=e;
            if(!l.hasChunkAt(e)){unknown++;continue;}if(l.getBlockState(e).canOcclude())blocks++;
        }return Math.min(55,blocks*2.7+unknown*.16);
    }
}
