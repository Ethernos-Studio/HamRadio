package radio;

import net.minecraft.nbt.CompoundTag;
import radio.RadioCatalog.*;

final class Tuning {
    long hz, second;
    int tail;
    private Mode modeB;
    private int offsetB,toneB,powerB=1,stepB=5,squelchB,tailB;
    long rxHz(){return second==0?hz:second;}
    Mode rxMode(){return modeB==null?mode:modeB;}
    int rxTone(){return modeB==null?tone:toneB;}
    int rxSquelch(){return modeB==null?squelch:squelchB;}
    void createB(){if(second!=0&&modeB!=null)return;if(second==0)second=hz;modeB=mode;offsetB=offset;toneB=tone;powerB=power;stepB=step;squelchB=squelch;tailB=tail;}
    void swap(){createB();long f=second;second=hz;hz=f;Mode m=modeB;modeB=mode;mode=m;
        int o=offset;offset=offsetB;offsetB=o;int t=tone;tone=toneB;toneB=t;int p=power;power=powerB;powerB=p;
        int s=step;step=stepB;stepB=s;int q=squelch;squelch=squelchB;squelchB=q;int a=tail;tail=tailB;tailB=a;
    }
    int step=5, power=1, squelch=0, offset, tone, memory;
    Mode mode;
    String call="", grid="";
    String grid4(){return Ft8Messages.grid4(grid);}
    boolean relay;
    final long[] memories=new long[8];
    final Mode[] memoryModes=new Mode[8];
    Tuning(Model m){ hz=m.home();mode=m.initial(); }
    static Tuning read(CompoundTag tag,Model m){
        Tuning t=new Tuning(m); t.hz=tag.getLongOr("frequency",t.hz); t.mode=parse(tag.getStringOr("mode",t.mode.name()),t.mode);
        t.step=Math.clamp(tag.getIntOr("step",5),0,RadioCatalog.STEPS.length-1);t.power=Math.clamp(tag.getIntOr("power",1),0,m.powers().length-1);
        t.squelch=Math.clamp(tag.getIntOr("sql",0),0,9); int limit=m.id().equals("repeater")?35_000_000:20_000_000;t.offset=Math.clamp(tag.getIntOr("offset",0),-limit,limit);
        t.tone=Math.clamp(tag.getIntOr("tone",0),0,4541);t.call=tag.getStringOr("call","");t.relay=tag.getBooleanOr("relay",false); t.memory=Math.clamp(tag.getIntOr("memory",0),0,7);
        t.grid=java.util.Objects.requireNonNullElse(Ft8Messages.locator(tag.getStringOr("Grid","")),"");
        for(int i=0;i<8;i++){t.memories[i]=tag.getLongOr("mem"+i,0);t.memoryModes[i]=parse(tag.getStringOr("mod"+i,""),t.mode);}
        if(!m.allowed(t.hz,t.mode)){t.hz=m.home();t.mode=m.initial();if(!m.allowed(t.hz,t.mode)) outer:for(Band b:RadioCatalog.bands)for(Mode x:Mode.values())if(m.allowed(b.home(),x)){t.hz=b.home();t.mode=x;break outer;}}
        long b=tag.getLongOr("frequency_b",0);Mode bMode=parse(tag.getStringOr("mode_b",t.mode.name()),t.mode);t.tail=Math.clamp(tag.getIntOr("tail",0),0,4);
        if(RadioCatalog.dual(m)&&m.allowed(b,bMode)){t.second=b;t.modeB=bMode;t.offsetB=Math.clamp(tag.getIntOr("offset_b",t.offset),-limit,limit);t.toneB=Math.clamp(tag.getIntOr("tone_b",t.tone),0,4541);t.powerB=Math.clamp(tag.getIntOr("power_b",t.power),0,m.powers().length-1);t.stepB=Math.clamp(tag.getIntOr("step_b",t.step),0,RadioCatalog.STEPS.length-1);t.squelchB=Math.clamp(tag.getIntOr("sql_b",t.squelch),0,9);t.tailB=Math.clamp(tag.getIntOr("tail_b",t.tail),0,4);}
        if(m.id().equals("repeater")&&!tag.contains("frequency")){t.relay=true;t.offset=600000;}
        return t;
    }
    CompoundTag tag(){
        CompoundTag t=new CompoundTag();frequencyTag(t,"frequency",hz);t.putString("mode",mode.name());t.putInt("step",step);t.putInt("power",power);t.putInt("sql",squelch);t.putInt("offset",offset);t.putInt("tone",tone);t.putString("call",call);t.putString("Grid",grid);t.putBoolean("relay",relay);t.putInt("memory",memory);
        if(second>0){frequencyTag(t,"frequency_b",second);t.putString("mode_b",rxMode().name());t.putInt("offset_b",offsetB);t.putInt("tone_b",rxTone());t.putInt("power_b",powerB);t.putInt("step_b",stepB);t.putInt("sql_b",rxSquelch());t.putInt("tail_b",tailB);}t.putInt("tail",tail);
        for(int i=0;i<8;i++)if(memories[i]!=0){frequencyTag(t,"mem"+i,memories[i]);t.putString("mod"+i,memoryModes[i].name());}return t;
    }
    static void frequencyTag(CompoundTag tag,String key,long n){if(n<=Integer.MAX_VALUE&&n>=Integer.MIN_VALUE)tag.putInt(key,(int)n);else tag.putLong(key,n);}
    long txHz(){return hz+(mode.fm()?offset:0);}
    static Mode parse(String s,Mode fallback){try{return Mode.valueOf(s);}catch(IllegalArgumentException e){return fallback;}}
    boolean freq(Model m,long f){if(!m.allowed(f,mode))return false;hz=f;return true;}
    boolean direct(Model m,long f){
        if(freq(m,f))return true;
        Mode[] order=RadioCatalog.hf(f)?new Mode[]{Mode.USB,Mode.LSB,Mode.FM,Mode.AM,Mode.CW}:new Mode[]{Mode.FM,Mode.NFM,Mode.USB,Mode.LSB,Mode.CW};
        for(Mode x:order)if(m.allowed(f,x)){hz=f;mode=x;return true;}
        return false;
    }
    boolean band(Model m,String band){for(Band b:RadioCatalog.bands)if(b.name().equals(band)&&m.supports(b)){if(freq(m,b.home()))return true;for(Mode x:Mode.values())if(m.allowed(b.home(),x)){hz=b.home();mode=x;return true;}}return false;}
}
