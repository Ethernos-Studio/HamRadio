package radio;

import radio.audio.BasebandSpectrum;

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
        check(bins!=null&&Math.abs(bins.dbfs()[n/2+64]+6.02)<.02&&Math.abs(bins.dbfs()[n/2-42]+12.04)<.02,"FFT signed bins, Hann normalization and two tones");
        check(bins.rbw()==23.4375&&bins.dbfs()[n/2]<-95,"RBW and isolation");
        check(fft.accept(new double[320],new double[320],14_210_000,20_000_000)==null,"frequency change discards prior samples");
    }
    private RealismSelfTest(){}
}
