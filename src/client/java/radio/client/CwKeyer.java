package radio.client;

import radio.Packets;
import radio.audio.CwTone;
import java.util.concurrent.ArrayBlockingQueue;
import javax.sound.sampled.*;

/** Timestamp key edges immediately, synthesize in 20 ms chunks without quantizing dits to game ticks. */
final class CwKeyer {
    private record Edge(long time,boolean down){}
    private static final ArrayBlockingQueue<Edge> edges=new ArrayBlockingQueue<>(64);
    private static final ArrayBlockingQueue<byte[]> frames=new ArrayBlockingQueue<>(8);
    private static volatile boolean armed,keyboard,external;
    private static Thread worker,input;
    static boolean active(){return keyboard||external;}
    static byte[] poll(){return frames.poll();}
    static void keyboard(boolean state){if(keyboard!=state){keyboard=state;edge();}}
    private static void external(boolean state){if(external!=state){external=state;edge();}}
    private static void edge(){var e=new Edge(System.nanoTime(),active());if(!edges.offer(e)){edges.poll();edges.offer(e);}}
    static void arm(boolean enable){
        if(armed==enable)return;armed=enable;
        if(!enable){keyboard(false);external(false);frames.clear();edges.clear();return;}
        if(worker==null||!worker.isAlive())worker=Thread.ofVirtual().name("hamradio-cw-keyer").start(CwKeyer::produce);
        if(!AudioSettings.SETTINGS.keyInput().isBlank()&&(input==null||!input.isAlive()))input=Thread.ofPlatform().daemon().name("hamradio-external-key").start(CwKeyer::readKey);
    }
    private static void produce(){
        long origin=System.nanoTime(),last=0;boolean key=false;var tone=new CwTone();
        while(armed){
            long end=origin+20_000_000;
            java.util.concurrent.locks.LockSupport.parkNanos(Math.max(0,end-System.nanoTime()));
            if(System.nanoTime()-end>100_000_000){origin=System.nanoTime();continue;}
            byte[] pcm=new byte[Packets.FRAME];boolean occupied=false;
            for(int i=0;i<pcm.length;i++){
                long at=origin+i*CwTone.SAMPLE_NANOS;for(Edge e;(e=edges.peek())!=null&&e.time<=at;){edges.poll();key=e.down;if(key)last=at;}
                pcm[i]=Packets.encode((int)(tone.sample(key,.32)*32767));occupied|=key||tone.ringing();
                if(key)last=at;
            }
            // Keep producing frames through a 650 ms key-up hang so the IF audio stream, filter and AGC stay warm between dits.
            if(occupied||end-last<650_000_000L){if(!frames.offer(pcm)){frames.poll();frames.offer(pcm);}if(HamClient.AUDIO.monitor)HamClient.AUDIO.monitorFrame(pcm); }
            origin=end;
        }
    }
    private static void readKey(){
        var cfg=AudioSettings.SETTINGS;var format=RadioAudio.FORMAT;
        try{
            var info=java.util.Arrays.stream(AudioSystem.getMixerInfo()).filter(i->i.getName().equals(cfg.keyInput())).findFirst().orElseThrow();
            try(TargetDataLine line=(TargetDataLine)AudioSystem.getMixer(info).getLine(new DataLine.Info(TargetDataLine.class,format))){
                line.open(format,512);line.start();byte[] b=new byte[128];double dc=0;int hold=0;
                while(armed){if(line.read(b,0,b.length)!=b.length)continue;double e=0;
                    for(int i=0;i<b.length;i+=2){double x=(short)((b[i]&255)|(b[i+1]<<8))/32768.;dc+=.012*(x-dc);e+=Math.pow(x-dc,2);}
                    double level=Math.sqrt(e/(b.length/2));if(level>cfg.keyThreshold())hold=3;else if(hold>0)hold--;external(hold>0);
                }
            }
        }catch(Exception ex){HamClient.AUDIO.failure="外接电键输入不可用：检查音频设备名及电键接口。";}finally{external(false);}
    }
    private CwKeyer(){}
}
