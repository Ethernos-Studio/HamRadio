package radio;

import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicReference;
import radio.audio.*;

final class AudioSelfTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static double tone(double[] source,int from,double hz){
        double i=0,q=0;for(int n=from;n<source.length;n++){double w=Math.TAU*hz*n/16000;i+=source[n]*Math.cos(w);q+=source[n]*Math.sin(w);}
        return 2*Math.hypot(i,q)/(source.length-from);
    }
    static void run(){
        var h=new Hilbert();double error=0;
        for(int n=0;n<4096;n++){
            double w=Math.TAU*1100/16000;h.push(Math.cos(w*n));
            if(n>160)error+=Math.abs(h.imag()-Math.sin(w*(n-Hilbert.DELAY)));
        }
        check(error/3900<.015,"correct Hilbert sign and branch delay across packet boundaries");
        check(ChannelRules.open(0,-40,-130,4)&&!ChannelRules.open(3,1,-95,4)&&ChannelRules.open(3,15,-90,4),"SNR squelch and open noise floor");
        check(Math.abs(ChannelRules.gain(-78)/ChannelRules.gain(-98)-10)<.0001&&!ChannelRules.pass(10000,2700),"link strength and admission gate");
        check(ChannelRules.offset(50000,50000,17,91,86)!=ChannelRules.offset(50000,50000,17,92,86)&&ChannelRules.offset(50000,50000,17,91,86)!=ChannelRules.offset(50000,50000,17,91,78),"independent receiver oscillator and Doppler inputs");
        check(RadioPhysics.txEnergy(100,false)==715&&RadioPhysics.txEnergy(5,true)==58&&RadioPhysics.txEnergy(.1,false)>85+45+14,"FE transmit debit exceeds basic solar + wind");
        check(ComplexMixer.allowed(-1050)&&ComplexMixer.allowed(1050)&&!ComplexMixer.allowed(1050.001)&&!ComplexMixer.allowed(Double.NaN),"frequency offset gate");
        for(var payload:java.util.List.of("voice","CW","SSTV"))for(boolean extended:new boolean[]{false,true}){
            check(ChannelRules.receives(true,extended,0,22,-98,6),payload+" admitted with valid route and signal");
            check(!ChannelRules.receives(false,extended,0,22,-98,6),payload+" never bypasses a missing route with SQL 0");
            check(!ChannelRules.receives(true,extended,0,-60,-183,6),payload+" too much path/feedline loss prevents delivery");
            check(!ChannelRules.receives(true,extended,3,1,-100,6),payload+" higher squelch uses the receiver SNR");
            check(!ChannelRules.receives(true,extended,0,Double.NaN,-98,6),payload+" rejects invalid channel data");
        }
        channel();
        check(SstvModes.MODES.stream().map(SstvModes.Mode::vis).distinct().count()==46,"46 unique analog modes (43 MMSSTV plus three legacy)");
        for(var mode:SstvModes.MODES){
            var src=new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<8;y++)for(int x=0;x<8;x++)src.setRGB(x,y,x<4?0xB94622:0x2377c5);
            var out=new AtomicReference<SstvModem.Image>();var decoder=new SstvModem.Decoder(out::set);
            var encoder=new SstvModem.Encoder(mode,src);byte[] chunk;int count=0;
            var m=new ComplexMixer();var filter=new IfFilter();filter.band(230,3450);var agc=new Agc(8,220,6);
            double[] i=new double[1],q=new double[1];
            while((chunk=encoder.next())!=null){count++;for(byte b:chunk){i[0]=q[0]=0;m.add(Packets.decode(b)/32768.,.68,95,i,q,0);decoder.push(agc.apply(filter.real(i[0],q[0])));}}
            for(int n=0;n<1300;n++){i[0]=q[0]=0;m.add(0,.68,95,i,q,0);decoder.push(agc.apply(filter.real(i[0],q[0])));}
            var image=out.get();check(Math.abs(SstvModem.frameCount(mode)-count)<=1,"SSTV timing "+mode.name());
            check(image!=null&&image.mode().equals(mode)&&image.pixels().getWidth()==mode.width()&&image.pixels().getHeight()==mode.height(),"SSTV shifted IF/VIS and scan round trip "+mode.name());
            if(mode.layout()!=SstvModes.Layout.GRAY){int first=image.pixels().getRGB(mode.width()/4,mode.height()/2),second=image.pixels().getRGB(mode.width()*3/4,mode.height()/2);check(((first>>16)&255)>(first&255)+30&&(second&255)>((second>>16)&255)+30,"SSTV colour "+mode.name());}
        }
    }
    private static void channel(){
        int size=10_240;var i=new double[size];var q=new double[size];var a=new ComplexMixer();var b=new ComplexMixer();var f=new IfFilter();f.band(230,3200);
        for(int n=0;n<size;n++){a.add(Math.sin(Math.TAU*850*n/16000),.4,450,i,q,n);b.add(Math.sin(Math.TAU*2250*n/16000),.3,-550,i,q,n);}
        check(tone(i,640,1300)>.35&&tone(i,640,1700)>.26&&tone(q,640,1700)>.26,"two asynchronous signals share the complex IF");
        for(double delta:new double[]{-1050,1050}){
            for(double hz:new double[]{3000,6000,6910,6950,7050,7250,7625,7900,7970}){
                var mix=new ComplexMixer();i=new double[size];q=new double[size];var filtered=new double[size];
                for(int n=0;n<size;n++){mix.add(Math.sin(Math.TAU*hz*n/16000),1,delta,i,q,n);filtered[n]=f.real(i[n],q[n]);}
                if(hz==3000)check(tone(i,640,hz+delta)>.96,"edge offset in passband");
                if(hz==6000)check(tone(i,640,hz+delta)>.87,"pre-shift 6kHz pass edge");
                if(hz>=6950){double alias=Math.abs(Math.IEEEremainder(hz+delta,16000));check(tone(i,640,alias)<.00562&&tone(q,640,alias)<.00562,"pre-IF folded image below -45 dB: "+hz+" / "+delta);}
                if(hz>=6000)check(tone(filtered,640,Math.abs(Math.IEEEremainder(hz+delta,16000)))<.35,"IF out-of-band attenuation");
            }
            var mix=new ComplexMixer();double[] ir=new double[1],qr=new double[1];double power=0;for(int n=0;n<32000;n++){
                double t=n/16000.,p=Math.TAU*(6960*t+250*t*t);ir[0]=qr[0]=0;mix.add(Math.sin(p),1,delta,ir,qr,0);if(n>=640)power+=ir[0]*ir[0]+qr[0]*qr[0];}
            check(Math.sqrt(power/(32000-640))<.00562,"near-Nyquist swept anti-folding");
        }
        double[] high=new double[25000],down=new double[8192];for(int n=0;n<high.length;n++)high[n]=Math.sin(Math.TAU*14500*n/48000);
        for(int n=0;n<down.length;n++)down[n]=AntiAlias.resampleAt(high,48000,16000,n);
        check(tone(down,640,1500)<.00562,"resampling suppresses a tone that would fold into IF");
        var fast=new Agc(2,80,6);var slow=new Agc(100,400,6);double f1=0,s1=0;
        for(int n=0;n<150;n++){f1=fast.apply(.65);s1=slow.apply(.65);}check(f1<s1,"adjustable AGC attack");
        var recover=new Agc(3,40,6);var retain=new Agc(3,400,6);
        for(int n=0;n<2500;n++){recover.apply(.65);retain.apply(.65);}for(int n=0;n<1500;n++){f1=recover.apply(.03);s1=retain.apply(.03);}check(f1>s1,"adjustable AGC release");
        var noise=new ChannelNoise(315);i=new double[size];q=new double[size];double variance=0,cross=0,mean=0;
        for(int n=0;n<size;n++){noise.add(i,q,n,.02,0);variance+=i[n]*i[n];mean+=i[n];cross+=i[n]*q[n];}
        check(Math.abs(variance/size-.0004)<.000025&&Math.abs(mean/size)<.0007&&Math.abs(cross/size)<.000025,"independent complex Gaussian noise");
        var clear=new ChannelNoise(47);var storm=new ChannelNoise(47);double calm=0,crackle=0;
        for(int n=0;n<size;n++){calm+=Math.abs(clear.microphone(0,.002,0));double s=storm.microphone(0,.002,1);check(Math.abs(s)<=.08,"limiter on software microphone hiss");crackle+=Math.abs(s);}
        check(calm>0&&crackle>calm*3,"storm affects only generated software noise");
        var cw=new CwTone();double dit=0,gap=0,second=0;
        for(int n=0;n<800;n++){double s=cw.sample(n>=45&&n<220||n>=445&&n<650,.27);if(n>=100&&n<220)dit+=s*s;if(n>=375&&n<440)gap+=s*s;if(n>=490&&n<650)second+=s*s;}
        check(dit>1&&second>1&&gap<.001,"separate sub-tick CW dits and silence");
        check(5*Packets.FRAME==1600,"relay tail is exactly 100ms of samples");

        // SSTV real-time partial image streaming during a complete decode.
        var martin=SstvModes.MODES.getFirst();var source=new BufferedImage(64,64,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<64;y++)for(int x=0;x<64;x++)source.setRGB(x,y,((x*4)<<16)|((y*4)<<8)|(((x+y)*2)&255));
        var sEnc=new SstvModem.Encoder(martin,source);
        var sPartials=new java.util.concurrent.atomic.AtomicInteger();var sFinal=new java.util.concurrent.atomic.AtomicReference<SstvModem.Image>();
        var sDec=new SstvModem.Decoder(sFinal::set,p->{},img->sPartials.incrementAndGet());
        byte[] sChunk;while((sChunk=sEnc.next())!=null){for(byte pb:sChunk)sDec.push(Packets.decode(pb)/32768.);}
        check(sFinal.get()!=null&&sPartials.get()>=8,"SSTV emits live partial images well before final completion");

        // Mid-transmission start (skip header and first half of rows): auto-detect mode from sync timing and decode remaining half.
        var sEnc2=new SstvModem.Encoder(martin,source);var sFrames=new java.util.ArrayList<byte[]>();while((sChunk=sEnc2.next())!=null)sFrames.add(sChunk);
        var midPartial=new java.util.concurrent.atomic.AtomicReference<SstvModem.Image>();var sCompleted=new java.util.concurrent.atomic.AtomicReference<SstvModem.Image>();
        var sDec2=new SstvModem.Decoder(sCompleted::set,p->{},midPartial::set);
        for(int sIdx=sFrames.size()/2;sIdx<sFrames.size();sIdx++)for(byte pb:sFrames.get(sIdx))sDec2.push(Packets.decode(pb)/32768.);
        // Trailing silence drops carrier lock and emits the retained partial image.
        for(int sN=0;sN<20000;sN++)sDec2.push(0);
        var partialOrFull=midPartial.get()!=null?midPartial.get():sCompleted.get();
        check(partialOrFull!=null&&partialOrFull.mode().name().equals(martin.name()),"SSTV mid-transmission auto-detects mode without VIS header, got "+(partialOrFull==null?"null":partialOrFull.mode().name()));
        int painted=0;var px=partialOrFull.pixels();for(int y=0;y<px.getHeight();y++)for(int x=0;x<px.getWidth();x++)if((px.getRGB(x,y)&0xffffff)!=0)painted++;
        check(painted>4000,"mid-transmission decode paints thousands of real pixels, got "+painted);
    }
}
