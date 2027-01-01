package radio;

import net.minecraft.nbt.CompoundTag;
import radio.RadioCatalog.*;

import java.util.ArrayList;
import java.util.List;

final class Tuning {
    long hz, second;
    int tail;
    private Mode modeB;
    private int offsetB,toneB,powerB=1,stepB=5,squelchB,tailB;
    /** Which of the two watched channels the operator is currently on. */
    boolean bSelected;
    private boolean inB;
    private long stashHz;
    private Mode stashMode;
    private int stashOffset,stashTone,stashSquelch,stashStep,stashPower,stashTail;

    int step=5, power=1, squelch=0, offset, tone, memory;
    // Shared front-end / DSP / mic settings (apply to both A and B channels on this radio).
    int rfGain=0, micGain=1, cwPitch=700;
    boolean filterNarrow, tot;
    boolean noiseBlanker;
    int keyerMode;
    final String[] cwMacros = {"CQ CQ DE ", "QRZ?", "599", "73", "TU"};
    /** Dual-watch mode: 0 主信道收发, 1 DWR 双频响应, 2 XB 主发副收, 3 DW 主发双收. Active when VFO B exists on dual radios. */
    int dwMode = 1;
    /** Auto Doppler correction for Moon-bounce (EME) paths; enabled by default and remembered per radio. */
    static volatile boolean defaultEmeDopplerAuto=true;
    static volatile boolean defaultSatDopplerAuto=true;
    boolean emeDopplerAuto=defaultEmeDopplerAuto;
    /** Satellite tracking auto frequency select + Doppler CAT compensation; enabled by default and remembered per radio. */
    boolean satDopplerAuto=defaultSatDopplerAuto;
    long satBaseRx,satBaseTx,satLastA,satLastB,satFollowId;
    Mode mode;
    String call="", grid="";
    String grid4(){return Ft8Messages.grid4(grid);}
    boolean relay;
    final long[] memories=new long[8];
    final Mode[] memoryModes=new Mode[8];
    Tuning(Model m){ hz=m.home();mode=m.initial(); }
    static Tuning read(CompoundTag tag,Model m){
        Tuning t=new Tuning(m); t.hz=tag.getLongOr("frequency",t.hz); t.mode=parseSaved(tag.getStringOr("mode",t.mode.name()),t.mode);
        t.step=Math.clamp(tag.getIntOr("step",5),0,RadioCatalog.STEPS.length-1);t.power=Math.clamp(tag.getIntOr("power",1),0,m.powers().length-1);
        t.squelch=Math.clamp(tag.getIntOr("sql",0),0,9); int limit=m.id().equals("repeater")?35_000_000:20_000_000;t.offset=Math.clamp(tag.getIntOr("offset",0),-limit,limit);
        t.tone=Math.clamp(tag.getIntOr("tone",0),0,4541);t.call=tag.getStringOr("call","");t.relay=tag.getBooleanOr("relay",false); t.memory=Math.clamp(tag.getIntOr("memory",0),0,7);
        t.rfGain=Math.clamp(tag.getIntOr("rfGain",0),0,3);t.micGain=Math.clamp(tag.getIntOr("micGain",1),0,2);t.cwPitch=Math.clamp(tag.getIntOr("cwPitch",700),500,800);t.filterNarrow=tag.getBooleanOr("filterNarrow",false);t.tot=tag.getBooleanOr("tot",false);t.dwMode=Math.clamp(tag.getIntOr("dw_mode",1),0,3);t.noiseBlanker=tag.getBooleanOr("noiseBlanker",false);t.keyerMode=Math.clamp(tag.getIntOr("keyer_mode",0),0,3);for(int mi=0;mi<5;mi++)t.cwMacros[mi]=tag.getStringOr("cwMacro"+mi,t.cwMacros[mi]).substring(0,Math.min(60,tag.getStringOr("cwMacro"+mi,t.cwMacros[mi]).length()));
        t.emeDopplerAuto=tag.getBooleanOr("emeDopplerAuto",defaultEmeDopplerAuto);
        t.satDopplerAuto=tag.getBooleanOr("satDopplerAuto",defaultSatDopplerAuto);
        t.satBaseRx=tag.getLongOr("satBaseRx",0);t.satBaseTx=tag.getLongOr("satBaseTx",0);t.satLastA=tag.getLongOr("satAutoA",0);t.satLastB=tag.getLongOr("satAutoB",0);t.satFollowId=tag.getLongOr("satFollowId",0);
        t.grid=java.util.Objects.requireNonNullElse(Ft8Messages.locator(tag.getStringOr("Grid","")),"");
        for(int i=0;i<8;i++){t.memories[i]=tag.getLongOr("mem"+i,0);t.memoryModes[i]=parseSaved(tag.getStringOr("mod"+i,""),t.mode);}
        if(!m.allowed(t.hz,t.mode)){t.mode=m.initial();if(!m.allowed(t.hz,t.mode))t.hz=m.home();if(!m.allowed(t.hz,t.mode)) outer:for(Band b:RadioCatalog.bands)for(Mode x:Mode.values())if(m.allowed(b.home(),x)){t.hz=b.home();t.mode=x;break outer;}}
        long b=tag.getLongOr("frequency_b",0);Mode bMode=parseSaved(tag.getStringOr("mode_b",t.mode.name()),t.mode);t.tail=Math.clamp(tag.getIntOr("tail",0),0,4);
        if(RadioCatalog.dual(m)&&m.allowed(b,bMode)){t.second=b;t.modeB=bMode;t.offsetB=Math.clamp(tag.getIntOr("offset_b",t.offset),-limit,limit);t.toneB=Math.clamp(tag.getIntOr("tone_b",t.tone),0,4541);t.powerB=Math.clamp(tag.getIntOr("power_b",t.power),0,m.powers().length-1);t.stepB=Math.clamp(tag.getIntOr("step_b",t.step),0,RadioCatalog.STEPS.length-1);t.squelchB=Math.clamp(tag.getIntOr("sql_b",t.squelch),0,9);t.tailB=Math.clamp(tag.getIntOr("tail_b",t.tail),0,4);}
        t.bSelected=t.hasB()&&tag.getBooleanOr("sel_b",false);
        if(m.id().equals("repeater")&&!tag.contains("frequency")){t.relay=true;t.offset=600000;}
        return t;
    }
    CompoundTag tag(){
        CompoundTag t=new CompoundTag();frequencyTag(t,"frequency",hz);t.putString("mode",mode.name());t.putInt("step",step);t.putInt("power",power);t.putInt("sql",squelch);t.putInt("offset",offset);t.putInt("tone",tone);t.putString("call",call);t.putString("Grid",grid);t.putBoolean("relay",relay);t.putInt("memory",memory);
        if(hasB()){frequencyTag(t,"frequency_b",second);t.putString("mode_b",modeB==null?mode.name():modeB.name());t.putInt("offset_b",offsetB);t.putInt("tone_b",toneB);t.putInt("power_b",powerB);t.putInt("step_b",stepB);t.putInt("sql_b",squelchB);t.putInt("tail_b",tailB);t.putBoolean("sel_b",bSelected);}
        t.putInt("tail",tail);
        t.putInt("rfGain",rfGain);t.putInt("micGain",micGain);t.putInt("cwPitch",cwPitch);t.putBoolean("filterNarrow",filterNarrow);t.putBoolean("tot",tot);t.putBoolean("noiseBlanker",noiseBlanker);t.putInt("keyer_mode",keyerMode);for(int m=0;m<5;m++)t.putString("cwMacro"+m,cwMacros[m]);t.putInt("dw_mode",dwMode);t.putBoolean("emeDopplerAuto",emeDopplerAuto);t.putBoolean("satDopplerAuto",satDopplerAuto);if(satBaseRx>0){t.putLong("satBaseRx",satBaseRx);t.putLong("satBaseTx",satBaseTx);t.putLong("satAutoA",satLastA);t.putLong("satAutoB",satLastB);t.putLong("satFollowId",satFollowId);}
        for(int i=0;i<8;i++)if(memories[i]!=0){frequencyTag(t,"mem"+i,memories[i]);t.putString("mod"+i,memoryModes[i].name());}return t;
    }
    static void frequencyTag(CompoundTag tag,String key,long n){if(n<=Integer.MAX_VALUE&&n>=Integer.MIN_VALUE)tag.putInt(key,(int)n);else tag.putLong(key,n);}
    /** Transmit on the channel the operator is currently on; FM keeps the repeater shift. */
    long txHz(){long h=currentHz();return h+(currentMode().fm()?currentOffset():0);}
    static Mode parse(String s,Mode fallback){try{return Mode.valueOf(s);}catch(IllegalArgumentException e){return fallback;}}
    /** Saved NBT modes that are retired (unimplemented carrier-only stubs) migrate to FM/NFM without losing frequency. */
    static Mode parseSaved(String s,Mode fallback){Mode m=parse(s,fallback);return m.carrierOnly()?fallback:m;}

    // ---- dual watch ----
    boolean hasB(){return second>0&&modeB!=null;}
    long currentHz(){return bSelected&&hasB()?second:hz;}
    Mode currentMode(){return bSelected&&hasB()&&modeB!=null?modeB:mode;}
    Mode modeB(){return modeB;}
    int currentTone(){return bSelected&&hasB()?toneB:tone;}
    int currentSquelch(){return bSelected&&hasB()?squelchB:squelch;}
    int currentOffset(){return bSelected&&hasB()?offsetB:offset;}
    int currentStep(){return bSelected&&hasB()?stepB:step;}
    int currentPower(){return bSelected&&hasB()?powerB:power;}
    int currentTail(){return bSelected&&hasB()?tailB:tail;}
    boolean waiting(){return bSelected&&hasB();}
    /** One watched channel: frequency, mode, tone and squelch live in the receiver. */
    record Watch(long hz,Mode mode,int tone,int squelch){}
    List<Watch> watches(){
        List<Watch> out=new ArrayList<>(2);
        out.add(new Watch(hz,mode,tone,squelch));
        if(hasB())out.add(new Watch(second,modeB,toneB,squelchB));
        return out;
    }
    boolean watching(long hz){return hz==this.hz||hasB()&&hz==second;}
    /** The watched channel that carries APRS, preferring the selected one. */
    Watch aprsWatch(){for(Watch w:watches())if(w.mode()==Mode.APRS)return w;return null;}
    void createB(){if(hasB())return;if(second==0)second=hz;if(modeB==null)modeB=mode;offsetB=offset;toneB=tone;powerB=power;stepB=step;squelchB=squelch;tailB=tail;}
    /** Select the watched channel; the first press of A/B creates the second channel. */
    void select(boolean b){if(b)createB();bSelected=b&&hasB();}
    void clearSatelliteFollow(){satBaseRx=0;satBaseTx=0;satLastA=0;satLastB=0;satFollowId=0;}
    /** Configure satellite split VFOs without touching the saved repeater offsets of unrelated memories. */
    void setSatelliteSplit(long rxHz,Mode rxMode,long txHz,Mode txMode,int tone){
        createB();
        hz=rxHz;mode=rxMode;
        second=txHz;modeB=txMode;offsetB=0;toneB=tone;this.tone=tone;
    }
    void toggleSide(){select(!(bSelected&&hasB()));}
    void setB(long hz,Mode mode){createB();second=hz;modeB=mode;}
    /** Effective IF noise bandwidth for a mode given the filter width setting. */
    int bandwidthFor(Mode m){
        return switch(m){
            case CW->filterNarrow?250:500;
            case USB,LSB->filterNarrow?1800:2700;
            case APRS->3000;
            default->m.bandwidth();
        };
    }
    /** Operate channel B with the shared single-channel code paths. */
    void enterB(){
        if(inB||!hasB())return;
        inB=true;
        stashHz=hz;stashMode=mode;stashOffset=offset;stashTone=tone;stashSquelch=squelch;stashStep=step;stashPower=power;stashTail=tail;
        hz=second;mode=modeB;offset=offsetB;tone=toneB;squelch=squelchB;step=stepB;power=powerB;tail=tailB;
        second=0;modeB=null;
    }
    void leaveB(){
        if(!inB)return;
        inB=false;
        // Channel B was edited in the shared fields; write it back, then restore A only.
        second=hz;modeB=mode;offsetB=offset;toneB=tone;squelchB=squelch;stepB=step;powerB=power;tailB=tail;
        hz=stashHz;mode=stashMode;offset=stashOffset;tone=stashTone;squelch=stashSquelch;step=stashStep;power=stashPower;tail=stashTail;
    }
    void swap(){createB();long f=second;second=hz;hz=f;Mode m=modeB;modeB=m;mode=m;
        int o=offset;offset=offsetB;offsetB=o;int t=tone;tone=toneB;toneB=t;int p=power;power=powerB;powerB=p;
        int s=step;step=stepB;stepB=s;int q=squelch;squelch=squelchB;squelchB=q;int a=tail;tail=tailB;tailB=a;
    }
    // Legacy receive accessors: every receiver path defaults to the selected channel.
    long rxHz(){return currentHz();}
    Mode rxMode(){return currentMode();}
    int rxTone(){return currentTone();}
    int rxSquelch(){return currentSquelch();}

    boolean freq(Model m,long f){if(!m.allowed(f,mode))return false;hz=f;return true;}
    boolean direct(Model m,long f){
        if(freq(m,f))return true;
        Mode[] order=RadioCatalog.hf(f)?new Mode[]{Mode.USB,Mode.LSB,Mode.FM,Mode.AM,Mode.CW}:new Mode[]{Mode.FM,Mode.NFM,Mode.USB,Mode.LSB,Mode.CW};
        for(Mode x:order)if(m.allowed(f,x)){hz=f;mode=x;return true;}
        return false;
    }
    boolean band(Model m,String band){for(Band b:RadioCatalog.bands)if(b.name().equals(band)&&m.supports(b)){if(freq(m,b.home()))return true;for(Mode x:Mode.values())if(m.allowed(b.home(),x)){hz=b.home();mode=x;return true;}}return false;}
}
