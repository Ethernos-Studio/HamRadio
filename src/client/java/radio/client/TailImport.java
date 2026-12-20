package radio.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import radio.Packets;
import javazoom.jl.decoder.*;
import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

final class TailImport {
    static final AtomicBoolean BUSY=new AtomicBoolean();
    static final Path DIR=net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("hamradio-tails");
    private static final int MAX_FILE=240_000;
    static void send(String name){
        var mc=Minecraft.getInstance();if(!BUSY.compareAndSet(false,true))return;
        Thread.ofVirtual().name("hamradio-tail-import").start(()->{
            try{byte[] clip=decode(name);mc.execute(()->{if(ClientPlayNetworking.canSend(Packets.TailImport.TYPE))ClientPlayNetworking.send(new Packets.TailImport(clip));});}
            catch(Exception|LinkageError e){mc.execute(()->{if(mc.player!=null)mc.player.sendOverlayMessage(Component.literal("无法导入尾音：在 config/hamradio-tails 中放入 ≤240 KB、0.05–1.50 秒的 MP3/PCM WAV。"));});}
            finally{BUSY.set(false);}
        });
    }
    static byte[] decode(String name)throws Exception {
        Files.createDirectories(DIR);String suffix=name.toLowerCase(Locale.ROOT);if(name.length()>80||!name.matches("[^\\p{Cntrl}/\\\\:]{1,80}")||!suffix.endsWith(".mp3")&&!suffix.endsWith(".wav"))throw new IOException();
        Path p=DIR.resolve(name);if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_FILE)throw new IOException();byte[] f;try(var in=Files.newInputStream(p)){f=in.readNBytes(MAX_FILE+1);}if(f.length>MAX_FILE)throw new IOException();
        return suffix.endsWith(".mp3")?mp3(f):wav(f);
    }
    static byte[] wav(byte[] f)throws Exception{
        try(var raw=AudioSystem.getAudioInputStream(new ByteArrayInputStream(f))){var base=raw.getFormat();int hz=(int)base.getSampleRate(),c=base.getChannels();if(c<1||c>2||hz<8000||hz>96000)throw new IOException();
            var fmt=new AudioFormat(hz,16,c,true,false);try(var pcm=AudioSystem.getAudioInputStream(fmt,raw)){int max=(int)(1.5*hz)*c*2;byte[] b=pcm.readNBytes(max+c*2);if(b.length>max)throw new IOException();short[] s=new short[b.length/2];for(int i=0;i<s.length;i++)s[i]=(short)((b[2*i]&255)|(b[2*i+1]<<8));return resample(s,s.length,c,hz);}}
    }
    static byte[] mp3(byte[] b)throws Exception {
        var bits=new Bitstream(new ByteArrayInputStream(b));var decoder=new Decoder();var pcm=new short[144256];int n=0,c=0,hz=0;
        try{Header h;while((h=bits.readFrame())!=null){var sample=(SampleBuffer)decoder.decodeFrame(h,bits);int nc=sample.getChannelCount(),nr=sample.getSampleFrequency(),size=sample.getBufferLength();
            if(nc<1||nc>2||nr<8000||nr>48000||n>0&&(c!=nc||hz!=nr)||size<0||n+size>Math.min(pcm.length,(int)(1.5*nc*nr)))throw new IOException();c=nc;hz=nr;System.arraycopy(sample.getBuffer(),0,pcm,n,size);n+=size;bits.closeFrame();}
        }finally{bits.close();}return resample(pcm,n,c,hz);
    }
    static byte[] resample(short[] pcm,int size,int c,int hz)throws IOException{
        if(size==0||c<1||hz<1)throw new IOException();int n=size/c,d=(int)Math.floor(n*16000.0/hz);if(d<800||d>Packets.TailImport.LIMIT)throw new IOException();byte[] result=new byte[d];double mean=0;for(int i=0;i<n;i++)mean+=mono(pcm,i,c);mean/=n;
        double[] band=new double[n];for(int i=0;i<n;i++)band[i]=mono(pcm,i,c)-mean;
        for(int i=0;i<d;i++){double sample=radio.audio.AntiAlias.resampleAt(band,hz,16000,i);double env=Math.min(1,Math.min(i,d-1-i)/120.0);result[i]=Packets.encode((int)(env*Math.clamp(sample,-22000,22000)));}return result;
    }
    static double mono(short[] s,int i,int c){return c==1?s[i]:(s[i*c]+s[i*c+1])/2.0;}
}
