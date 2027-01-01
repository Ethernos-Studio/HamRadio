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
    private static volatile int keyerMode;
    static volatile int paddleWpm=20;
    private static volatile boolean ditPad,dahPad;
    private static final radio.audio.PaddleKeyer paddle=new radio.audio.PaddleKeyer();
    private static volatile long[] textTimes;
    private static volatile boolean[] textLevels;
    private static volatile int textIdx;
    private static volatile long textStartNs, textEndNs;
    private static volatile boolean textPlaying,textLevel;
    private static volatile String textLabel="", textNotice="";
    private static volatile long textStartedAtMs, textEstEndMs;

    static boolean textActive(){return textPlaying;}
    static String textLabel(){return textLabel;}
    static long textRemainingMs(){return textPlaying?Math.max(0L,(textEstEndMs-System.currentTimeMillis())):0L;}
    static String textNotice(){return textNotice;}
    /** Starts a text Morse transmission on top of the 20 ms CW synthesizer; returns false when nothing encodable. */
    static synchronized boolean startText(String text,int wpm){
        var sched=radio.audio.Morse.schedule(text,wpm);
        if(sched.isEmpty()){textNotice="没有可拍发的摩斯字符（支持 A-Z、0-9 与常用标点）";return false;}
        stopTextInternal();
        textTimes=sched.times;textLevels=sched.levels;textIdx=0;textLevel=false;
        textStartNs=System.nanoTime();textEndNs=textStartNs+sched.durationNanos;
        textLabel=text.toUpperCase(java.util.Locale.ROOT).strip();
        textEstEndMs=System.currentTimeMillis()+sched.durationNanos/1_000_000L;
        textStartedAtMs=System.currentTimeMillis();
        textNotice=sched.ignoredChars>0?"已忽略 "+sched.ignoredChars+" 个非摩斯字符（中文等请改用英文/拼音）":"正在拍发 · 关界面将继续发完";
        textPlaying=true;
        arm(true);
        return true;
    }
    private static void stopTextInternal(){
        textPlaying=false;textLevel=false;textIdx=textTimes==null?0:textTimes.length;
    }
    static synchronized void stopText(){
        stopTextInternal();
        textNotice="已停止自动拍发";
    }
    private static Thread worker,input;
    static boolean active(){return keyboard||external||paddle.isSounding()||ditPad||dahPad;}
    static boolean paddleActive(){return paddle.isSounding()||ditPad||dahPad;}
    static void keyerMode(int mode){if(keyerMode!=mode){keyerMode=mode;paddle.reset();ditPad=false;dahPad=false;}}
    static void paddleKey(int which,boolean down){
        if(down&&textPlaying){synchronized(CwKeyer.class){stopTextInternal();textNotice="电键接管，已停止文字拍发";}}
        if(which==0)ditPad=down;else dahPad=down;
    }
    static byte[] poll(){return frames.poll();}
    static void keyboard(boolean state){if(state&&textPlaying){synchronized(CwKeyer.class){stopTextInternal();textNotice="手动电键接管，已停止文字拍发";}}if(keyboard!=state){keyboard=state;edge();}}
    private static void external(boolean state){if(external!=state){external=state;edge();}}
    private static void edge(){var e=new Edge(System.nanoTime(),active());if(!edges.offer(e)){edges.poll();edges.offer(e);}}
    static void arm(boolean enable){
        if(armed==enable)return;armed=enable;
        if(!enable){keyboard(false);external(false);ditPad=false;dahPad=false;paddle.reset();frames.clear();edges.clear();return;}
        if(worker==null||!worker.isAlive())worker=Thread.ofVirtual().name("hamradio-cw-keyer").start(CwKeyer::produce);
        if(!AudioSettings.SETTINGS.keyInput().isBlank()&&(input==null||!input.isAlive()))input=Thread.ofPlatform().daemon().name("hamradio-external-key").start(CwKeyer::readKey);
    }
    private static void produce(){
        long origin=System.nanoTime(),last=0;boolean key=false,textKey=textLevel;var tone=new CwTone();
        while(armed){
            long end=origin+20_000_000;
            java.util.concurrent.locks.LockSupport.parkNanos(Math.max(0,end-System.nanoTime()));
            if(System.nanoTime()-end>100_000_000){origin=System.nanoTime();last=System.nanoTime();continue;}
            byte[] pcm=new byte[Packets.FRAME];boolean occupied=false;
            long[] tt=textTimes;boolean[] tl=textLevels;int ti=textIdx;boolean tp=textPlaying;long t0=textStartNs;
            int km=keyerMode;paddle.mode=km;paddle.wpm=paddleWpm;
            for(int i=0;i<pcm.length;i++){
                long at=origin+i*CwTone.SAMPLE_NANOS;for(Edge e;(e=edges.peek())!=null&&e.time<=at;){edges.poll();key=e.down;if(key)last=at;}
                if(tp&&tt!=null){
                    while(ti<tt.length&&t0+tt[ti]<=at){textKey=tl[ti];ti++;}
                    if(ti>=tt.length&&at>=textEndNs){tp=false;break;}
                }
                boolean padDown=km!=radio.audio.PaddleKeyer.STRAIGHT&&paddle.next(at,ditPad,dahPad);
                boolean down=key||padDown||textKey;
                pcm[i]=Packets.encode((int)(tone.sample(down,.32)*32767));occupied|=down||tone.ringing();
                if(down)last=at;
            }
            textIdx=ti;textLevel=textKey;
            if(textPlaying!=tp){textPlaying=tp;if(!tp)textNotice="文字拍发完成";}
            // Keep producing frames through a 650 ms key-up hang so the IF audio stream, filter and AGC stay warm between dits.
            if(occupied||end-last<650_000_000L||paddleActive()){if(!frames.offer(pcm)){frames.poll();frames.offer(pcm);}if(HamClient.AUDIO.monitor)HamClient.AUDIO.monitorFrame(pcm); }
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
