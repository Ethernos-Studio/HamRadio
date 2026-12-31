package radio.audio;

import radio.Packets;
import radio.audio.SstvModes.Mode;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.function.Consumer;

/** AFSK image modem; only the audio emitted here is sent over the radio. */
public final class SstvModem {
    private static final int RPM=16;
    private static final int RATE=16_000;
    private record Scan(int channel,double ms,double tone){}
    private static Scan tone(double f,double ms){return new Scan(-1,ms,f);}
    private static Scan scan(int channel,double ms){return new Scan(channel,ms,0);}
    private static final double AVT_BIT=9.7646;
    private static final double AVT_COUNT=17*AVT_BIT;
    private static List<Scan> header(Mode m){
        var s=new ArrayList<Scan>();
        if(m.narrow()){
            s.add(tone(1900,300));s.add(tone(2100,100));s.add(tone(1900,22));
            int v=m.vis()&63;
            for(int value:new int[]{45,21,v,21^v})for(int bit=0;bit<6;bit++)s.add(tone((value&(1<<bit))!=0?1900:2100,22));
            return s;
        }
        int count=m.layout()==SstvModes.Layout.AVT?3:1;
        for(int k=0;k<count;k++){
            s.add(tone(1900,300));s.add(tone(1200,10));s.add(tone(1900,300));s.add(tone(1200,30));
            int v=m.vis();
            if(!m.wideVis()&&(((Integer.bitCount(v)&1)!=0)^(v==6)))v|=128;
            for(int i=0;i<(m.wideVis()?16:8);i++)s.add(tone((v&(1<<i))==0?1300:1100,30));
            s.add(tone(1200,30));
        }
        if(m.layout()==SstvModes.Layout.AVT){
            for(int k=31;k>=0;k--){
                int v=((0x40+k)<<8)|(0xbf-k);
                s.add(tone(1900,AVT_BIT));
                for(int bit=15;bit>=0;bit--)s.add(tone((v&(1<<bit))==0?2200:1600,AVT_BIT));
            }
            s.add(tone(0,.30514375));
        }
        if(m.layout()==SstvModes.Layout.SCOTTIE)s.add(tone(1200,m.sync()));
        return s;
    }
    public static int frameCount(Mode m){return (int)Math.ceil((length(header(m))+length(row(m,0))*m.rows()/m.step())/Packets.FRAME);}
    private static double length(List<Scan> s){double d=0;for(var step:s)d+=step.ms*RPM;return d;}
    private static List<Scan> row(Mode m,int line){
        var s=new ArrayList<Scan>();double d=m.scan(),g=m.gap(),p=m.porch();
        if(m.layout()==SstvModes.Layout.SCOTTIE){s.add(tone(1500,p));s.add(scan(1,d));s.add(tone(1500,g));s.add(scan(2,d));s.add(tone(1200,m.sync()));s.add(tone(1500,p));s.add(scan(0,d));return s;}
        if(m.sync()>0)s.add(tone(m.syncHz(),m.sync()));if(p>0)s.add(tone(m.black(),p));
        switch(m.layout()){
            case MARTIN->{for(int c:new int[]{1,2,0}){s.add(scan(c,d));s.add(tone(1500,g));}}
            case RGB,AVT->{for(int c=0;c<3;c++){s.add(scan(c,d));if(g>0)s.add(tone(1500,g));}}
            case PD->{for(int c:new int[]{3,4,5,6})s.add(scan(c,d));}
            case MR->{for(int c:new int[]{3,4,5}){s.add(scan(c,c==3?d:d*.5));s.add(new Scan(-2,g,0));}}
            case GRAY->s.add(scan(3,d));
            case ROBOT->{
                s.add(scan(3,d));
                if(m.vis()==12||m.vis()==4){s.add(tone(1500,g*.75));s.add(tone(1900,g*.25));s.add(scan(4,d/2));s.add(tone(2300,g*.75));s.add(tone(1900,g*.25));s.add(scan(5,d/2));}
                else {s.add(tone((line&1)==0?1500:2300,4.5));s.add(tone(1900,1.5));s.add(scan((line&1)==0?4:5,d/2));}
            }
            default->throw new IllegalStateException();
        }return s;
    }
    public static final class Encoder {
        private final Mode mode; private final int[] image;
        private int row=-1,segment,pixel,left;private double position,phase,delta,channelFrequency;private List<Scan> scans;
        public Encoder(Mode mode,BufferedImage source){
            this.mode=mode;var resized=new BufferedImage(mode.width(),mode.height(),BufferedImage.TYPE_INT_RGB);
            var g=resized.createGraphics();try{g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(source,0,0,mode.width(),mode.height(),null);}finally{g.dispose();}
            image=resized.getRGB(0,0,mode.width(),mode.height(),null,0,mode.width());scans=header(mode);
        }
        public byte[] next(){
            var frame=new byte[Packets.FRAME];int n=0;
            for(;n<frame.length;n++){
                if(left==0&&!segment())break;
                frame[n]=delta==0?0:Packets.encode((int)(22000*Math.sin(phase)));phase+=delta;if(phase>=Math.TAU)phase-=Math.TAU;left--;
            }return n==0?null:frame;
        }
        private boolean segment(){
            while(left==0){
                if(segment>=scans.size()){
                    row=row<0?0:row+mode.step();if(row>=mode.rows())return false;
                    scans=row(mode,row);segment=0;pixel=0;
                }
                Scan s=scans.get(segment);int steps=s.channel<0?1:mode.width();
                double f=s.channel==-2?channelFrequency:s.channel<0?s.tone:mode.black()+mode.span()*value(s.channel,pixel)/255.;channelFrequency=f;
                double next=position+RPM*s.ms/steps;left=(int)(Math.round(next)-Math.round(position));position=next;
                delta=Math.TAU*f/RATE;if(++pixel==steps){pixel=0;segment++;}
            }return true;
        }
        private double value(int c,int x){
            int a=image[row*mode.vertical()*mode.width()+x];
            if(c==6)return color(image[(row+1)*mode.width()+x],3);
            double first=color(a,c);return mode.vis()>=0x100?first:mode.step()==2&&c>=4?(first+color(image[(row+1)*mode.width()+x],c))*.5:first;
        }
    }
    private static double color(int rgb,int c){
        int r=(rgb>>16)&255,g=(rgb>>8)&255,b=rgb&255;
        double y=.299*r+.587*g+.114*b;
        return Math.clamp(switch(c){case 0->r;case 1->g;case 2->b;case 3->y;case 4->128+.713*(r-y);default->128+.564*(b-y);},0,255);
    }
    private static int u8(double n){return (int)Math.clamp(Math.round(n),0,255);}
    private static int rgb(double r,double g,double b){return 0xff000000|(u8(r)<<16)|(u8(g)<<8)|u8(b);}
    public record Image(Mode mode,BufferedImage pixels){}
    public static final class Decoder {
        private final Consumer<Image> completion,partial;
        private final float[] history=new float[1<<15];
        private long time,zeroAt=-1,anchor=-1,avtDeadline=-1,avtStart=-1,manualAnchor=-1;
        private double crossing=-100,previous,frequency,shift,leaderTone;
        private int leader,rows,headerKind,lastHeader,quiet,emittedRows,missedSync;
        private long s1=-1,s2=-1,s3=-1;
        private double sw1,sw2,sw3;
        private Mode mode,manual;private int[][] channels;private BufferedImage image;private double start;
        private final java.util.function.DoubleConsumer progress;
        public Decoder(Consumer<Image> completion){this(completion,d->{});}
        public Decoder(Consumer<Image> completion,java.util.function.DoubleConsumer progress){this(completion,progress,i->{});}
        public Decoder(Consumer<Image> completion,java.util.function.DoubleConsumer progress,Consumer<Image> partial){this.completion=completion;this.progress=progress;this.partial=partial;}
        public void select(Mode value){reset();manual=value;}
        public void reset(){mode=null;image=null;channels=null;leader=0;anchor=avtDeadline=avtStart=manualAnchor=-1;zeroAt=-1;previous=0;frequency=0;lastHeader=quiet=emittedRows=missedSync=0;s1=s2=s3=-1;lastSyncDebounce=-1;crossing=-100;progress.accept(0);}
        public void push(double s){
            long index=time++;
            if((previous<=0&&s>0||previous>=0&&s<0)&&Math.abs(previous-s)>.003){
                double hit=index-1+previous/(previous-s),period=hit-crossing;
                if(period>=2.15&&period<=27){frequency=RATE/(2*period);zeroAt=index;
                    for(long n=Math.max(0,Math.round(crossing));n<=index;n++)history[(int)n&(history.length-1)]=(float)frequency;
                }crossing=hit;
            }
            previous=s;history[(int)index&(history.length-1)]=index-zeroAt<36?(float)frequency:0;
            if(mode!=null){
                if(index-zeroAt>6000){abandon();return;}
                if((index&15)==0)lines(index-32);return;
            }
            if((index&31)==0&&avtDeadline<index){tryMidLock(index);if(mode!=null)return;}
            if(anchor>=0){
                if(headerKind==1){if(index-anchor>=10430)decodeNarrow();return;}
                if(index-anchor>=4900&&lastHeader==0){shift=average(anchor+1200,320)-1900;if(Math.abs(shift)>1075||Math.abs(average(anchor+4100,320)-1900-shift)>65){anchor=-1;return;}lastHeader=1;}
                if(index-anchor>=(lastHeader==2?13600:9800))decodeVis(index);
                return;
            }
            if((index&7)!=0)return;
            if(avtDeadline>=index){checkAvt(index-40);if(mode!=null)return;}
            double f=average(index-38,12);
            if(f>700&&f<3150){
                if(leader<135){if(Math.abs(f-leaderTone)<40)leader++;else leader=0;leaderTone=f;}
                else if(Math.abs(f-leaderTone+700)<130||Math.abs(f-leaderTone-200)<65){
                    headerKind=f>leaderTone?1:0;anchor=findEdge(index-38,leaderTone,f);shift=leaderTone-1900;lastHeader=0;leader=0;return;
                }else if(Math.abs(f-leaderTone)>875)leader=0;
            }else if(f<100)leader=0;
            if(manual!=null&&manual.sync()>0&&leader<100&&avtDeadline<index){
                // Mid-image selection: require two adjacent syncs with the selected line period.
                int hz=manual.syncHz();
                if(Math.abs(f-hz)<55&&Math.abs(average(index-150,24)-hz)>100){
                    long edge=findEdge(index-38,f>1700?2150:1600,hz);
                    double syncOffset=manual.layout()==SstvModes.Layout.SCOTTIE?RPM*(2*manual.scan()+2*manual.porch()):0;
                    double expected=length(row(manual,0));
                    if(manualAnchor>=0&&Math.abs(edge-manualAnchor-expected)<48){begin(manual,edge-syncOffset,0);anchor=-1;return;}
                    if(manualAnchor<0||edge-manualAnchor>600)manualAnchor=edge;
                }
            }
        }
        private double average(long from,int n){double s=0;for(int i=0;i<n;i++)s+=history[(int)(from+i)&(history.length-1)];return s/n;}
        private long findEdge(long expected,double from,double to){
            double mid=(from+to)*.5;long best=expected;double bestScore=-1e9;
            for(long x=expected-50;x<=expected+50;x++){
                double before=average(x-12,10),after=average(x+2,10);
                double score=Math.abs(before-after)-Math.abs((before+after)*.5-mid)*2-Math.abs(x-expected)*.25;
                if((from>to?before>after:before<after)&&score>bestScore){best=x;bestScore=score;}
            }return best;
        }
        private void begin(Mode selected,double at,double shift){
            if(manual!=null&&manual!=selected)return;
            mode=selected;start=at;this.shift=shift;
            image=new BufferedImage(mode.width(),mode.height(),BufferedImage.TYPE_INT_RGB);
            channels=new int[7][mode.width()];for(int[] c:channels)Arrays.fill(c,128);rows=0;emittedRows=0;missedSync=0;
            avtDeadline=avtStart=-1;anchor=-1;s1=s2=s3=-1;progress.accept(.001);
        }
        /** Offset from start of a line to its first sync pulse (0 for most modes; non-zero for Scottie). */
        private static double firstSyncOffset(Mode m){
            double sum=0;
            for(var s:row(m,0)){if(s.channel==-1&&s.tone==m.syncHz())return sum;sum+=s.ms*RPM;}
            return 0;
        }
        /**
         * Frameless mid-transmission auto-detection: recognize two stable 1200 Hz line periods and sync widths,
         * then start decoding the current line immediately. Rows fill progressively top-down from lock.
         */
        private static double linePeriodMs(Mode m){return length(row(m,0))/RPM;}
        private void tryMidLock(long index){
            // Trigger just AFTER a 1200 Hz sync pulse has ended so its entire width sits in written history.
            double avgWasSync=average(index-100,32),avgNow=average(index-24,20);
            if(Math.abs(avgWasSync-1200)>55||Math.abs(avgNow-1200)<70)return;
            long edgeEnd=findEdge(index-64,1200,1500);
            if(lastSyncDebounce>=0&&edgeEnd-lastSyncDebounce<900)return; // 56 ms dedupe window (shortest line ~66 ms)
            long sStart=edgeEnd;
            while(sStart>edgeEnd-700&&Math.abs(average(sStart-8,8)-1200)<62)sStart-=8;
            double pMs=(edgeEnd-sStart)/RPM;
            if(pMs<3.5||pMs>30)return;
            if(Math.abs(average(sStart-56,32)-1200)<75)return; // must have real non-sync content before sync
            lastSyncDebounce=edgeEnd;
            s3=s2;s2=s1;s1=sStart;sw3=sw2;sw2=sw1;sw1=pMs;
            if(s3<0)return;
            double intervalA=(s2-s3)/RPM,intervalB=(s1-s2)/RPM;
            if(intervalA<60||intervalB<60||intervalA>1100)return;
            if(Math.abs(intervalA-intervalB)>Math.max(2.0,intervalB*.015))return;
            Mode best=null;double bestScore=Double.MAX_VALUE;
            for(var m:SstvModes.MODES){
                if(m.narrow()||m.layout()==SstvModes.Layout.AVT||m.syncHz()!=1200)continue;
                double period=linePeriodMs(m);
                if(Math.abs(intervalB-period)>period*.025)continue;
                if(Math.abs(sw1-m.sync())>Math.max(1.6,m.sync()*.3)||Math.abs(sw2-m.sync())>Math.max(1.6,m.sync()*.3))continue;
                double score=Math.abs(intervalB-period)/period+Math.abs(sw1-m.sync())*.01;
                if(score<bestScore){bestScore=score;best=m;}
            }
            if(best==null)return;
            double syncOffset=firstSyncOffset(best),lineStart=s1-syncOffset;
            long span=Math.round(linePeriodMs(best)*RPM);
            if(index-lineStart>span||lineStart<index-(history.length-2000))return;
            double shiftEst=Math.clamp(average(s1,40)-1200,-250,250);
            begin(best,lineStart,shiftEst);
        }
        private long lastSyncDebounce=-1;
        private Image snapshot(){
            var copy=new BufferedImage(image.getWidth(),image.getHeight(),BufferedImage.TYPE_INT_RGB);
            int h=Math.min(image.getHeight(),Math.max(0,rows*mode.vertical()));
            if(h>0){int[] px=image.getRGB(0,0,image.getWidth(),h,null,0,image.getWidth());copy.setRGB(0,0,image.getWidth(),h,px,0,image.getWidth());}
            return new Image(mode,copy);
        }
        private void abandon(){
            Image partialImg=image!=null&&rows>=4?snapshot():null;
            reset();
            if(partialImg!=null)partial.accept(partialImg);
        }
        private void decodeVis(long index){
            long stop=findEdge(anchor+4960,1900+shift,1200+shift);
            int bits=0;
            for(int i=0;i<8;i++){
                double f=average(stop+480L*(i+1)+100,260)-shift;
                if(Math.abs(f-1100)>85&&Math.abs(f-1300)>85){anchor=-1;return;}
                if(f<1200)bits|=1<<i;
            }
            int length=8, code=bits&127;
            if(bits==0x23){
                if(index<stop+8750){lastHeader=2;return;}
                length=16;
                for(int i=8;i<16;i++){
                    double f=average(stop+480L*(i+1)+100,260)-shift;
                    if(Math.abs(f-1100)>85&&Math.abs(f-1300)>85){anchor=-1;return;}
                    if(f<1200)bits|=1<<i;
                }code=bits;
            }else if((Integer.bitCount(bits)&1)!=(code==6?1:0)){anchor=-1;return;}
            anchor=-1;
            if(Math.abs(average(stop+480L*(length+1)+100,240)-shift-1200)>86)return;
            Mode choice=SstvModes.byVis(code);if(choice==null)return;
            double data=stop+480L*(length+2);
            if(choice.layout()==SstvModes.Layout.AVT){avtDeadline=(long)data+120_000;avtStart=-1;return;}
            begin(choice,data+(choice.layout()==SstvModes.Layout.SCOTTIE?choice.sync()*RPM:0),shift);
        }
        private void decodeNarrow(){
            // First edge is 1900 -> 2100. Follow 100ms guard with one start bit and 24 payload bits.
            long bit=anchor+1600;int value=0;
            if(Math.abs(average(bit+72,160)-shift-1900)>72){anchor=-1;return;}
            for(int k=1;k<=24;k++){
                double f=average(bit+k*352L+80,170)-shift;
                if(Math.min(Math.abs(f-1900),Math.abs(f-2100))>78){anchor=-1;return;}
                if(f<2000){int i=k-1;value|=1<<((3-i/6)*6+i%6);}
            }
            anchor=-1;int code=(value>>6)&63;
            var selected=SstvModes.byVis(0x10000|code);
            if((value>>12)==((45<<6)|21)&&(value&63)==(21^code)&&selected!=null)begin(selected,bit+25*352L,shift);
        }
        private void checkAvt(long edge){
            if(avtStart<0){
                if(Math.abs(average(edge-112,92)-1900-shift)<55&&Math.abs(average(edge+12,22)-2200-shift)<75)avtStart=findEdge(edge,1900+shift,2200+shift)-Math.round(AVT_BIT*RPM);
                return;
            }
            if(edge<avtStart+AVT_COUNT*RPM)return;
            int word=0;
            for(int bit=0;bit<16;bit++){
                double f=average(avtStart+Math.round((bit+1.28)*AVT_BIT*RPM),57)-shift;
                if(Math.min(Math.abs(f-1600),Math.abs(f-2200))>120){avtStart=-1;return;}
                word=(word<<1)|(f<1900?1:0);
            }
            long at=avtStart;avtStart=-1;int hi=word>>8,lo=word&255;
            if(hi>=64&&hi<=95&&hi+lo==255)begin(SstvModes.byVis(0x44),at+((hi-64+1)*AVT_COUNT+.30514375)*RPM,shift);
        }
        private void lines(long available){
            var scans=row(mode,rows);
            double end=start;for(var s:scans)end+=RPM*s.ms;
            if(available<end)return;
            // Recover line clock from the sync pulse. Preserve nominal timing if the pulse is masked by noise.
            double syncOffset=0;
            int sync=mode.syncHz();
            for(var s:scans){if(s.channel==-1&&s.tone==sync)break;syncOffset+=s.ms*RPM;}
            long expected=Math.round(start+syncOffset);long best=expected;double bestScore=95;
            for(long x=expected-40;mode.sync()>0&&x<=expected+40;x++){
                double before=average(x-10,6)-shift,after=average(x+7,12)-shift;
                double score=Math.abs(after-sync)+.19*Math.abs(x-expected)+Math.max(0,sync+120-before);
                if(score<bestScore){bestScore=score;best=x;}
            }
            double adjust=best-expected,t=start+adjust;
            for(var s:scans){
                if(s.channel>=0){double step=RPM*s.ms/mode.width();for(int x=0;x<mode.width();x++){
                    long at=Math.round(t+(x+.5)*step);double f=average(at,1)-shift;channels[s.channel][x]=u8((f-mode.black())*(255.0/mode.span()));
                }}t+=RPM*s.ms;
            }
            var l=mode.layout();int out=rows*mode.vertical();
            if(l==SstvModes.Layout.ROBOT&&mode.vis()==8){
                if((rows&1)==1){
                    for(int x=0;x<mode.width();x++){int prev=(image.getRGB(x,out-1)>>16)&255;image.setRGB(x,out-1,yuv(prev,channels[4][x],channels[5][x]));}
                }
            }
            for(int x=0;x<mode.width();x++){
                int y=channels[3][x];
                int p=switch(l){case PD,ROBOT,MR->l==SstvModes.Layout.ROBOT&&mode.vis()==8&&(rows&1)==0?rgb(y,y,y):yuv(y,channels[4][x],channels[5][x]);case GRAY->rgb(y,y,y);default->rgb(channels[0][x],channels[1][x],channels[2][x]);};
                for(int j=0;j<mode.vertical();j++)image.setRGB(x,out+j,p);
                if(l==SstvModes.Layout.PD)image.setRGB(x,out+1,yuv(channels[6][x],channels[4][x],channels[5][x]));
            }
            rows+=mode.step();start=end+adjust*.35;
            if(mode.sync()>0){if(bestScore>=94.5)missedSync++;else missedSync=0;}
            if(missedSync>=8){abandon();return;}
            if(rows-emittedRows>=4){emittedRows=rows;partial.accept(snapshot());}
            progress.accept((double)rows/mode.rows());
            if(rows>=mode.rows()){completion.accept(new Image(mode,image));reset();}
        }
        private static int yuv(int y,int cr,int cb){return rgb(y+1.402*(cr-128),y-.714136*(cr-128)-.344136*(cb-128),y+1.772*(cb-128));}
    }
    private SstvModem(){}
}
