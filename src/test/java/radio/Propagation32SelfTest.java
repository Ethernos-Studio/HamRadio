package radio;

import radio.aprs.AprsSelfTest;
import radio.audio.ChannelRules;
import radio.audio.CwTone;
import radio.audio.DelaySpread;
import java.util.Locale;

/** No Minecraft classes: production RF arithmetic, admission gate and modem. */
public final class Propagation32SelfTest {
    private record Scene(String name,long hz,int bw,double threshold,double watts,int metres,double height,long coax,boolean dipole){
        double signal(){
            double mhz=hz/1e6,gain=dipole?LinkMath.dipole(0):LinkMath.rubber(0),line=LinkMath.coax(mhz,coax);
            return LinkMath.received(watts,line,line,gain,gain,LinkMath.directPath(mhz,metres,metres,height,height,0,0),0);
        }
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static boolean admitted(Scene s,int environment){
        double dbm=s.signal();return ChannelRules.receives(true,true,0,dbm-ReceiverNoise.floor(s.hz,s.bw,environment,1,0,0),dbm,s.threshold);
    }
    private static String scenarios(){
        var usb=new Scene("14.200 USB",14_200_000,2700,4,100,300000,3,50,true);
        var fm=new Scene("145.500 FM",145_500_000,16000,8,5,5000,1.5,0,false);
        var ft=new Scene("14.074 FT8",14_074_000,80,-8,100,300000,3,50,true);
        check(ReceiverNoise.DEFAULT.equals("rural")&&admitted(usb,1)&&!admitted(usb,3),"300 km USB passes rural and misses urban at unchanged threshold");
        var s=new StringBuilder();
        for(var c:new Scene[]{usb,fm,ft}){
            s.append(String.format(Locale.ROOT,"%s RX %.2f dBm, threshold %+.0f dB",c.name,c.signal(),c.threshold));
            for(int env=1;env<=3;env++)s.append(String.format(Locale.ROOT,"  %+.2f%s",c.signal()-ReceiverNoise.floor(c.hz,c.bw,env,1,0,0),admitted(c,env)?" PASS":" BLOCK"));
            s.append('\n');
        }
        return s.toString();
    }
    private static double echoedGain(long carrier,int hz){
        var dry=new radio.audio.ComplexMixer();var wet=new radio.audio.ComplexMixer();wet.multipath(carrier);
        double[] a={0},b={0},c={0},d={0};double dryPower=0,wetPower=0;
        for(int n=0;n<8000;n++){
            a[0]=b[0]=c[0]=d[0]=0;
            double in=.4*Math.cos(Math.TAU*hz*n/16000);
            dry.add(in,1,0,a,b,0);wet.add(in,1,0,c,d,0);
            if(n>=200){dryPower+=a[0]*a[0]+b[0]*b[0];wetPower+=c[0]*c[0]+d[0]*d[0];}
        }
        return 10*Math.log10(wetPower/dryPower);
    }
    public static void run(){
        check(PropagationProfile.DEFAULT.valid(),"embedded profile schema");
        scenarios();AprsSelfTest.run();
        var cw=new CwTone();cw.sample(true,1);double start=cw.frequency();
        for(int n=0;n<20;n++)cw.sample(true,1);
        check(start>cw.frequency()&&Math.abs(cw.frequency()-700)<=5.0000001,"CW first sample above steady, settles in twenty samples");
        check(RainAttenuation.specific(5.999,25,0,0)==0&&RainAttenuation.specific(6,25,0,0)>0,"rain band gate");
        double[][] table={{6,.0007056,1.5900},{10,.01217,1.2571},{24,.1425,1.0101}};
        for(var a:table)check(Math.abs(RainAttenuation.specific(a[0],25,0,0)/(a[1]*Math.pow(25,a[2]))-1)<.004,"P.838 Table 5 agreement");
        check(Math.abs(Math.toDegrees(RfDetail.yagiElevation(10_000_000,299792458./20_000_000))-30)<.001,"half-wave apex");
        check(Math.abs(Math.toDegrees(RfDetail.yagiElevation(10_000_000,299792458./10_000_000))-14.4775)<.001,"full-wave apex");
        check(LinkMath.hopDistance(250000,Math.asin(.25))>LinkMath.hopDistance(250000,Math.asin(.5)),"shallower takeoff gives longer hop");
        check(RfDetail.coupling(149_896_229,0)==3&&RfDetail.coupling(149_896_229,.5)==2&&RfDetail.coupling(149_896_229,1)==0,"coupling limits at zero, quarter and half wavelength");
        check(!ChannelRules.carrier(true,7.99,-90,8)&&ChannelRules.carrier(true,8,-90,8),"carrier-only detection threshold");
        double gap=1/(DelaySpread.LATE-DelaySpread.EARLY);
        check(gap>2000&&gap<2300&&DelaySpread.responseDb(14_000_000,2365)<-10,"three-tap response is frequency-selective");
        check(echoedGain(14_000_000,2367)< -10&&echoedGain(14_000_000,1000)> -2,"streaming I/Q has a notch, not flat gain");
    }
    public static void main(String[] args){
        run();System.out.print(scenarios());
        for(double f:new double[]{6,10,24}){
            System.out.printf(Locale.ROOT,"Rain %.0f GHz",f);
            for(double rain:new double[]{5,25,50})System.out.printf(Locale.ROOT,"  %.4f",RainAttenuation.specific(f,rain,0,0));
            System.out.println();
        }
        for(long f:new long[]{14_000_000,145_000_000}){
            double min=0;int at=0;
            for(int hz=1000;hz<=3000;hz++){double db=DelaySpread.responseDb(f,hz);if(db<min){min=db;at=hz;}}
            System.out.printf(Locale.ROOT,"Multipath %d MHz  min %.2f dB at %+d Hz%n",f/1_000_000,min,at);
        }
        var cw=new CwTone();cw.sample(true,1);double initial=cw.frequency();
        for(int n=0;n<20;n++)cw.sample(true,1);
        System.out.printf(Locale.ROOT,"CW %.2f → %.2f Hz; APRS/FCS and RF checks passed%n",initial,cw.frequency());
    }
    private Propagation32SelfTest(){}
}
