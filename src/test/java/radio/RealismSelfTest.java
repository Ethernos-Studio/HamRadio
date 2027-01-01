package radio;

import radio.audio.BasebandSpectrum;
import radio.audio.ChannelRules;
import radio.audio.SpectrumTap;

final class RealismSelfTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){run();System.out.println("RealismSelfTest passed");}
    static void run(){
        check(Instrument.sText(-73,14_200_000).equals("S9")&&Instrument.sText(-93,145_500_000).equals("S9"),"HF and U/V S9 references");
        check(Instrument.sText(-79,14_200_000).equals("S8")&&Instrument.sText(-53,14_200_000).equals("S9 +20 dB"),"6 dB spacing and S9 overrange");
        check(Instrument.sPosition(-73,14_200_000)==.6&&Instrument.swrPosition(1)==0&&Instrument.swrPosition(3)==.75,"RX and SWR use distinct scales");
        check(Instrument.approach(0,1,.05)>0.8&&Instrument.approach(1,0,.05)>.85,"ballistic needle rise and release");
        check(Instrument.foldback(1.2)==1&&Instrument.foldback(5)<Instrument.foldback(2),"mismatch derates measured RF output");
        var field=new Ionosphere.Field(6000,40,120,25);
        var night=new Ionosphere.Field(18000,40,120,25);
        int points=0;for(int n=1;n<=3;n++)points+=2*n*SkyAbsorption.samplesPerSide(n);
        check(points==SkyAbsorption.MAX_SAMPLES,"32 ray density samples per link");
        double low=SkyAbsorption.integrate(3.5,.45,4,(i,r)->field.at(field.at(0,0)));
        double high=SkyAbsorption.integrate(14,.45,4,(i,r)->field.at(field.at(0,0)));
        double dark=SkyAbsorption.integrate(3.5,.45,4,(i,r)->night.at(night.at(0,0)));
        check(low>high*8&&low>dark*4&&dark>0,"day/night and frequency dependence of D absorption");
        check(RfDetail.bounce(RfDetail.Ground.SEA,14,.55)<RfDetail.bounce(RfDetail.Ground.DRY,14,.55),"conductivity changes the reflected path");
        check(RfDetail.twoRayDb(0,0,0)>5&&RfDetail.twoRayDb(0,0,Math.PI)<-8,"coherent ray enhancement and cancellation");
        check(RfDetail.rainLoss(1700,10_000,false)==0&&RfDetail.rainLoss(23000,10_000,true)>RfDetail.rainLoss(23000,10_000,false),"microwave rain band and intensity");
        check(ReceiverNoise.floor(14_200_000,2700,3,1,0,0)>ReceiverNoise.floor(14_200_000,2700,1,1,0,0)+7,"urban vs rural noise");
        check(ReceiverNoise.floor(3_500_000,2700,0,1,0,8)>ReceiverNoise.floor(3_500_000,2700,0,1,0,0),"atmospherics and lightning overlay");
        var fft=new BasebandSpectrum();int n=BasebandSpectrum.SIZE;var re=new double[n];var im=new double[n];
        for(int j=0;j<n;j++){
            double a=Math.TAU*j*64/n,b=-Math.TAU*j*42/n;
            re[j]=.5*Math.cos(a)+.25*Math.cos(b);im[j]=.5*Math.sin(a)+.25*Math.sin(b);
        }
        var bins=fft.accept(re,im,14_200_000,1);
        int fsize=bins!=null?bins.fftSize():n;
        check(bins!=null&&Math.abs(bins.dbfs()[fsize/2+64*fsize/n]+6.02)<.02&&Math.abs(bins.dbfs()[fsize/2-42*fsize/n]+12.04)<.02,"FFT signed bins, Hann normalization and two tones");
        check(Math.abs(bins.rbw()-1.5*16000.0/fsize)<1e-6&&bins.dbfs()[fsize/2]<-95,"RBW and isolation");
        check(fft.accept(new double[320],new double[320],14_210_000,20_000_000)==null,"frequency change discards prior samples");
        var tap=new SpectrumTap.Core();long tNs=10_000_000_000L;
        radio.RadioCatalog.Mode cwMode=RadioCatalog.Mode.CW;BasebandSpectrum.Frame cwF=null;
        for(int k=0;k<24;k++){
            byte[] pcm=new byte[Packets.FRAME];for(int j=0;j<pcm.length;j++)pcm[j]=Packets.encode((int)(0.32*32767*Math.sin(Math.TAU*700*(k*pcm.length+j)/16000.0)));
            tap.pushTx(pcm);var fr=tap.tick(tNs+k*20_000_000L,145_500_000L,-130,false,cwMode,true);if(fr!=null)cwF=fr;
        }
        check(cwF!=null,"TX tap produces frames while keying");
        int bestBin=0;for(int j=1;j<cwF.dbfs().length;j++)if(cwF.dbfs()[j]>cwF.dbfs()[bestBin])bestBin=j;
        int expectedCwBin=cwF.fftSize()/2+(int)Math.round(700.0*cwF.fftSize()/16000.0);check(Math.abs(bestBin-expectedCwBin)<=2&&cwF.dbfs()[bestBin]>-32,"TX CW 700 Hz peak lands near expected bin (fft="+cwF.fftSize()+"): "+bestBin+" expected~"+expectedCwBin+" dB="+cwF.dbfs()[bestBin]);
        BasebandSpectrum.Frame noiseAfter=null;for(int k=0;k<20;k++){var fr=tap.tick(tNs+1_000_000_000L+k*150_000_000L,145_500_000L,-130,false,cwMode,false);if(fr!=null)noiseAfter=fr;}
        check(noiseAfter!=null&&noiseAfter.stamp()>cwF.stamp(),"spectrum keeps updating during silence instead of stalling");
        BasebandSpectrum.Frame ft8F=null;for(int k=0;k<20;k++){var fr=tap.tick(tNs+5_000_000_000L+k*20_000_000L,144_174_000L,-125,true,RadioCatalog.Mode.FT8,false);if(fr!=null)ft8F=fr;}
        float lo=0,hi=-200;for(float v:ft8F.dbfs()){lo=Math.min(lo,v);hi=Math.max(hi,v);}
        check(ft8F!=null&&hi-lo>15,"FT8 TX synth produces modulated spectral peaks above noise");

        // Short loading-coil antenna efficiency vs ATU match (ATU cancels reactance but cannot recover coil heat).
        double eff40=TunerMatch.radiationEfficiency("portable_hf",7_100_000,7_100_000,0),eff10=TunerMatch.radiationEfficiency("portable_hf",28_500_000,28_500_000,0);
        check(eff40<0.15&&eff10>eff40*2.5,"short whip radiation efficiency rises with frequency");
        check(TunerMatch.tunerLossDb(10)>TunerMatch.tunerLossDb(1.5)&&TunerMatch.tunerLossDb(10)<1.6,"ATU insertion loss grows with transformation ratio");

        // VHF ground image depends on height; HF reference stays unchanged.
        check(RfDetail.groundImage(145_000_000,4,Math.toRadians(7),false)!=0&&RfDetail.groundImage(145_000_000,12,Math.toRadians(7),false)!=RfDetail.groundImage(145_000_000,4,Math.toRadians(7),false),"VHF ground image depends on antenna height");
        check(RfDetail.groundImage(14_000_000,10,Math.toRadians(10),false)<3.4,"HF ground image envelope preserved");

        // Receiver front-end overload, attenuator protection and FM capture.
        var cheapBlock=RfFrontEnd.blocking(RfFrontEnd.Tier.CHEAP_HANDHELD,-18,-25,RfFrontEnd.RF_DIRECT);
        var attBlock=RfFrontEnd.blocking(RfFrontEnd.Tier.CHEAP_HANDHELD,-18,-25,RfFrontEnd.RF_ATT);
        var premiumBlock=RfFrontEnd.blocking(RfFrontEnd.Tier.PREMIUM_BASE,-18,-25,RfFrontEnd.RF_DIRECT);
        check(cheapBlock.overloaded()&&cheapBlock.noiseRiseDb()>10&&attBlock.noiseRiseDb()<cheapBlock.noiseRiseDb()&&premiumBlock.noiseRiseDb()<cheapBlock.noiseRiseDb(),"front-end blocking reduced by ATT and premium tier");
        double capturedNoise=RfFrontEnd.fmEffectiveNoiseDbm(-50,-60,-60,-118),unCaptured=RfFrontEnd.fmEffectiveNoiseDbm(-60,-60,-60,-118);
        check(capturedNoise<-60&&unCaptured>-60&&capturedNoise<unCaptured-20,"FM capture effect suppresses weaker co-channel station");

        // CW filter admission and noise-floor-referenced squelch.
        check(ChannelRules.cwPass(120,700,500)&&!ChannelRules.cwPass(340,700,500)&&!ChannelRules.cwPass(260,700,250),"CW pitch-dependent passband follows filter width and pitch");
        check(ChannelRules.receives(true,true,1,12,-122,6,-130.0)&&!ChannelRules.receives(true,true,1,12,-122,6),"noise-floor referenced squelch admits weak narrow-filter CW");

        // ALC overdrive, adjacent splatter, PA thermal foldback and FT8 soft decode.
        check(TxQuality.alcOverdriveDb(2,.6)>5&&TxQuality.alcOverdriveDb(0,.4)==0,"mic gain overdrive threshold");
        check(TxQuality.splatterRelativeDb(7,2500)>TxQuality.splatterRelativeDb(7,7500)&&TxQuality.splatterRelativeDb(0,2500)<-90,"SSB splatter concentrated near channel and requires overdrive");
        double hot=0;for(int s=0;s<120;s++)hot=TxQuality.updateHeat(hot,1.0,1,true);
        double cooled=TxQuality.updateHeat(hot,0,30,true);
        check(TxQuality.thermalScale(hot)<1.0&&cooled<hot,"PA heats under sustained TX and cools when idle");
        check(TxQuality.ft8ReportDb(-8)==-23&&TxQuality.ft8DecodeProbability(-6,-8)>.9&&TxQuality.ft8DecodeProbability(-13,-8)<.2,"FT8 2.5 kHz SNR report and soft decode curve");
        check(TxQuality.ft8Decodes(-8.4,-8,7,"BG5AAA",11L)==TxQuality.ft8Decodes(-8.4,-8,7,"BG5AAA",11L),"deterministic per-slot soft decode decision");
    }
    private RealismSelfTest(){}
}
