package radio.client;

import radio.Packets;
import radio.RadioCatalog.Mode;
import radio.audio.*;
import javax.sound.sampled.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

final class RadioAudio {
    static final AudioFormat FORMAT=new AudioFormat(ComplexMixer.RATE,16,1,true,false);
    record Channel(boolean active,boolean open,boolean txNoise,int mode,long hz,double storm,double flash,double noise,long received,int pitch,int bandwidth){
        Channel(boolean active,boolean open,boolean txNoise,int mode,long hz,double storm,double flash,double noise,long received){this(active,open,txNoise,mode,hz,storm,flash,noise,received,700,mode==Mode.CW.ordinal()?500:2700);}
    }
    private record Source(ComplexMixer mixer,long last,float offset){}
    final ArrayBlockingQueue<byte[]> outgoing=new ArrayBlockingQueue<>(5);
    private final ArrayBlockingQueue<Packets.ChannelFrame> incoming=new ArrayBlockingQueue<>(100);
    private final ArrayBlockingQueue<byte[]> local=new ArrayBlockingQueue<>(10), tails=new ArrayBlockingQueue<>(6);
    private final java.util.concurrent.atomic.AtomicInteger quiet=new java.util.concurrent.atomic.AtomicInteger();
    volatile boolean wanted,monitor;
    volatile double overload;
    volatile boolean nb;
    volatile double meter;
    final SpectrumTap tap = new SpectrumTap();
    volatile String failure;
    private volatile Channel channel;
    private volatile long carrierUntil;
    private long legacySlot=Long.MIN_VALUE;
    private volatile int generation;
    private volatile long retryAt,captureRetryAt;
    private Thread captureWorker,playbackWorker;
    void capture(boolean active){
        wanted=active;
        if(!active){meter=0;outgoing.clear();return;}
        if(System.nanoTime()<captureRetryAt)return;
        if(captureWorker==null||!captureWorker.isAlive())captureWorker=Thread.ofPlatform().daemon().name("hamradio-mic").start(this::record);
    }
    private void record(){
        try(TargetDataLine line=AudioSystem.getTargetDataLine(FORMAT)){
            line.open(FORMAT,1280);if(!wanted)return;line.start();
            byte[] samples=new byte[Packets.FRAME*2];var micNoise=new ChannelNoise(System.nanoTime());
            while(wanted){
                int n=line.read(samples,0,samples.length);if(n!=samples.length||!wanted)continue;
                byte[] f=new byte[Packets.FRAME];double sum=0;
                var receive=channel;var cfg=AudioSettings.SETTINGS;
                boolean color=receive!=null&&receive.txNoise()&&System.nanoTime()-receive.received()<600_000_000L;
                for(int i=0;i<f.length;i++){
                    int v=(short)((samples[2*i]&255)|(samples[2*i+1]<<8));sum+=((double)v*v);
                    f[i]=Packets.encode(color?(int)(32767*micNoise.microphone(v/32768.,cfg.noise(),Math.clamp(receive.storm()+receive.flash(),0,1))):v);
                }
                meter=Math.clamp((20*Math.log10(Math.max(1,Math.sqrt(sum/f.length))/32768)+50)/50,0,1);
                recent(outgoing,f);if(monitor){recent(local,f);wake();}
            }
        }catch(LineUnavailableException|IllegalArgumentException|SecurityException ex){captureRetryAt=System.nanoTime()+5_000_000_000L;failure="无法打开 16 kHz 麦克风，检查系统权限和输入设备。";}
        finally{meter=0;}
    }
    private static <T> void recent(ArrayBlockingQueue<T> q,T element){if(!q.offer(element)){q.poll();q.offer(element);}}
    void monitorFrame(byte[] packet){recent(local,packet);wake();}
    byte[] poll(){return outgoing.poll();}
    void channel(Channel c){var old=channel;channel=c;
        // IF tuning changes (frequency, mode, bandwidth, CW pitch) are applied live by the playback loop reading channel each 20 ms.
        // Only stop the playback worker on an explicit receive disable (e.g. PTT or radio power loss), never on retune.
        if(!c.active()){incoming.clear();if(old!=null&&old.active())generation++;}if(c.active()&&c.open())wake();}
    void play(Packets.Audio f){long now=Math.floorDiv(System.nanoTime(),20_000_000);legacySlot=Math.max(now-2,legacySlot+1);tap.pushRx(0,0,f.data());play(new Packets.ChannelFrame(f.data(),f.mode(),0,legacySlot,.8f,0,false));}
    void play(Packets.ChannelFrame f){
        if(f.mode()<0||f.mode()>=Mode.values().length||Mode.values()[f.mode()].carrierOnly()||f.data().length!=Packets.FRAME||!Float.isFinite(f.gain())||!ComplexMixer.allowed(f.offset()))return;
        tap.pushRx(f.source(),f.offset(),f.data());
        recent(incoming,f);carrierUntil=System.nanoTime()+220_000_000L;wake();
    }
    void relayTail(int frames){int n=Math.clamp(frames,0,5);quiet.set(n);carrierUntil=System.nanoTime()+n*20_000_000L;wake();}
    boolean receiving(){return System.nanoTime()<carrierUntil;}
    void tail(byte[] samples){if(samples.length>=800&&samples.length<=Packets.TailImport.LIMIT){recent(tails,samples);wake();}}
    synchronized void wake(){
        if(System.nanoTime()<retryAt||playbackWorker!=null&&playbackWorker.isAlive())return;
        int id=generation;playbackWorker=Thread.ofPlatform().daemon().name("hamradio-IF-output").start(()->playback(id));
    }
    private void playback(int id){
        var mixers=new HashMap<Long,Source>();var frames=new TreeMap<Long,Map<Long,Packets.ChannelFrame>>();
        try(SourceDataLine line=AudioSystem.getSourceDataLine(FORMAT)){
            line.open(FORMAT,1280);line.start();var cfg=AudioSettings.SETTINGS;
            var filter=new IfFilter();var nbFilter=new NoiseBlanker();boolean nbWas=false;var agc=new Agc(cfg.attack(),cfg.release(),cfg.maxGain());var cwAgc=new Agc(24,1300,3.2);var noise=new ChannelNoise(System.nanoTime());
            var detector=new SstvModem.Decoder(SstvClient::decoded,f->SstvClient.rxProgress=f,SstvClient::partial);boolean decoding=false;int selected=-2;
            byte[] out=new byte[Packets.FRAME*2],clip=null;int clipAt=0;double[] i=new double[Packets.FRAME],q=new double[Packets.FRAME];
            long cursor=Long.MIN_VALUE,ready=0,last=System.nanoTime();int misses=0;
            while(id==generation){
                long now=System.nanoTime();var c=channel;boolean current=c!=null&&now-c.received()<600_000_000L&&c.active();
                Packets.ChannelFrame item;while((item=incoming.poll())!=null){
                    if(cursor!=Long.MIN_VALUE&&item.sequence()<cursor)continue;
                    var bucket=frames.computeIfAbsent(item.sequence(),k->new LinkedHashMap<>());if(bucket.size()<24)bucket.putIfAbsent(item.source(),item);
                }
                while(frames.size()>12)frames.pollFirstEntry();
                if(!frames.isEmpty()&&cursor==Long.MIN_VALUE){if(ready==0)ready=now+40_000_000; if(now>=ready){cursor=frames.firstKey();misses=0;}}
                Map<Long,Packets.ChannelFrame> batch=null;
                if(cursor!=Long.MIN_VALUE){batch=frames.remove(cursor++);if(batch!=null)misses=0;else if(++misses>=5){cursor=Long.MIN_VALUE;ready=0;}}
                byte[] self=local.poll();if(clip==null){clip=tails.poll();clipAt=0;}
                boolean relayPending=quiet.get()>0&&frames.isEmpty()&&batch==null;
                boolean radio=batch!=null||current&&c.open();
                if(radio||relayPending||self!=null||clip!=null||!frames.isEmpty())last=now;
                if(now-last>450_000_000L)break;
                Arrays.fill(i,0);Arrays.fill(q,0);
                double strongest=batch==null?0:batch.values().stream().mapToDouble(Packets.ChannelFrame::gain).max().orElse(0);
                double inputScale=1/Math.max(1,strongest);
                int m=c==null?Mode.USB.ordinal():c.mode();
                if(batch!=null){
                    m=batch.values().iterator().next().mode();
                    for(var f:batch.values()){
                        var prev=mixers.get(f.source());var mixer=prev==null||now-prev.last>400_000_000L?new ComplexMixer():prev.mixer;
                        // Receiver-centered I/Q already contains the per-source offset; delay then adds RF carrier phase.
                        mixer.multipath(c!=null&&(m==Mode.USB.ordinal()||m==Mode.LSB.ordinal())?(m==Mode.LSB.ordinal()?-c.hz():c.hz()):0);
                        mixers.put(f.source(),new Source(mixer,now,f.offset()));
                        for(int n=0;n<i.length;n++)mixer.add(Packets.decode(f.data()[n])/32768.,Math.clamp(f.gain()*inputScale,0,1),f.offset(),i,q,n);
                    }
                    mixers.values().removeIf(s->now-s.last>600_000_000L);
                }
                boolean fading=false;
                if(!relayPending)for(var e:mixers.entrySet()){
                    var source=e.getValue();
                    if((batch==null||!batch.containsKey(e.getKey()))&&now-source.last()<65_000_000){
                        for(int n=0;n<i.length;n++)source.mixer().add(0,0,source.offset(),i,q,n);
                        fading=true;
                    }
                }
                var mode=m>=0&&m<Mode.values().length?Mode.values()[m]:Mode.USB;
                double cwPitch=c!=null&&c.pitch()>0?c.pitch():700,cwBw=c!=null&&c.bandwidth()>0?c.bandwidth():500;
                filter.band(mode==Mode.CW?Math.max(40,cwPitch-cwBw*.5):230,mode==Mode.CW?cwPitch+cwBw*.5:mode==Mode.APRS?3000:mode.fm()?4100:3450);
                double ov=overload;
                double sigma=cfg.noise()*inputScale*(current?Math.clamp(Math.pow(10,(c.noise()+114)/20),.22,3):1)*(1+3.5*ov);
                boolean work=(radio||fading)&&!relayPending;
                var decoded=SstvClient.rxEnabled;int desired=SstvClient.rxMode;
                if(decoding!=decoded||selected!=desired){detector.select(desired<0?null:SstvModes.MODES.get(desired));selected=desired;}
                decoding=decoded;
                if(relayPending){quiet.updateAndGet(v->Math.max(0,v-1));carrierUntil=now+20_000_000L;}
                double ovFlash=ov>0.01?Math.min(1,ov*0.75):0;
                if(work)for(int n=0;n<i.length;n++)noise.add(i,q,n,sigma,ovFlash>0?Math.clamp((current?c.storm()+c.flash():0)+ovFlash,0,1):current?Math.clamp(c.storm()+c.flash(),0,1):0);
                boolean nbOn=nb;if(nbOn!=nbWas){nbFilter.reset();nbWas=nbOn;}if(nbOn&&work)nbFilter.apply(i,q);
                for(int n=0;n<i.length;n++){
                    double filtered=filter.real(i[n],q[n]);double sample=mode==Mode.CW?cwAgc.apply(filtered):agc.apply(filtered);
                    if(ov>0.001)sample=distortIfNeeded(sample,ov);
                    if(decoding)detector.push(work?sample:0);
                    double x=work?sample:0;
                    if(self!=null&&monitor)x+=Packets.decode(self[n])/65536.;
                    if(!relayPending&&clip!=null&&clipAt<clip.length)x+=Packets.decode(clip[clipAt++])/32768.;
                    int pcm=(int)(Math.clamp(x,-.98,.98)*32767);out[n*2]=(byte)pcm;out[n*2+1]=(byte)(pcm>>8);
                }
                if(clip!=null&&clipAt>=clip.length)clip=null;
                line.write(out,0,out.length);
                long remaining=20_000_000-(System.nanoTime()-now);if(remaining>0)java.util.concurrent.locks.LockSupport.parkNanos(remaining);
            }
        }catch(LineUnavailableException|IllegalArgumentException|SecurityException ex){retryAt=System.nanoTime()+5_000_000_000L;failure="无线电音频输出不可用，请检查默认播放设备。";}
    }
    private static double distortIfNeeded(double x,double ov){return radio.RfFrontEnd.distortSample(x,ov);}
    void stop(){wanted=false;generation++;legacySlot=Long.MIN_VALUE;channel=null;meter=0;overload=0;nb=false;incoming.clear();local.clear();tails.clear();outgoing.clear();quiet.set(0);carrierUntil=0;}
}
